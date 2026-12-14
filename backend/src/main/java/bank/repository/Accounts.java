package bank.repository;

import bank.entity.Account;
import jakarta.persistence.LockModeType;
import java.util.*;
import org.springframework.data.jpa.repository.*;

public interface Accounts extends JpaRepository<Account, Long> {
  List<Account> findByOwner(Long id);

  List<Account> findByOwnerIsNotNull();

  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select a from Account a where a.number=?1")
  Optional<Account> lock(String number);
}
