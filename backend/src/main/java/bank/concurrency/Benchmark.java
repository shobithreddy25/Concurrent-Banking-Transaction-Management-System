package bank.concurrency;

import bank.service.Payments;
import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.IntStream;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
@RequiredArgsConstructor
public class Benchmark {
  private final Payments payments;
  private final JdbcTemplate db;
  private final AtomicBoolean running = new AtomicBoolean();

  private BigDecimal total() {
    return db.queryForObject(
        "select sum(balance) from accounts where kind='LAB'", BigDecimal.class);
  }

  private record Sample(boolean ok, long nanos) {}

  public List<Map<String, Object>> results() {
    return db.queryForList("select * from benchmarks order by id desc limit 20");
  }

  public void run(long admin, int n) throws InterruptedException {
    if (!Set.of(10, 50, 100, 500, 1000).contains(n)) throw new IllegalArgumentException();
    if (!running.compareAndSet(false, true))
      throw new ResponseStatusException(HttpStatus.CONFLICT, "Benchmark in progress");
    try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
      for (String number : List.of("LAB1", "LAB2"))
        payments.simulate(admin, "fund-" + number, "CASH", number, new BigDecimal("10000"));
      BigDecimal before = total();
      var ready = new CountDownLatch(n);
      var start = new CountDownLatch(1);
      var jobs =
          IntStream.range(0, n)
              .mapToObj(
                  i ->
                      CompletableFuture.supplyAsync(
                          () -> {
                            ready.countDown();
                            try {
                              start.await();
                            } catch (InterruptedException e) {
                              Thread.currentThread().interrupt();
                              throw new CompletionException(e);
                            }
                            long t = System.nanoTime();
                            boolean ok;
                            try {
                              ok =
                                  payments
                                      .simulate(
                                          admin,
                                          UUID.randomUUID().toString(),
                                          i % 2 == 0 ? "LAB1" : "LAB2",
                                          i % 2 == 0 ? "LAB2" : "LAB1",
                                          BigDecimal.ONE)
                                      .status()
                                      .equals("SUCCESS");
                            } catch (RuntimeException e) {
                              ok = false;
                            }
                            return new Sample(ok, System.nanoTime() - t);
                          },
                          pool))
              .toList();
      try {
        ready.await();
      } catch (InterruptedException e) {
        start.countDown();
        throw e;
      }
      long t = System.nanoTime();
      start.countDown();
      var samples = jobs.stream().map(CompletableFuture::join).toList();
      double seconds = (System.nanoTime() - t) / 1e9;
      long success = samples.stream().filter(Sample::ok).count();
      double[] ms = samples.stream().mapToDouble(s -> s.nanos / 1e6).sorted().toArray();
      boolean conserved = before.compareTo(total()) == 0;
      // A reporting failure cannot roll back any already committed payments.
      CompletableFuture.runAsync(
              () ->
                  db.update(
                      """
                      insert into benchmarks(requests,succeeded,failed,tps,mean_ms,p95_ms,conserved) values(?,?,?,?,?,?,?)
                      """,
                      n,
                      success,
                      n - success,
                      success / seconds,
                      Arrays.stream(ms).average().orElseThrow(),
                      ms[(int) Math.ceil(n * .95) - 1],
                      conserved),
              pool)
          .join();
    } finally {
      running.set(false);
    }
  }
}
