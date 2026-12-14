package bank.fraud;

import java.math.BigDecimal;
import java.util.*;
import java.util.function.Predicate;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class RiskRules {
  private final JdbcTemplate db;

  @Value("${bank.large}")
  BigDecimal large;

  @Value("${bank.burst}")
  int burst;

  @Value("${bank.failures}")
  int failures;

  @Value("${bank.hourly}")
  int hourly;

  record Facts(BigDecimal amount, int minute, int hour, int failed, boolean limit) {}

  record Rule(String label, int points, Predicate<Facts> match) {}

  public void evaluate(long actor, String ref, BigDecimal amount, boolean limit) {
    var facts =
        db.queryForObject(
            """
            select count(*),sum(created>=now()-interval 1 minute),sum(status='FAILED' and created>=now()-interval 5 minute)
            from transactions where actor=? and created>=now()-interval 1 hour and kind<>'LAB'
            """,
            (rs, n) -> new Facts(amount, rs.getInt(2), rs.getInt(1), rs.getInt(3), limit),
            actor);
    var hits =
        List.of(
                new Rule("Large amount", 40, f -> f.amount.compareTo(large) >= 0),
                new Rule("Burst", 25, f -> f.minute >= burst),
                new Rule("Hourly frequency", 30, f -> f.hour >= hourly),
                new Rule("Repeated declines", 50, f -> f.failed >= failures),
                new Rule("Daily limit", 70, Facts::limit))
            .stream()
            .filter(r -> r.match.test(facts))
            .toList();
    int score = Math.min(100, hits.stream().mapToInt(Rule::points).sum());
    if (score > 0)
      db.update(
          "insert into fraud_alerts(ref,score,risk,reasons) values(?,?,?,?)",
          ref,
          score,
          score >= 70 ? "HIGH" : score >= 40 ? "MEDIUM" : "LOW",
          String.join(", ", hits.stream().map(Rule::label).toList()));
  }
}
