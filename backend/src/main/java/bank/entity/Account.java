package bank.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import lombok.Getter;

@Entity
@Table(name = "accounts")
@Getter
public class Account {
  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  private Long owner;
  private String number, kind, state;

  @Column(precision = 19, scale = 2)
  private BigDecimal balance = BigDecimal.ZERO;

  @Version private long version;

  protected Account() {}

  public Account(long owner, String number, String kind) {
    this.owner = owner;
    this.number = number;
    this.kind = kind;
    state = "PENDING";
  }

  public void change(String next) {
    boolean valid =
        switch (state) {
          case "PENDING" -> next.equals("ACTIVE") || next.equals("REJECTED");
          case "ACTIVE" -> next.equals("FROZEN");
          case "FROZEN" -> next.equals("ACTIVE");
          default -> false;
        };
    if (!valid || owner == null) throw new IllegalArgumentException("Invalid state transition");
    state = next;
  }

  public void post(BigDecimal delta) {
    var next = balance.add(delta);
    if (next.signum() < 0 && !kind.equals("CLEARING")) throw new IllegalStateException("Overdraft");
    balance = next;
  }
}
