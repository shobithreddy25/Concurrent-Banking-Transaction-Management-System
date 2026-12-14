package bank.service;

import bank.audit.Audit;
import bank.dto.Order;
import bank.entity.Account;
import bank.fraud.RiskRules;
import bank.repository.Accounts;
import java.math.BigDecimal;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

@Service
@RequiredArgsConstructor
public class Payments {
  private final Accounts accounts;
  private final TransactionTemplate tx;
  private final JdbcTemplate db;
  private final Audit audit;
  private final RiskRules risk;

  @Value("${bank.daily}")
  BigDecimal daily;

  public record Receipt(String ref, String status, String reason) {}

  private record Move(String kind, String from, String to, BigDecimal amount, String original) {}

  public Receipt submit(long actor, String key, Order o) {
    if (!o.account().matches("[0-9]{12}") || o.amount().signum() <= 0)
      throw new IllegalArgumentException();
    var m =
        switch (o.kind()) {
          case "DEPOSIT" -> new Move(o.kind(), "CASH", o.account(), o.amount(), null);
          case "WITHDRAW" -> new Move(o.kind(), o.account(), "CASH", o.amount(), null);
          case "TRANSFER" -> {
            if (o.target() == null
                || !o.target().matches("[0-9]{12}")
                || o.target().equals(o.account())) throw new IllegalArgumentException();
            yield new Move(o.kind(), o.account(), o.target(), o.amount(), null);
          }
          default -> throw new IllegalArgumentException();
        };
    return execute(actor, key, m);
  }

  public Receipt reverse(long admin, String ref) {
    var matches =
        db.query(
            """
            select a.number,b.number,t.amount from transactions t join accounts a on t.src=a.id
            join accounts b on t.dst=b.id where t.ref=? and t.kind in ('DEPOSIT','WITHDRAW','TRANSFER')
            """,
            (r, i) -> new Move("REVERSAL", r.getString(2), r.getString(1), r.getBigDecimal(3), ref),
            ref);
    if (matches.isEmpty())
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown payment");
    return execute(admin, "reverse-" + ref, matches.getFirst());
  }

  public Receipt simulate(long actor, String key, String from, String to, BigDecimal amount) {
    if (!Set.of("LAB1", "LAB2", "CASH").contains(from)
        || !Set.of("LAB1", "LAB2").contains(to)
        || from.equals(to)
        || amount.signum() <= 0) throw new IllegalArgumentException();
    return execute(actor, key, new Move("LAB", from, to, amount, null));
  }

  private Receipt execute(long actor, String key, Move m) {
    if (!key.matches("[a-zA-Z0-9_-]{8,100}")) throw new IllegalArgumentException();
    for (int attempt = 1; ; attempt++) {
      try {
        return tx.execute(s -> post(actor, key, m));
      } catch (TransientDataAccessException e) {
        if (attempt == 3)
          throw new ResponseStatusException(
              HttpStatus.SERVICE_UNAVAILABLE, "Retry with the same key");
        try {
          Thread.sleep(20L * attempt);
        } catch (InterruptedException interrupted) {
          Thread.currentThread().interrupt();
          throw e;
        }
      }
    }
  }

  private Receipt post(long actor, String key, Move m) {
    String payload =
        String.join(
            "/",
            m.kind,
            m.from,
            m.to,
            m.amount.setScale(2).toPlainString(),
            Objects.toString(m.original, ""));
    // InnoDB waits for a concurrent winner. A rollback releases the key for the next caller.
    db.update(
        "insert into idempotency_keys(actor,request_key,payload) values(?,?,?) on duplicate key"
            + " update payload=payload",
        actor,
        key,
        payload);
    var saved =
        db.queryForMap(
            "select payload,ref from idempotency_keys where actor=? and request_key=? for update",
            actor,
            key);
    if (!payload.equals(saved.get("payload")))
      throw new ResponseStatusException(
          HttpStatus.CONFLICT, "Key already used for another request");
    if (saved.get("ref") != null)
      return db.queryForObject(
          "select ref,status,reason from transactions where ref=?",
          (r, i) -> new Receipt(r.getString(1), r.getString(2), r.getString(3)),
          saved.get("ref"));

    Map<String, Account> locked = new HashMap<>();
    for (String number : new TreeSet<>(List.of(m.from, m.to)))
      accounts.lock(number).ifPresent(a -> locked.put(number, a));
    Account src = locked.get(m.from), dst = locked.get(m.to);
    boolean lab = m.kind.equals("LAB"), reverse = m.original != null;
    Account owned = m.kind.equals("DEPOSIT") ? dst : src;
    if (!lab && !reverse && (owned == null || !Objects.equals(actor, owned.getOwner())))
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Account unavailable");
    if (reverse
        && !"SUCCESS"
            .equals(
                db.queryForObject(
                    "select status from transactions where ref=? for update",
                    String.class,
                    m.original)))
      throw new ResponseStatusException(
          HttpStatus.CONFLICT, "Only a successful payment can be reversed");
    String ref = UUID.randomUUID().toString();
    db.update(
        "insert into transactions(ref,actor,kind,src,dst,amount,status)"
            + " values(?,?,?,?,?,?,'PENDING')",
        ref,
        actor,
        m.kind,
        src.getId(),
        dst == null ? null : dst.getId(),
        m.amount);
    String reason = null;
    if (dst == null) reason = "Unknown recipient";
    else if (!src.getState().equals("ACTIVE") || !dst.getState().equals("ACTIVE"))
      reason = "Inactive account";
    else if (!lab
        && !reverse
        && src.getOwner() != null
        && spent(src).add(m.amount).compareTo(daily) > 0) reason = "Daily limit";
    else if (!m.from.equals("CASH") && src.getBalance().compareTo(m.amount) < 0)
      reason = "Insufficient funds";

    if (reason == null) {
      src.post(m.amount.negate());
      dst.post(m.amount);
      accounts.flush();
      db.update(
          "insert into ledger_entries values(?,?,?),(?,?,?)",
          ref,
          src.getId(),
          m.amount.negate(),
          ref,
          dst.getId(),
          m.amount);
      if (reverse) db.update("update transactions set status='REVERSED' where ref=?", m.original);
    }
    String status = reason == null ? "SUCCESS" : "FAILED";
    db.update(
        "update transactions set status=?,reason=?,original=? where ref=?",
        status,
        reason,
        reason == null ? m.original : null,
        ref);
    db.update("update idempotency_keys set ref=? where actor=? and request_key=?", ref, actor, key);
    audit.log(actor, m.kind + " " + status + " " + ref);
    if (!lab) risk.evaluate(actor, ref, m.amount, "Daily limit".equals(reason));
    // Failed reversals can be retried when the receiving account has funds again.
    if (reverse && reason != null)
      db.update("delete from idempotency_keys where actor=? and request_key=?", actor, key);
    return new Receipt(ref, status, reason);
  }

  private BigDecimal spent(Account a) {
    return db.queryForObject(
        """
        select coalesce(sum(amount),0) from transactions where src=? and status='SUCCESS'
        and kind in ('WITHDRAW','TRANSFER') and created>=utc_date()
        """,
        BigDecimal.class,
        a.getId());
  }
}
