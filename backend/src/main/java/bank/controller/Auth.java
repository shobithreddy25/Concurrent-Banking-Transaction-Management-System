package bank.controller;

import bank.audit.Audit;
import bank.service.Identity;
import jakarta.validation.*;
import jakarta.validation.constraints.*;
import java.security.Principal;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api")
public class Auth {
  private final Identity identity;
  private final JdbcTemplate db;
  private final Audit audit;

  public record Credentials(
      @NotBlank @Email @Size(max = 160) String email,
      @NotBlank @Size(min = 10, max = 72) String password) {}

  public record Registration(
      @NotBlank @Size(max = 80) String name, @NotNull @Valid Credentials credentials) {}

  public record Token(@NotBlank String refresh) {}

  public record Profile(@NotBlank @Size(max = 80) String name) {}

  @PostMapping("/auth/register")
  @ResponseStatus(HttpStatus.CREATED)
  public Identity.Session register(@Valid @RequestBody Registration r) {
    var c = r.credentials();
    identity.create(r.name(), c.email(), c.password(), "CUSTOMER");
    return identity.login(c.email(), c.password());
  }

  @PostMapping("/auth/login")
  public Identity.Session login(@Valid @RequestBody Credentials c) {
    return identity.login(c.email(), c.password());
  }

  @PostMapping("/auth/refresh")
  public Identity.Session refresh(@Valid @RequestBody Token t) {
    return identity.rotate(t.refresh(), false);
  }

  @PostMapping("/auth/logout")
  public void logout(@Valid @RequestBody Token t) {
    identity.rotate(t.refresh(), true);
  }

  @GetMapping("/me")
  public Map<String, Object> me(Principal p) {
    return db.queryForMap("select id,name,email,role from users where id=?", p.getName());
  }

  @PutMapping("/me")
  public Map<String, Object> rename(Principal p, @Valid @RequestBody Profile r) {
    db.update("update users set name=? where id=?", r.name().strip(), p.getName());
    audit.log(Long.valueOf(p.getName()), "UPDATE PROFILE");
    return me(p);
  }
}
