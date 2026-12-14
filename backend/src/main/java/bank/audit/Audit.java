package bank.audit;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class Audit {
  private final JdbcTemplate db;

  public void log(Long actor, String event) {
    db.update("insert into audit_logs(actor,action) values(?,?)", actor, event);
  }
}
