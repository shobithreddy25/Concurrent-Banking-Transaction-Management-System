package bank.controller;

import bank.audit.Audit;
import bank.concurrency.Benchmark;
import bank.entity.Account;
import bank.repository.*;
import bank.service.*;
import java.security.Principal;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/admin")
@RequiredArgsConstructor
public class Admin {
  private final JdbcTemplate db;
  private final Accounts accounts;
  private final Banking banking;
  private final History history;
  private final Payments payments;
  private final Benchmark benchmark;
  private final Audit audit;

  @GetMapping("/customers")
  public List<Map<String, Object>> customers() {
    return db.queryForList("select id,email,name from users where role='CUSTOMER'");
  }

  @GetMapping("/accounts")
  public List<Account> accounts() {
    return accounts.findByOwnerIsNotNull();
  }

  @PutMapping("/accounts/{number}/{state}")
  public Account change(Principal p, @PathVariable String number, @PathVariable String state) {
    return banking.state(Long.parseLong(p.getName()), number, state);
  }

  @GetMapping("/transactions")
  public List<Map<String, Object>> transactions(
      @RequestParam(defaultValue = "") String kind,
      @RequestParam(defaultValue = "") String status,
      @RequestParam(defaultValue = "") String number,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "false") boolean oldest) {
    return history.read(null, kind, status, number, page, oldest, false);
  }

  @PostMapping("/reverse/{ref}")
  public Payments.Receipt reverse(Principal p, @PathVariable UUID ref) {
    return payments.reverse(Long.parseLong(p.getName()), ref.toString());
  }

  @GetMapping("/alerts")
  public List<Map<String, Object>> alerts() {
    return db.queryForList(
        """
        select f.*,t.kind,t.amount,t.created,t.actor from fraud_alerts f join transactions t on f.ref=t.ref
        order by reviewed,created desc limit 200
        """);
  }

  @PutMapping("/alerts/{ref}")
  public void review(Principal p, @PathVariable UUID ref) {
    if (db.update("update fraud_alerts set reviewed=true where ref=?", ref.toString()) == 0)
      throw new IllegalArgumentException();
    audit.log(Long.valueOf(p.getName()), "REVIEW " + ref);
  }

  @GetMapping("/audit")
  public List<Map<String, Object>> audit() {
    return db.queryForList("select * from audit_logs order by id desc limit 200");
  }

  @GetMapping("/stats")
  public Map<String, Object> stats() {
    return db.queryForMap(
        """
        select (select count(*) from users where role='CUSTOMER') customers,
        (select count(*) from accounts where state='PENDING') pending,
        (select count(*) from transactions where kind<>'LAB') payments,
        (select count(*) from fraud_alerts where reviewed=false) alerts
        """);
  }

  @GetMapping("/benchmarks")
  public List<Map<String, Object>> results() {
    return benchmark.results();
  }

  @PostMapping("/benchmarks/{n}")
  public List<Map<String, Object>> run(Principal p, @PathVariable int n)
      throws InterruptedException {
    benchmark.run(Long.parseLong(p.getName()), n);
    return benchmark.results();
  }
}
