import com.victorious.bots.*;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.*;
import org.json.JSONObject;

/** Daily direct-cloud token and cost budget: settings, totals, 80% warning, 100% block, UTC reset, estimates, DroidCommand/PC exemption. */
public final class CloudBudgetTest {
  static final List<Rules.Turn> TURNS = Arrays.asList(new Rules.Turn("system", "You are helpful."), new Rules.Turn("user", "hello world this is a test message"));
  static final long DAY = 86_400_000L;

  static Gateway.Req req(Fakes.Env e, long profile) {
    Gateway.Req r = new Gateway.Req();
    r.purpose = Policy.Purpose.CHAT;
    r.botId = e.bot;
    r.profileOverride = profile;
    r.ownerConfirmed = true;
    r.turns = TURNS;
    return r;
  }

  static String deniedMessage(Fakes.Env e, long profile) {
    try {
      e.gateway.run(req(e, profile));
      return "";
    } catch (Gateway.Denied d) {
      return d.getMessage();
    } catch (Exception ex) {
      return "other: " + ex;
    }
  }

  static void usage(Db db, long ts, Long profile, String kind, Long in, Long out, Long estIn, Long estOut, int ok) {
    db.insert("INSERT INTO usage(ts,profile,purpose,host,kind,in_tokens,out_tokens,est_in,est_out,ok) VALUES(?,?,?,?,?,?,?,?,?,?)",
        ts, profile, "CHAT", "h", kind, in, out, estIn, estOut, ok);
  }

  static void price(Fakes.Env e, long profile, String in, String out) throws Exception {
    Profile p = e.profiles.get(profile);
    JSONObject caps = new JSONObject(p.caps.toString());
    if (in == null) caps.remove("price_in_per_m"); else caps.put("price_in_per_m", new BigDecimal(in));
    if (out == null) caps.remove("price_out_per_m"); else caps.put("price_out_per_m", new BigDecimal(out));
    e.db.update("UPDATE profiles SET caps=? WHERE id=?", caps.toString(), profile);
  }

  public static void main(String[] a) throws Exception {
    settings();
    math();
    gateway();
    migration();
    T.done();
  }

  static void settings() {
    Fakes.MemKV kv = new Fakes.MemKV();
    T.check("no limits by default", !CloudBudget.load(kv).any());
    T.eq("blank token limit is off", null, CloudBudget.parseTokenLimit("   "));
    T.eq("null token limit is off", null, CloudBudget.parseTokenLimit(null));
    T.eq("token limit parsed", Long.valueOf(50000), CloudBudget.parseTokenLimit(" 50,000 "));
    T.eq("token limit 1 allowed", Long.valueOf(1), CloudBudget.parseTokenLimit("1"));
    T.throwsIae("zero token limit refused", () -> CloudBudget.parseTokenLimit("0"));
    T.throwsIae("negative token limit refused", () -> CloudBudget.parseTokenLimit("-5"));
    T.throwsIae("decimal token limit refused", () -> CloudBudget.parseTokenLimit("1.5"));
    T.throwsIae("text token limit refused", () -> CloudBudget.parseTokenLimit("lots"));
    T.throwsIae("huge token limit refused", () -> CloudBudget.parseTokenLimit("1000000000001"));
    T.throwsIae("overflow token limit refused", () -> CloudBudget.parseTokenLimit("99999999999999999999"));
    T.eq("blank cost limit is off", null, CloudBudget.parseCostLimit(""));
    T.eq("cost limit parsed", "0.5", CloudBudget.parseCostLimit("$0.50").toPlainString());
    T.eq("whole dollar cost limit", "2", CloudBudget.parseCostLimit("2").toPlainString());
    T.eq("leading dot cost limit", "0.25", CloudBudget.parseCostLimit(".25").toPlainString());
    T.throwsIae("zero cost refused", () -> CloudBudget.parseCostLimit("0"));
    T.throwsIae("zero decimal cost refused", () -> CloudBudget.parseCostLimit("0.00"));
    T.throwsIae("negative cost refused", () -> CloudBudget.parseCostLimit("-1"));
    T.throwsIae("NaN cost refused", () -> CloudBudget.parseCostLimit("NaN"));
    T.throwsIae("exponent cost refused", () -> CloudBudget.parseCostLimit("1e3"));
    T.throwsIae("too many decimals refused", () -> CloudBudget.parseCostLimit("0.0000001"));
    T.throwsIae("too large cost refused", () -> CloudBudget.parseCostLimit("1000001"));

    CloudBudget.save(kv, "1000", "1.25");
    T.eq("saved token limit persists", Long.valueOf(1000), CloudBudget.load(kv).tokens);
    T.eq("saved cost limit persists", "1.25", CloudBudget.load(kv).usd.toPlainString());
    T.eq("token field shows saved value", "1000", CloudBudget.tokenField(kv));
    T.eq("cost field shows saved value", "1.25", CloudBudget.costField(kv));
    T.throwsIae("invalid save refused", () -> CloudBudget.save(kv, "abc", "3"));
    T.eq("invalid save keeps old token limit", Long.valueOf(1000), CloudBudget.load(kv).tokens);
    T.eq("invalid save keeps old cost limit", "1.25", CloudBudget.load(kv).usd.toPlainString());
    T.throwsIae("invalid cost refuses the whole save", () -> CloudBudget.save(kv, "2000", "-1"));
    T.eq("refused save leaves token limit unchanged", Long.valueOf(1000), CloudBudget.load(kv).tokens);
    CloudBudget.save(kv, "", "");
    T.check("blank fields clear both limits", !CloudBudget.load(kv).any());
    T.eq("cleared token field is blank", "", CloudBudget.tokenField(kv));
    kv.put(CloudBudget.KEY_TOKENS, "garbage");
    kv.put(CloudBudget.KEY_COST, "-3");
    T.check("unreadable stored limits are treated as off", !CloudBudget.load(kv).any());
    T.check("null settings means off", !CloudBudget.load(null).any());

    JSONObject caps = new JSONObject();
    T.eq("missing price is null", null, CloudBudget.price(caps, "price_in_per_m"));
    caps.put("price_in_per_m", 2.5);
    T.eq("price read", 0, new BigDecimal("2.5").compareTo(CloudBudget.price(caps, "price_in_per_m")));
    caps.put("price_in_per_m", -1);
    T.eq("negative stored price ignored", null, CloudBudget.price(caps, "price_in_per_m"));
    caps.put("price_in_per_m", "abc");
    T.eq("non-numeric stored price ignored", null, CloudBudget.price(caps, "price_in_per_m"));
  }

  static void math() throws Exception {
    Fakes.Env e = Fakes.env();
    Fakes.MemKV kv = e.kv;
    long today = java.time.Instant.parse("2026-12-19T00:00:00Z").toEpochMilli();
    long now = today + 10 * 3600_000L;
    T.eq("UTC day start matches #112", today, CloudBudget.utcDayStart(now));
    T.eq("UTC midnight belongs to the new day", today + DAY, CloudBudget.utcDayStart(today + DAY));

    CloudBudget.Status s = CloudBudget.status(e.db, kv, now);
    T.eq("no limits: level OFF", CloudBudget.Level.OFF, s.level());
    T.check("no limits: not blocked", !s.blocked());

    // Reported usage only.
    usage(e.db, today - 1, e.cloud, "CLOUD", 10_000L, 0L, null, null, 1);        // yesterday
    usage(e.db, today + 60_000L, e.cloud, "CLOUD", 300L, 100L, null, null, 1);    // 400
    usage(e.db, now, e.cloud, "CLOUD", 200L, 100L, null, null, 1);               // 300
    usage(e.db, now + 1, e.cloud, "CLOUD", 9_000L, 0L, null, null, 1);           // future, excluded
    usage(e.db, now, e.pc, "PC", 9_000L, 0L, null, null, 1);                     // PC, excluded
    usage(e.db, now, e.dca, "DROIDCOMMAND", 9_000L, 0L, null, null, 1);          // DroidCommand, excluded
    usage(e.db, now, e.cloud, "CLOUD", 9_000L, 0L, null, null, 0);               // failed, excluded
    s = CloudBudget.status(e.db, kv, now);
    T.eq("today counts successful direct cloud rows inside the UTC day only", BigInteger.valueOf(700), s.tokens);
    T.eq("two reported requests", 2L, s.reportedRequests);
    T.eq("no estimates used", 0L, s.estimatedRequests);

    CloudBudget.save(kv, "1000", "");
    s = CloudBudget.status(e.db, kv, now);
    T.eq("70% of token limit is OK", CloudBudget.Level.OK, s.level());
    T.eq("OK has no warning text", "", CloudBudget.warning(s));

    usage(e.db, now, e.cloud, "CLOUD", 100L, 0L, null, null, 1);                 // 800
    s = CloudBudget.status(e.db, kv, now);
    T.eq("exactly 80% warns", CloudBudget.Level.WARN, s.level());
    T.check("warning names usage and limit", CloudBudget.warning(s).contains("800 of 1000 tokens"));
    T.check("warning says where to change limits", CloudBudget.warning(s).contains("More → Usage & requests → Daily cloud budget"));
    T.check("reported-only totals are not labelled estimated", !CloudBudget.warning(s).contains("estimated"));
    T.check("summary shows tokens against limit", CloudBudget.summary(s).get(0).contains("Tokens today: 800 of 1000"));
    T.check("summary marks 80%", CloudBudget.summary(s).get(0).contains("80% · 80% reached"));
    T.check("summary says cost limit off", CloudBudget.summary(s).get(1).equals("Daily cost limit: off"));

    usage(e.db, now, e.cloud, "CLOUD", 199L, 0L, null, null, 1);                 // 999
    T.eq("99.9% still warns, not blocked", CloudBudget.Level.WARN, CloudBudget.status(e.db, kv, now).level());
    usage(e.db, now, e.cloud, "CLOUD", 1L, 0L, null, null, 1);                   // 1000
    s = CloudBudget.status(e.db, kv, now);
    T.eq("exactly 100% blocks", CloudBudget.Level.BLOCKED, s.level());
    T.check("blocked notice is actionable", CloudBudget.blockedNotice(s).contains("raise or clear the limit in More → Usage & requests → Daily cloud budget"));
    T.check("blocked notice names the reset", CloudBudget.blockedNotice(s).contains("00:00 UTC"));
    T.check("blocked notice mentions DroidCommand or PC", CloudBudget.blockedNotice(s).contains("DroidCommand or PC"));

    // UTC reset: the same rows are yesterday at the next UTC midnight.
    s = CloudBudget.status(e.db, kv, today + DAY);
    T.eq("new UTC day starts at zero", BigInteger.ZERO, s.tokens);
    T.eq("new UTC day is not blocked", CloudBudget.Level.OK, s.level());
    T.eq("one millisecond before UTC midnight still blocked", CloudBudget.Level.BLOCKED, CloudBudget.status(e.db, kv, today + DAY - 1).level());

    // Estimates: provider omitted usage.
    Fakes.Env f = Fakes.env();
    usage(f.db, now, f.cloud, "CLOUD", 100L, 50L, 999L, 999L, 1);                // reported wins over estimate
    usage(f.db, now, f.cloud, "CLOUD", null, null, 200L, 100L, 1);               // estimated 300
    usage(f.db, now, f.cloud, "CLOUD", 40L, null, null, 10L, 1);                 // reported in + estimated out = 50
    usage(f.db, now, f.cloud, "CLOUD", null, null, null, null, 1);               // unknown (older row)
    s = CloudBudget.status(f.db, f.kv, now);
    T.eq("estimates fill in only missing counts", BigInteger.valueOf(500), s.tokens);
    T.eq("reported request counted as reported", 1L, s.reportedRequests);
    T.eq("two requests used estimates", 2L, s.estimatedRequests);
    T.eq("request with no counts at all is unknown", 1L, s.unknownRequests);
    T.check("totals with estimates are labelled", CloudBudget.summary(s).get(2).contains("2 estimated because the provider did not report usage"));
    T.check("unknown usage is listed separately", CloudBudget.summary(s).get(2).contains("1 with unknown usage (not counted)"));
    CloudBudget.save(f.kv, "500", "");
    s = CloudBudget.status(f.db, f.kv, now);
    T.eq("estimated usage counts toward the block", CloudBudget.Level.BLOCKED, s.level());
    T.check("blocked notice labels estimates", CloudBudget.blockedNotice(s).contains("(partly estimated)"));

    // Cost.
    Fakes.Env c = Fakes.env();
    price(c, c.cloud, "2", "10");                                                 // $2 / 1M in, $10 / 1M out
    usage(c.db, now, c.cloud, "CLOUD", 100_000L, 10_000L, null, null, 1);        // 0.2 + 0.1 = $0.30
    s = CloudBudget.status(c.db, c.kv, now);
    T.eq("cost from owner prices", 0, new BigDecimal("0.30").compareTo(s.cost));
    CloudBudget.save(c.kv, "", "0.40");
    T.eq("75% of cost limit is OK", CloudBudget.Level.OK, CloudBudget.status(c.db, c.kv, now).level());
    usage(c.db, now, c.cloud, "CLOUD", 10_000L, 1_000L, null, null, 1);          // +0.03 = $0.33
    T.eq("82.5% of cost limit warns", CloudBudget.Level.WARN, CloudBudget.status(c.db, c.kv, now).level());
    T.check("cost warning shows dollars", CloudBudget.warning(CloudBudget.status(c.db, c.kv, now)).contains("$0.33 of $0.40"));
    usage(c.db, now, c.cloud, "CLOUD", 30_000L, 1_000L, null, null, 1);          // +0.07 = $0.40
    s = CloudBudget.status(c.db, c.kv, now);
    T.eq("100% of cost limit blocks", CloudBudget.Level.BLOCKED, s.level());
    T.eq("token level stays off when only a cost limit is set", CloudBudget.Level.OFF, s.tokenLevel);
    T.check("summary shows cost against limit", CloudBudget.summary(s).get(1).startsWith("Estimated cost today: $0.40 of $0.40"));

    // Unpriced profile: cost cannot be computed, tokens still count.
    long other = c.profiles.save(0, "Other cloud", Policy.Kind.CLOUD, "https://other.example.com/v1", "m", "", null);
    usage(c.db, now, other, "CLOUD", 5_000_000L, 0L, null, null, 1);
    s = CloudBudget.status(c.db, c.kv, now);
    T.eq("unpriced requests add no cost", 0, new BigDecimal("0.40").compareTo(s.cost));
    T.eq("unpriced requests are counted as unpriced", 1L, s.unpricedRequests);
    T.check("summary lists unpriced requests", String.join(" ", CloudBudget.summary(s)).contains("1 to profiles without prices (not counted in cost)"));
    price(c, other, "1", null);
    s = CloudBudget.status(c.db, c.kv, now);
    T.eq("a profile with only one price is still unpriced", 1L, s.unpricedRequests);
    price(c, c.cloud, "2", "10");

    // Either limit can block.
    Fakes.Env b = Fakes.env();
    price(b, b.cloud, "1000", "1000");
    usage(b.db, now, b.cloud, "CLOUD", 1000L, 1000L, null, null, 1);             // $2.00, 2000 tokens
    CloudBudget.save(b.kv, "1000000", "1");
    s = CloudBudget.status(b.db, b.kv, now);
    T.eq("cost limit blocks even when tokens are far below", CloudBudget.Level.BLOCKED, s.level());
    CloudBudget.save(b.kv, "1500", "100");
    T.eq("token limit blocks even when cost is far below", CloudBudget.Level.BLOCKED, CloudBudget.status(b.db, b.kv, now).level());

    T.eq("80% boundary uses exact comparison", CloudBudget.Level.WARN, CloudBudget.level(new BigDecimal("0.8"), BigDecimal.ONE));
    T.eq("just under 80% is OK", CloudBudget.Level.OK, CloudBudget.level(new BigDecimal("0.7999999"), BigDecimal.ONE));
    T.eq("usd formatting", "$0.40", CloudBudget.usd(new BigDecimal("0.4")));
    T.eq("usd formatting small", "$0.000123", CloudBudget.usd(new BigDecimal("0.000123")));
  }

  static void gateway() throws Exception {
    Fakes.Env e = Fakes.env();
    e.profiles.setDefault(e.cloud);
    e.kv.put(Profiles.GLOBAL_POLICY, Policy.Mode.ALLOW_CLOUD.id);
    e.db.update("UPDATE bots SET profile=? WHERE id=?", e.cloud, e.bot);

    // No limits: nothing changes.
    e.gateway.settings = e.kv;
    T.eq("no limits: cloud request goes through", "", deniedMessage(e, 0));
    JSONObject row = e.db.one("SELECT * FROM usage ORDER BY id DESC LIMIT 1");
    T.check("successful cloud request stores estimates", row.has("est_in") && row.has("est_out"));
    T.eq("reported usage stored unchanged", 20L, row.optLong("in_tokens"));

    // Token limit reached: blocked before sending.
    long now = System.currentTimeMillis();
    e.db.exec("DELETE FROM usage");
    usage(e.db, now, e.cloud, "CLOUD", 500L, 500L, null, null, 1);
    CloudBudget.save(e.kv, "1000", "");
    e.calls.clear();
    String msg = deniedMessage(e, 0);
    T.check("at 100% the cloud turn is refused", msg.startsWith("Daily cloud budget reached"));
    T.eq("refused turn made no network call", 0, e.calls.size());
    JSONObject blocked = e.db.one("SELECT * FROM usage ORDER BY id DESC LIMIT 1");
    T.eq("refusal is recorded in the ledger", "daily cloud budget reached", blocked.optString("error"));
    T.eq("refusal is recorded as not ok", 0L, blocked.optLong("ok"));

    // PC is never blocked by the cloud budget.
    e.calls.clear();
    T.eq("PC request is not blocked by the cloud budget", "", deniedMessage(e, e.pc));
    T.eq("PC request was sent", 1, e.calls.size());
    T.check("PC rows store no cloud estimates", !e.db.one("SELECT * FROM usage ORDER BY id DESC LIMIT 1").has("est_in"));

    // DroidCommand never reaches the budget: Gateway refuses it for its own consent reason.
    String dca = deniedMessage(e, e.dca);
    T.check("DroidCommand refusal is its own, not the budget", !dca.isEmpty() && !dca.contains("budget"));

    // 80%: allowed.
    CloudBudget.save(e.kv, "1250", "");
    e.calls.clear();
    T.eq("at 80% the cloud turn is still sent", "", deniedMessage(e, 0));
    T.eq("warned turn was sent", 1, e.calls.size());

    // Clearing limits restores sending even far above.
    CloudBudget.save(e.kv, "1", "");
    T.check("tiny limit blocks", deniedMessage(e, 0).startsWith("Daily cloud budget reached"));
    CloudBudget.save(e.kv, "", "");
    T.eq("clearing limits unblocks", "", deniedMessage(e, 0));

    // Yesterday's usage does not block today.
    e.db.exec("DELETE FROM usage");
    long todayStart = CloudBudget.utcDayStart(System.currentTimeMillis());
    usage(e.db, todayStart - 1, e.cloud, "CLOUD", 5000L, 5000L, null, null, 1);
    CloudBudget.save(e.kv, "100", "");
    T.eq("usage from the previous UTC day does not count", "", deniedMessage(e, 0));

    // Provider that omits usage: estimate stored and used.
    Fakes.Env g = Fakes.env();
    g.kv.put(Profiles.GLOBAL_POLICY, Policy.Mode.ALLOW_CLOUD.id);
    g.gateway.settings = g.kv;
    g.transport = (cfg, turns, stream, sink, cancel) -> {
      g.calls.add(cfg.base);
      Provider.Reply r = new Provider.Reply();
      r.text = "a reply without any usage numbers at all, long enough to estimate";
      return r;
    };
    g.gateway.run(req(g, g.cloud));
    JSONObject est = g.db.one("SELECT * FROM usage ORDER BY id DESC LIMIT 1");
    T.check("unreported usage stays unknown in the reported columns", !est.has("in_tokens") && !est.has("out_tokens"));
    CloudBudget.Status s = CloudBudget.status(g.db, g.kv, System.currentTimeMillis());
    T.check("unreported request counted from its estimate", s.tokens.signum() > 0 && s.estimatedRequests == 1 && s.unknownRequests == 0);
    T.eq("#112 readout still treats it as unknown", true, UsageStats.cloudToday(g.db, System.currentTimeMillis()).get(0).contains("unknown usage"));

    // Gateway without settings (older callers, tests) never enforces.
    Fakes.Env n = Fakes.env();
    n.kv.put(Profiles.GLOBAL_POLICY, Policy.Mode.ALLOW_CLOUD.id);
    CloudBudget.save(n.kv, "1", "");
    usage(n.db, System.currentTimeMillis(), n.cloud, "CLOUD", 50L, 50L, null, null, 1);
    T.eq("gateway without settings does not enforce", "", deniedMessage(n, n.cloud));
  }

  static void migration() throws Exception {
    JdbcDb db = new JdbcDb("jdbc:sqlite::memory:");
    for (List<String> step : Arrays.asList(Migrations.v1(), Migrations.v2(), Migrations.v3(), Migrations.v4(), Migrations.v5(),
        Migrations.v6(), Migrations.v7(), Migrations.v8(), Migrations.v9(), Migrations.v10(), Migrations.v11())) Migrations.run(db, step);
    long bot = db.insert("INSERT INTO bots(name,description,instructions,avatar,uid) VALUES('old','d','i','x','old-uid')");
    long now = System.currentTimeMillis();
    db.insert("INSERT INTO usage(ts,bot,purpose,host,kind,in_tokens,out_tokens,ok,bot_uid) VALUES(?,?,?,?,?,?,?,?,?)", now, bot, "CHAT", "h", "CLOUD", 7, 3, 1, "old-uid");
    db.insert("INSERT INTO usage(ts,bot,purpose,host,kind,ok,bot_uid) VALUES(?,?,?,?,?,?,?)", now, bot, "CHAT", "h", "CLOUD", 1, "old-uid");
    db.tx(() -> { Migrations.upgrade(db, 11); return null; });
    T.eq("schema version is 12", 12, Migrations.VERSION);
    T.eq("v11->v12 keeps usage rows", 2L, db.count("SELECT COUNT(*) n FROM usage"));
    T.eq("v11->v12 keeps reported tokens", 7L, db.one("SELECT in_tokens FROM usage ORDER BY id LIMIT 1").optLong("in_tokens"));
    T.eq("v11->v12 keeps bot attribution", "old-uid", db.one("SELECT bot_uid FROM usage ORDER BY id LIMIT 1").optString("bot_uid"));
    T.check("older rows have no estimates", !db.one("SELECT * FROM usage ORDER BY id LIMIT 1").has("est_in"));
    CloudBudget.Status s = CloudBudget.status(db, new Fakes.MemKV(), now);
    T.eq("older reported row still counted", BigInteger.valueOf(10), s.tokens);
    T.eq("older unreported row is unknown, not estimated", 1L, s.unknownRequests);
    T.check("#112 readout unchanged after upgrade", UsageStats.cloudToday(db, now).get(0).contains("10 reported tokens"));
    JdbcDb fresh = new JdbcDb("jdbc:sqlite::memory:");
    fresh.tx(() -> { Migrations.upgrade(fresh, 0); return null; });
    fresh.insert("INSERT INTO usage(ts,purpose,host,kind,ok,est_in,est_out) VALUES(?,?,?,?,?,?,?)", now, "CHAT", "h", "CLOUD", 1, 1, 2);
    T.eq("fresh install has estimate columns", 2L, fresh.one("SELECT est_out FROM usage").optLong("est_out"));
  }
}
