import com.victorious.bots.CloudBudgetReservations;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.concurrent.*;

public final class CloudBudgetReservationsTest {
  private static final long TODAY = Instant.parse("2026-12-15T23:59:59Z").toEpochMilli();
  private static final long TOMORROW = TODAY + 1000;

  public static void main(String[] args) throws Exception {
    Path file = Files.createTempFile("victorbots-budget-", ".db");
    String url = "jdbc:sqlite:" + file;
    try {
      simultaneous(url);
      restart(url);
    } finally {
      Files.deleteIfExists(file);
    }
    T.done();
  }

  private static void simultaneous(String url) throws Exception {
    JdbcDb setup = new JdbcDb(url);
    setup.exec(CloudBudgetReservations.CREATE_TABLE);
    setup.exec(CloudBudgetReservations.CREATE_INDEX);
    setup.c.close();
    ExecutorService pool = Executors.newFixedThreadPool(2);
    try {
      CyclicBarrier start = new CyclicBarrier(2);
      Callable<String> contender = () -> {
        JdbcDb db = new JdbcDb(url);
        try {
          db.exec("PRAGMA busy_timeout=5000");
          start.await(5, TimeUnit.SECONDS);
          return CloudBudgetReservations.reserve(db, "racing-bot", TODAY, 100, 60);
        } finally {
          db.c.close();
        }
      };
      Future<String> a = pool.submit(contender), b = pool.submit(contender);
      String one = a.get(8, TimeUnit.SECONDS), two = b.get(8, TimeUnit.SECONDS);
      T.check("only one competing reservation can spend the last 60 of 100", (one == null) != (two == null));
    } finally {
      pool.shutdownNow();
    }
  }

  private static void restart(String url) throws Exception {
    JdbcDb db = new JdbcDb(url);
    long cap = 100;
    String first = CloudBudgetReservations.reserve(db, "bot", TODAY, cap, 70);
    T.check("initial reservation succeeds", first != null);
    String second = CloudBudgetReservations.reserve(db, "bot", TODAY, cap, 30);
    T.check("independent fitting request succeeds", second != null);
    T.eq("nothing fits when all remaining tokens are reserved", null,
        CloudBudgetReservations.reserve(db, "bot", TODAY, cap, 1));
    db.c.close();

    db = new JdbcDb(url);
    try {
      T.eq("ambiguous requests remain reserved on reopen", null,
          CloudBudgetReservations.reserve(db, "bot", TODAY, cap, 1));
      T.check("a different bot has a separate budget",
          CloudBudgetReservations.reserve(db, "other-bot", TODAY, cap, 100) != null);
      T.check("unknown outcome closes reservation without releasing charge",
          CloudBudgetReservations.settle(db, first, null));
      T.eq("unknown outcome does not free capacity", null,
          CloudBudgetReservations.reserve(db, "bot", TODAY, cap, 1));
      T.check("duplicate settlement cannot refund an unknown outcome",
          !CloudBudgetReservations.settle(db, first, 0L));
      T.check("known settlement frees only the unused portion",
          CloudBudgetReservations.settle(db, second, 20L));
      T.eq("eleven tokens do not fit after settling for twenty", null,
          CloudBudgetReservations.reserve(db, "bot", TODAY, cap, 11));
      String next = CloudBudgetReservations.reserve(db, "bot", TODAY, cap, 10);
      T.check("exactly ten tokens now fit", next != null);
      T.check("actual usage exceeding the reservation is carried forward", CloudBudgetReservations.settle(db, next, 25L));
      T.eq("actual overage blocks further reservations at the original cap", null,
          CloudBudgetReservations.reserve(db, "bot", TODAY, cap, 1));
      T.eq("overage is not rounded down when the cap grows", null,
          CloudBudgetReservations.reserve(db, "bot", TODAY, 115L, 1));
      T.check("clock crossing midnight does not carry yesterday's usage into today",
          CloudBudgetReservations.reserve(db, "bot", TOMORROW, cap, 100) != null);
      T.eq("invalid ceiling cannot reserve", null,
          CloudBudgetReservations.reserve(db, "bot", TODAY, cap, 0));
    } finally {
      db.c.close();
    }
  }
}
