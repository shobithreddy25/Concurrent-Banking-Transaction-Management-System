package bank.service;

import bank.audit.Audit;
import bank.entity.Account;
import bank.repository.Accounts;
import java.security.SecureRandom;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class Banking {
  private final Accounts accounts;
  private final Audit audit;
  private final SecureRandom random = new SecureRandom();

  @Transactional
  public Account open(long actor, String kind) {
    var a =
        accounts.save(
            new Account(
                actor, Long.toString(random.nextLong(100000000000L, 1000000000000L)), kind));
    audit.log(actor, "REQUEST " + a.getNumber());
    return a;
  }

  @Transactional
  public Account state(long admin, String number, String next) {
    var a = accounts.lock(number).orElseThrow(IllegalArgumentException::new);
    a.change(next);
    audit.log(admin, next + " " + number);
    return a;
  }
}
