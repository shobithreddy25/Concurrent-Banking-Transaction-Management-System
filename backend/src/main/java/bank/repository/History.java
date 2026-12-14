package bank.repository;

import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class History {
  private final JdbcTemplate db;

  public List<Map<String, Object>> read(
      Long user,
      String kind,
      String status,
      String number,
      int page,
      boolean oldest,
      boolean export) {
    if (page < 0 || page > 1000000) throw new IllegalArgumentException();
    String sort = oldest ? " asc" : " desc";
    return db.queryForList(
        """
        select t.ref,t.created,t.kind,a.number as source,b.number as target,cast(t.amount as char) amount,
         t.status,t.reason,t.original from transactions t
         left join accounts a on a.id=t.src left join accounts b on b.id=t.dst
         where t.kind<>'LAB' and (? is null or a.owner=? or b.owner=? and t.status in ('SUCCESS','REVERSED'))
         and (?='' or t.kind=?) and (?='' or t.status=?)
         and (?='' or a.number=? or b.number=?)
         order by t.created
        """
            + sort
            + ", t.ref"
            + sort
            + " limit ? offset ?",
        user,
        user,
        user,
        kind,
        kind,
        status,
        status,
        number,
        number,
        number,
        export ? 10000 : 20,
        page * 20);
  }
}
