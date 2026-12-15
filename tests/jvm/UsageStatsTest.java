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

    dailyCloud();
    gatewayAttribution();
    existingLedgerUpgrade();
    T.done();
  }
  private static void dailyCloud() throws Exception {
    Fakes.Env e = Fakes.env();
    long other = e.db.insert("INSERT INTO bots(name,description,instructions,avatar,uid) VALUES('B','d','i','x','other')");
    long today = java.time.Instant.parse("2026-12-15T00:00:00Z").toEpochMilli();
    long now = today + 3600000L;
    dailyRow(e.db, today - 1, e.bot, "CLOUD", 500L, 500L, 1);
    dailyRow(e.db, today, e.bot, "CLOUD", 2L, 3L, 1);
    dailyRow(e.db, now, e.bot, "CLOUD", 5L, 7L, 1);
    dailyRow(e.db, now + 1, e.bot, "CLOUD", 500L, 500L, 1);
    dailyRow(e.db, today, e.bot, "PC", 500L, 500L, 1);
    dailyRow(e.db, today, e.bot, "DROIDCOMMAND", 500L, 500L, 1);
    dailyRow(e.db, today, e.bot, "CLOUD", 500L, 500L, 0);
    dailyRow(e.db, today, e.bot, "CLOUD", 99L, null, 1);
    dailyRow(e.db, today, e.bot, "CLOUD", -1L, 99L, 1);
    dailyRow(e.db, today, null, "CLOUD", 500L, 500L, 1);
    dailyRow(e.db, today, other, "CLOUD", 0L, 0L, 1);
    dailyRow(e.db, today, other, "CLOUD", Long.MAX_VALUE, Long.MAX_VALUE, 1);

    dbLegacy(e.db, today, e.bot);
    e.db.update("UPDATE usage SET bot_uid=? WHERE bot=? AND ts=? AND kind='PC'", "old-incarnation", e.bot, today);
    e.db.update("UPDATE usage SET kind='CLOUD' WHERE bot_uid=?", "old-incarnation");

    List<String> summary = UsageStats.cloudToday(e.db, now);
    T.eq("bots with the same name stay separate", 2, summary.size());
    T.check("UTC bounds, cloud only, complete usage only", summary.get(0).contains("17 reported tokens"));
    T.check("partially reported and malformed usage are unknown", summary.get(0).contains("2 successful requests with unknown usage"));
    T.check("large totals cannot overflow", summary.get(1).contains("18446744073709551614 reported tokens"));
    T.check("reported zero isn't unknown", !summary.get(1).contains("unknown usage"));
    T.eq("a new UTC day starts fresh", 0, UsageStats.cloudToday(e.db, today + 86400000L).size());
  }

  private static void dailyRow(Db db, long ts, Long bot, String kind, Long in, Long out, int ok) {
    String uid = bot == null ? null : db.one("SELECT uid FROM bots WHERE id=?", bot).optString("uid");
    db.insert(
        "INSERT INTO usage(ts,bot,purpose,host,kind,requested_model,reported_model,in_tokens,out_tokens,ok,error,bot_uid) VALUES(?,?,?,?,?,?,?,?,?,?,?,?)",
        ts, bot, "CHAT", "example.test", kind, "m", "m", in, out, ok, "", uid);
  }

  private static void dbLegacy(Db db, long ts, long bot) {
    db.insert("INSERT INTO usage(ts,bot,purpose,host,kind,in_tokens,out_tokens,ok) VALUES(?,?,?,?,?,?,?,?)",
        ts, bot, "CHAT", "example.test", "CLOUD", 500, 500, 1);
  }

  private static void gatewayAttribution() throws Exception {
    Fakes.Env e = Fakes.env();
    Gateway.Req request = new Gateway.Req();
    request.botId = e.bot;
    request.profileOverride = e.cloud;
    request.ownerConfirmed = true;
    request.turns = Collections.emptyList();
    e.gateway.run(request);
    T.eq("gateway logs the stable bot identity", "b-uid", e.db.one("SELECT bot_uid FROM usage").optString("bot_uid"));
    T.check("gateway cloud reply is visible", UsageStats.cloudToday(e.db, System.currentTimeMillis()).get(0).contains("25 reported tokens"));
    e.db.update("DELETE FROM bots WHERE id=?", e.bot);
    e.db.insert("INSERT INTO bots(id,name,description,instructions,avatar,uid) VALUES(?,'replacement','d','i','x','new-uid')", e.bot);
    T.eq("replacement does not inherit deleted bot usage", 0, UsageStats.cloudToday(e.db, System.currentTimeMillis()).size());
    T.eq("legacy ledger remains accessible", 1, UsageStats.recent(e.db, 10).size());
  }

  private static void existingLedgerUpgrade() throws Exception {
    JdbcDb db = new JdbcDb("jdbc:sqlite::memory:");
    for (List<String> step : Arrays.asList(Migrations.v1(), Migrations.v2(), Migrations.v3(),
        Migrations.v4(), Migrations.v5(), Migrations.v6(), Migrations.v7(), Migrations.v8(),
        Migrations.v9(), Migrations.v10())) Migrations.run(db, step);
    long bot = db.insert("INSERT INTO bots(name,description,instructions,avatar,uid) VALUES('old','d','i','x','old-uid')");
    long now = System.currentTimeMillis();
    dbLegacy(db, now, bot);
    db.tx(() -> { Migrations.upgrade(db, 10); return null; });
    T.eq("database upgrade retains older raw usage", 1, UsageStats.recent(db, 10).size());
    T.eq("database upgrade does not guess identity", 0, UsageStats.cloudToday(db, now).size());
  }

}
