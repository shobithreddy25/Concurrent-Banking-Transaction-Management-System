package bank.config;

import bank.dto.Order;
import bank.service.*;
import java.math.BigDecimal;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "demo.enabled", havingValue = "true")
@RequiredArgsConstructor
public class Demo implements ApplicationRunner {
  private final Identity identity;
  private final Banking banking;
  private final Payments payments;
  private final JdbcTemplate db;

  @Value("${DEMO_PASSWORD}")
  String password;

  public void run(ApplicationArguments args) {
    if (db.queryForObject("select count(*) from users", Integer.class) > 0) return;
    long admin = identity.create("Noor Khan", "admin@example.test", password, "ADMIN");
    long maya = identity.create("Maya Rao", "maya@example.test", password, "CUSTOMER");
    long ravi = identity.create("Ravi Shah", "ravi@example.test", password, "CUSTOMER");
    String a = banking.open(maya, "SAVINGS").getNumber(),
        b = banking.open(maya, "CURRENT").getNumber(),
        c = banking.open(ravi, "SAVINGS").getNumber();
    for (String number : java.util.List.of(a, b, c)) banking.state(admin, number, "ACTIVE");
    banking.open(ravi, "CURRENT");
    payments.submit(maya, "demo-fund", new Order("DEPOSIT", a, null, new BigDecimal("48750")));
    payments.submit(maya, "demo-save", new Order("TRANSFER", a, b, new BigDecimal("12100")));
    payments.submit(maya, "demo-cash", new Order("WITHDRAW", b, null, new BigDecimal("2650")));
    payments.submit(maya, "demo-send", new Order("TRANSFER", a, c, new BigDecimal("3750")));
  }
}
