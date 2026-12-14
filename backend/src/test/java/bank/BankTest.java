package bank;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import bank.concurrency.Benchmark;
import bank.dto.Order;
import bank.fraud.RiskRules;
import bank.repository.Accounts;
import bank.service.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.*;
import java.util.stream.IntStream;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.*;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.MySQLContainer;

@SpringBootTest(properties = "demo.enabled=false")
@AutoConfigureMockMvc
class BankTest {
  static final String SECRET = UUID.randomUUID().toString();
  static MySQLContainer<?> mysql;

  @DynamicPropertySource
  static void config(DynamicPropertyRegistry r) {
    r.add("bank.secret", () -> SECRET);
    if (System.getenv("TEST_DB_URL") == null) {
      mysql = new MySQLContainer<>("mysql:8.4");
      mysql.start();
      r.add("spring.datasource.url", mysql::getJdbcUrl);
      r.add("spring.datasource.username", mysql::getUsername);
      r.add("spring.datasource.password", mysql::getPassword);
    } else
      for (String k : List.of("url", "username", "password"))
        r.add(
            "spring.datasource." + k,
            () -> System.getenv("TEST_DB_" + (k.equals("username") ? "USER" : k.toUpperCase())));
  }

  @Autowired Identity identity;
  @Autowired Payments payments;
  @Autowired Banking banking;
  @Autowired Accounts accounts;
  @Autowired JdbcTemplate db;
  @Autowired MockMvc web;
  @Autowired ObjectMapper json;
  @Autowired Benchmark lab;
  @MockitoSpyBean RiskRules rules;
  long user;
  String a, b, email, password;

  String key() {
    return UUID.randomUUID().toString();
  }

  @BeforeEach
  void setup() {
    email = key() + "@example.test";
    password = key();
    user = identity.create("Test", email, password, "CUSTOMER");
    a = open();
    b = open();
  }

  String open() {
    var account = banking.open(user, "SAVINGS");
    assertThat(account.getState()).isEqualTo("PENDING");
    return banking.state(user, account.getNumber(), "ACTIVE").getNumber();
  }

  BigDecimal balance(String number) {
    return db.queryForObject(
        "select balance from accounts where number=?", BigDecimal.class, number);
  }

  Order order(String kind, String from, String to, int value) {
    return new Order(kind, from, to, BigDecimal.valueOf(value));
  }

  Payments.Receipt pay(String kind, String from, String to, int value) {
    return payments.submit(user, key(), order(kind, from, to, value));
  }

  void fund(int n) {
    assertThat(pay("DEPOSIT", a, null, n).status()).isEqualTo("SUCCESS");
  }

  @AfterEach
  void reconcile() {
    assertThat(
            db.queryForObject(
                """
                select count(*) from (select t.ref from transactions t left join ledger_entries l on t.ref=l.ref
                group by t.ref,t.status having coalesce(sum(delta),0)<>0 or count(delta)<>if(t.status='FAILED',0,2)) x
                """,
                Integer.class))
        .isZero();
    assertThat(
            db.queryForObject(
                """
                select count(*) from accounts a where balance<>coalesce((select sum(delta) from ledger_entries where account=a.id),0)
                or (balance<0 and kind<>'CLEARING')
                """,
                Integer.class))
        .isZero();
  }

  @Test
  void authenticationAndRoles() throws Exception {
    String body = json.writeValueAsString(Map.of("email", email, "password", password));
    web.perform(get("/api/accounts")).andExpect(status().isUnauthorized());
    web.perform(
            post("/api/auth/login")
                .contentType("application/json")
                .content(body.replace(password, key())))
        .andExpect(status().isUnauthorized());
    var session =
        json.readValue(
            web.perform(post("/api/auth/login").contentType("application/json").content(body))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString(),
            Identity.Session.class);
    String bearer = "Bearer " + session.access();
    web.perform(get("/api/admin/stats").header("Authorization", bearer))
        .andExpect(status().isForbidden());
    web.perform(get("/api/accounts").header("Authorization", "Bearer " + session.refresh()))
        .andExpect(status().isForbidden());
    web.perform(get("/api/accounts").header("Authorization", bearer))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.length()").value(2));
    web.perform(
            post("/api/transactions")
                .header("Authorization", bearer)
                .header("Idempotency-Key", key())
                .contentType("application/json")
                .content(json.writeValueAsString(order("DEPOSIT", "bad", null, 1))))
        .andExpect(status().isBadRequest());
    var rotated = identity.rotate(session.refresh(), false);
    assertThatThrownBy(() -> identity.rotate(session.refresh(), false)).hasMessageContaining("401");
    identity.rotate(rotated.refresh(), true);
  }

  @Test
  void movesAndReverses() {
    fund(500);
    pay("WITHDRAW", a, null, 100);
    var transfer = pay("TRANSFER", a, b, 200);
    assertThat(balance(a)).isEqualByComparingTo("200");
    assertThat(balance(b)).isEqualByComparingTo("200");
    var reversed = payments.reverse(user, transfer.ref());
    assertThat(payments.reverse(user, transfer.ref())).isEqualTo(reversed);
    assertThat(balance(a)).isEqualByComparingTo("400");
    assertThat(balance(b)).isZero();
    assertThat(pay("TRANSFER", a, b, 401).reason()).isEqualTo("Insufficient funds");
    assertThat(pay("TRANSFER", a, "000000000000", 1).reason()).isEqualTo("Unknown recipient");
    banking.state(user, b, "FROZEN");
    assertThat(pay("TRANSFER", a, b, 10).reason()).isEqualTo("Inactive account");
    banking.state(user, b, "ACTIVE");
    assertThat(balance(a)).isEqualByComparingTo("400");
  }

  @Test
  void ownership() {
    long other = identity.create("Other", key() + "@example.test", key(), "CUSTOMER");
    assertThatThrownBy(() -> payments.submit(other, key(), order("DEPOSIT", a, null, 10)))
        .hasMessageContaining("403");
  }

  @Test
  void rollbackAfterBothWrites() {
    fund(10);
    String k = key();
    var o = order("TRANSFER", a, b, 7);
    doThrow(new IllegalStateException("injected"))
        .when(rules)
        .evaluate(eq(user), anyString(), any(), anyBoolean());
    assertThatThrownBy(() -> payments.submit(user, k, o)).hasMessageContaining("injected");
    assertThat(balance(a)).isEqualByComparingTo("10");
    assertThat(balance(b)).isZero();
    assertThat(
            db.queryForObject(
                "select count(*) from idempotency_keys where actor=? and request_key=?",
                Integer.class,
                user,
                k))
        .isZero();
  }

  @Test
  void fraud() {
    fund(150000);
    var denied = pay("TRANSFER", a, b, 100001);
    assertThat(denied.reason()).isEqualTo("Daily limit");
    assertThat(
            db.queryForObject(
                "select risk from fraud_alerts where ref=?", String.class, denied.ref()))
        .isEqualTo("HIGH");
    for (int i = 0; i < 3; i++) pay("WITHDRAW", b, null, 10);
    assertThat(
            db.queryForObject(
                "select count(*) from fraud_alerts f join transactions t on f.ref=t.ref where"
                    + " actor=? and reasons like '%Repeated declines%'",
                Integer.class, user))
        .isPositive();
  }

  List<Payments.Receipt> race(java.util.function.IntFunction<Payments.Receipt> task) {
    try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
      var gate = new CyclicBarrier(40);
      var jobs =
          IntStream.range(0, 40)
              .mapToObj(
                  i ->
                      pool.submit(
                          () -> {
                            gate.await(10, TimeUnit.SECONDS);
                            return task.apply(i);
                          }))
              .toList();
      return jobs.stream()
          .map(
              f -> {
                try {
                  return f.get(45, TimeUnit.SECONDS);
                } catch (Exception e) {
                  throw new AssertionError(e);
                }
              })
          .toList();
    }
  }

  @Test
  void duplicateRace() {
    String k = key();
    var result = race(i -> payments.submit(user, k, order("DEPOSIT", a, null, 10)));
    assertThat(result.stream().distinct().count()).isOne();
    assertThat(balance(a)).isEqualByComparingTo("10");
    assertThatThrownBy(() -> payments.submit(user, k, order("DEPOSIT", a, null, 11)))
        .hasMessageContaining("409");
  }

  @Test
  void cannotOverspend() {
    fund(50);
    var result = race(i -> pay("WITHDRAW", a, null, 5));
    assertThat(result.stream().filter(r -> r.status().equals("SUCCESS")).count()).isEqualTo(10);
    assertThat(balance(a)).isZero();
  }

  @Test
  void opposingTransfers() {
    fund(100);
    pay("DEPOSIT", b, null, 100);
    var result = race(i -> pay("TRANSFER", i % 2 == 0 ? a : b, i % 2 == 0 ? b : a, 4));
    assertThat(result).allMatch(r -> r.status().equals("SUCCESS"));
    assertThat(balance(a)).isEqualByComparingTo("100");
    assertThat(balance(b)).isEqualByComparingTo("100");
  }

  @Test
  void benchmark() throws Exception {
    lab.run(user, 10);
    assertThat(lab.results().getFirst().get("succeeded")).isEqualTo(10);
  }
}
