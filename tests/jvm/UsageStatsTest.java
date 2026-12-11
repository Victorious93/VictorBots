import com.victorious.bots.*;
import java.util.*;

/** UsageStats: ledger rows as shown to the owner (order, limit clamp, unknown vs zero tokens, error lines) and the totals sentence. */
public final class UsageStatsTest {
  private static void row(Db db, long ts, String purpose, String host, String requested, String reported, Long in, Long out, Long lat, Long ttft, int ok, String err) {
    db.insert(
        "INSERT INTO usage(ts,purpose,host,kind,requested_model,reported_model,in_tokens,out_tokens,latency_ms,ttft_ms,ok,error) VALUES(?,?,?,?,?,?,?,?,?,?,?,?)",
        ts, purpose, host, "CLOUD", requested, reported, in, out, lat, ttft, ok, err);
  }

  public static void main(String[] a) throws Exception {
    Fakes.Env e = Fakes.env();
    Db db = e.db;

    T.eq("empty ledger lists nothing", 0, UsageStats.recent(db, 10).size());
    T.eq(
        "empty ledger totals",
        "0 requests recorded (0 succeeded). Reported tokens: in 0, out 0. 0 successful requests did not report usage and are not counted in these totals.",
        UsageStats.totals(db));

    row(db, 1_000, "CHAT", "api.example.com", "m1", "m1", 10L, 5L, 120L, 40L, 1, "");
    row(db, 2_000, "ROUTINE", "pc.local", "m2", "m2-served", null, null, null, null, 1, "");
    row(db, 3_000, "CHAT", "api.example.com", "", "", null, null, null, null, 0, "HTTP 401 from provider");
    row(db, 4_000, "MEMORY", "api.example.com", "m1", "m1", 0L, 0L, null, null, 1, "");

    List<UsageStats.Row> rows = UsageStats.recent(db, 10);
    T.eq("all four rows returned", 4, rows.size());
    T.eq("newest first", "MEMORY", rows.get(0).purpose);
    T.eq("oldest last", "CHAT", rows.get(3).purpose);
    T.eq("limit is honoured", 2, UsageStats.recent(db, 2).size());
    T.eq("limit below one is raised to one", 1, UsageStats.recent(db, 0).size());
    T.eq("negative limit is raised to one", 1, UsageStats.recent(db, -5).size());
    T.eq("a very large limit returns every row", 4, UsageStats.recent(db, 100000).size());

    UsageStats.Row ok = rows.get(3);
    T.check("ok flag read", ok.ok);
    T.eq("tokens in", Long.valueOf(10), ok.in);
    T.eq("tokens out", Long.valueOf(5), ok.out);
    T.eq("latency", Long.valueOf(120), ok.latency);
    T.eq("first token", Long.valueOf(40), ok.ttft);
    T.eq(
        "line for a fully reported success",
        "✓ chat → api.example.com\n   model m1\n   tokens in/out 10/5  ·  120 ms  ·  first token 40 ms",
        ok.line());

    UsageStats.Row unreported = rows.get(2);
    T.check("missing token counts stay null, not zero", unreported.in == null && unreported.out == null && unreported.latency == null && unreported.ttft == null);
    T.check("line says unknown tokens", unreported.line().contains("tokens in/out unknown/unknown"));
    T.check("line shows the model the server reported when it differs", unreported.line().contains("model m2 (server reported m2-served)"));
    T.check("line has no latency part when unknown", !unreported.line().contains(" ms"));

    UsageStats.Row failed = rows.get(1);
    T.check("failure flag read", !failed.ok);
    T.check("failure line starts with a cross and ends with the error", failed.line().startsWith("✗ chat") && failed.line().endsWith("\n   HTTP 401 from provider"));
    T.check("empty requested model is shown as a dash", failed.line().contains("model —"));

    UsageStats.Row zero = rows.get(0);
    T.eq("a reported zero is zero, not unknown", Long.valueOf(0), zero.in);
    T.check("zero tokens are printed as 0/0", zero.line().contains("tokens in/out 0/0"));
    T.check("a success line carries no error text", !ok.line().contains("HTTP"));

    T.eq(
        "totals count requests, successes, reported tokens and successes without usage",
        "4 requests recorded (3 succeeded). Reported tokens: in 10, out 5. 1 successful requests did not report usage and are not counted in these totals.",
        UsageStats.totals(db));

    T.done();
  }
}
