package bank.service;

import bank.audit.Audit;
import java.time.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@RequiredArgsConstructor
public class Identity {
  private final JdbcTemplate db;
  private final BCryptPasswordEncoder bcrypt;
  private final JwtEncoder encoder;
  private final JwtDecoder decoder;
  private final Audit audit;

  public record Session(String access, String refresh) {}

  @Transactional
  public long create(String name, String email, String password, String role) {
    if (password.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 72
        || password.length() < 10) throw new IllegalArgumentException();
    db.update(
        "insert into users(name,email,password,role) values(?,?,?,?)",
        name.strip(),
        email.strip().toLowerCase(Locale.ROOT),
        bcrypt.encode(password),
        role);
    long id = db.queryForObject("select last_insert_id()", Long.class);
    audit.log(id, "REGISTER " + role);
    return id;
  }

  private ResponseStatusException denied() {
    return new ResponseStatusException(
        HttpStatus.UNAUTHORIZED, "Invalid credentials or expired session");
  }

  public Session login(String email, String password) {
    var rows = db.queryForList("select id,password from users where email=?", email);
    if (rows.isEmpty() || !bcrypt.matches(password, (String) rows.getFirst().get("password"))) {
      audit.log(null, "LOGIN FAILED");
      throw denied();
    }
    long id = ((Number) rows.getFirst().get("id")).longValue();
    audit.log(id, "LOGIN");
    return issue(id);
  }

  private String sign(long user, String scope, String jti, Instant expires) {
    var claims =
        JwtClaimsSet.builder()
            .issuer("banksync")
            .subject("" + user)
            .id(jti)
            .issuedAt(Instant.now())
            .expiresAt(expires)
            .claim("scope", scope)
            .build();
    return encoder
        .encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
        .getTokenValue();
  }

  private Session issue(long id) {
    String role = db.queryForObject("select role from users where id=?", String.class, id);
    String jti = UUID.randomUUID().toString();
    Instant end = Instant.now().plusSeconds(604800);
    db.update("insert into refresh_tokens values(?,?,?)", jti, id, java.sql.Timestamp.from(end));
    return new Session(
        sign(id, role, UUID.randomUUID().toString(), Instant.now().plusSeconds(900)),
        sign(id, "REFRESH", jti, end));
  }

  @Transactional
  public Session rotate(String token, boolean logout) {
    Jwt jwt;
    try {
      jwt = decoder.decode(token);
    } catch (JwtException e) {
      throw denied();
    }
    long id = Long.parseLong(jwt.getSubject());
    if (!"REFRESH".equals(jwt.getClaimAsString("scope"))
        || db.update(
                "delete from refresh_tokens where token_id=? and actor=? and expires>now()",
                jwt.getId(),
                id)
            != 1) throw denied();
    audit.log(id, logout ? "LOGOUT" : "REFRESH");
    return logout ? null : issue(id);
  }
}
