package bank.controller;

import bank.dto.Order;
import bank.entity.Account;
import bank.repository.*;
import bank.service.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.security.Principal;
import java.util.*;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class Customer {
  private final Accounts accounts;
  private final Banking banking;
  private final Payments payments;
  private final History history;

  public record Open(@NotNull @Pattern(regexp = "SAVINGS|CURRENT") String kind) {}

  @GetMapping("/accounts")
  public List<Account> list(Principal p) {
    return accounts.findByOwner(Long.valueOf(p.getName()));
  }

  @PostMapping("/accounts")
  @ResponseStatus(HttpStatus.CREATED)
  public Account create(Principal p, @RequestBody @Valid Open request) {
    return banking.open(Long.parseLong(p.getName()), request.kind());
  }

  @PostMapping("/transactions")
  public ResponseEntity<Payments.Receipt> send(
      Principal p,
      @RequestHeader("Idempotency-Key") String key,
      @RequestBody @Valid Order request) {
    var receipt = payments.submit(Long.parseLong(p.getName()), key, request);
    return ResponseEntity.status(receipt.reason() == null ? 200 : 422).body(receipt);
  }

  @GetMapping("/transactions")
  public List<Map<String, Object>> history(
      Principal p,
      @RequestParam(defaultValue = "") String kind,
      @RequestParam(defaultValue = "") String status,
      @RequestParam(defaultValue = "") String number,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "false") boolean oldest) {
    return history.read(Long.valueOf(p.getName()), kind, status, number, page, oldest, false);
  }

  @GetMapping("/statement")
  public ResponseEntity<String> statement(
      Principal p, @RequestParam(defaultValue = "") String number) {
    String csv =
        history.read(Long.valueOf(p.getName()), "", "", number, 0, false, true).stream()
            .map(
                row ->
                    row.values().stream()
                        .map(v -> Objects.toString(v, ""))
                        .collect(Collectors.joining(",")))
            .collect(Collectors.joining("\r\n"));
    return ResponseEntity.ok()
        .header("Content-Disposition", "attachment; filename=banksync.csv")
        .contentType(MediaType.parseMediaType("text/csv"))
        .body("Reference,Created,Kind,Source,Target,Amount,Status,Reason,Original\r\n" + csv);
  }
}
