import com.victorious.bots.*;
import org.json.JSONObject;

/** Tiers edge cases: reply wording, staleness, clock skew, corrupt stored reports. A report never enables anything. */
public final class TiersTest {
  static Tiers.Report from(String tiersJson, long now) {
    String raw = "{\"v\":1,\"ok\":true" + (tiersJson == null ? "" : ",\"tiers\":" + tiersJson) + "}";
    return Tiers.fromReply(DcaExecCodec.parse(raw), now);
  }

  public static void main(String[] a) throws Exception {
    long now = 10_000_000L;

    // wording variants normalise to available / unavailable / unknown
    Tiers.Report r = from("{\"shizuku\":\"running\",\"root\":\"absent\"}", now);
    T.eq("running reads as available", Tiers.Status.AVAILABLE, r.of(Policy.Tier.SHIZUKU, now));
    T.eq("absent reads as unavailable", Tiers.Status.UNAVAILABLE, r.of(Policy.Tier.ROOT, now));
    r = from("{\"shizuku\":\"  PRESENT \",\"root\":\"not_running\"}", now);
    T.eq("case and spaces are ignored", Tiers.Status.AVAILABLE, r.of(Policy.Tier.SHIZUKU, now));
    T.eq("not_running reads as unavailable", Tiers.Status.UNAVAILABLE, r.of(Policy.Tier.ROOT, now));
    r = from("{\"shizuku\":false,\"root\":true}", now);
    T.eq("boolean false is unavailable", Tiers.Status.UNAVAILABLE, r.of(Policy.Tier.SHIZUKU, now));
    T.eq("boolean true is available", Tiers.Status.AVAILABLE, r.of(Policy.Tier.ROOT, now));
    r = from("{\"shizuku\":{\"status\":\"none\"},\"root\":{\"available\":false,\"status\":\"available\"}}", now);
    T.eq("object status none is unavailable", Tiers.Status.UNAVAILABLE, r.of(Policy.Tier.SHIZUKU, now));
    T.eq("object available flag wins over status", Tiers.Status.UNAVAILABLE, r.of(Policy.Tier.ROOT, now));
    r = from("{\"shizuku\":42,\"root\":null}", now);
    T.eq("a number is unknown", Tiers.Status.UNKNOWN, r.of(Policy.Tier.SHIZUKU, now));
    T.eq("null is unknown", Tiers.Status.UNKNOWN, r.of(Policy.Tier.ROOT, now));
    r = from("{\"shizuku\":\"maybe\"}", now);
    T.eq("an unrecognised word is unknown", Tiers.Status.UNKNOWN, r.of(Policy.Tier.SHIZUKU, now));

    // replies that are not a usable answer keep the previous report
    T.check("null reply gives no report", Tiers.fromReply(null, now) == null);
    T.check("refused reply gives no report", Tiers.fromReply(DcaExecCodec.parse("{\"v\":1,\"ok\":false,\"error\":\"no\"}"), now) == null);
    T.check("garbage reply gives no report", Tiers.fromReply(DcaExecCodec.parse("not json"), now) == null);
    T.check("wrong version gives no report", Tiers.fromReply(DcaExecCodec.parse("{\"v\":9,\"ok\":true,\"tiers\":{}}"), now) == null);

    // the exact discover reply droidcommand-AI builds with tier reporting (ExecBroker.discover, droidcommand-AI PR #534):
    // capabilities as objects, the approval note, expires_max_ms, then tiers. Shizuku granted there, root never offered.
    String dca = "{\"v\":1,\"ok\":true,\"contract\":\"COMPANION_EXEC\","
        + "\"approval\":\"owner taps Allow in droidcommand-AI for every execute request; no standing grants\","
        + "\"expires_max_ms\":300000,\"capabilities\":["
        + "{\"id\":\"device.apps.list\",\"description\":\"List installed apps (names and package ids)\",\"risk\":\"READ_ONLY\",\"args\":[]},"
        + "{\"id\":\"browser.tab.list\",\"description\":\"List Victorious Browser tabs\",\"risk\":\"READ_ONLY\",\"args\":[\"limit\"]}],"
        + "\"tiers\":{\"shizuku\":\"available\",\"root\":\"unavailable\"}}";
    r = Tiers.fromReply(DcaExecCodec.parse(dca), now);
    T.check("droidcommand-AI reply gives a report", r != null);
    T.eq("droidcommand-AI reply: shizuku available", Tiers.Status.AVAILABLE, r.of(Policy.Tier.SHIZUKU, now));
    T.eq("droidcommand-AI reply: root unavailable", Tiers.Status.UNAVAILABLE, r.of(Policy.Tier.ROOT, now));
    T.check("droidcommand-AI reply: browser capability recorded", r.browserCapabilities.contains("browser.tab.list"));
    T.check("droidcommand-AI reply: non-browser capability not listed as browser", !r.browserCapabilities.contains("device.apps.list"));
    // the same build with tier reporting off (or a reading that failed) leaves the field out: both optional tiers unavailable
    r = Tiers.fromReply(DcaExecCodec.parse(dca.replace(",\"tiers\":{\"shizuku\":\"available\",\"root\":\"unavailable\"}", "")), now);
    T.eq("droidcommand-AI reply without tiers: shizuku unavailable", Tiers.Status.UNAVAILABLE, r.of(Policy.Tier.SHIZUKU, now));
    T.eq("droidcommand-AI reply without tiers: root unavailable", Tiers.Status.UNAVAILABLE, r.of(Policy.Tier.ROOT, now));

    // no tiers field: unavailable, stamped now
    r = from(null, now);
    T.eq("no field: shizuku unavailable", Tiers.Status.UNAVAILABLE, r.of(Policy.Tier.SHIZUKU, now));
    T.eq("no field: stamped with the check time", now, r.checkedAt);

    // staleness: an available claim expires, an unavailable one does not
    r = from("{\"shizuku\":\"available\",\"root\":\"unavailable\"}", now);
    T.eq("fresh at the limit", Tiers.Status.AVAILABLE, r.of(Policy.Tier.SHIZUKU, now + Tiers.FRESH_MS));
    T.eq("stale just past the limit", Tiers.Status.UNKNOWN, r.of(Policy.Tier.SHIZUKU, now + Tiers.FRESH_MS + 1));
    T.eq("unavailable stays unavailable when stale", Tiers.Status.UNAVAILABLE, r.of(Policy.Tier.ROOT, now + Tiers.FRESH_MS * 5));
    T.eq("non-root never goes stale", Tiers.Status.AVAILABLE, r.of(Policy.Tier.NON_ROOT, now + Tiers.FRESH_MS * 5));
    T.eq("clock set back more than a minute makes an available claim unknown", Tiers.Status.UNKNOWN, r.of(Policy.Tier.SHIZUKU, now - 61_000));
    T.eq("clock set back under a minute is tolerated", Tiers.Status.AVAILABLE, r.of(Policy.Tier.SHIZUKU, now - 59_000));

    // never asked: unavailable, never "available", whatever the time
    Tiers.Report none = Tiers.none();
    T.eq("none: checkedAt is 0", 0L, none.checkedAt);
    T.eq("none: shizuku unavailable at any time", Tiers.Status.UNAVAILABLE, none.of(Policy.Tier.SHIZUKU, Long.MAX_VALUE / 2));
    T.eq("none: root unavailable", Tiers.Status.UNAVAILABLE, none.of(Policy.Tier.ROOT, 0));

    // store/load round trip and corrupt storage
    Fakes.MemKV kv = new Fakes.MemKV();
    T.eq("empty store loads as none", 0L, Tiers.load(kv).checkedAt);
    Tiers.store(kv, from("{\"shizuku\":\"available\",\"root\":\"maybe\"}", now));
    Tiers.Report back = Tiers.load(kv);
    T.eq("round trip keeps shizuku", Tiers.Status.AVAILABLE, back.of(Policy.Tier.SHIZUKU, now));
    T.eq("round trip keeps unknown root", Tiers.Status.UNKNOWN, back.of(Policy.Tier.ROOT, now));
    T.eq("round trip keeps the time", now, back.checkedAt);
    kv.put(Tiers.KEY, "{not json");
    T.eq("corrupt JSON loads as none", Tiers.Status.UNAVAILABLE, Tiers.load(kv).of(Policy.Tier.SHIZUKU, now));
    kv.put(Tiers.KEY, new JSONObject().put("t", -5).put("shizuku", "HACKED").put("root", "AVAILABLE").toString());
    Tiers.Report odd = Tiers.load(kv);
    T.eq("unknown stored status name becomes unknown", Tiers.Status.UNKNOWN, odd.of(Policy.Tier.SHIZUKU, now));
    T.eq("negative stored time is clamped to 0", 0L, odd.checkedAt);
    T.eq("clamped time means never asked: stored available is honoured as stored", Tiers.Status.AVAILABLE, odd.of(Policy.Tier.ROOT, now));

    // the stored source note is bounded
    StringBuilder big = new StringBuilder();
    for (int i = 0; i < 500; i++) big.append('x');
    kv.put(Tiers.KEY, new JSONObject().put("t", now).put("shizuku", "AVAILABLE").put("root", "AVAILABLE").put("src", big.toString()).toString());
    Tiers.store(kv, Tiers.load(kv));
    T.check("stored source note is clipped to about 120", new JSONObject(kv.get(Tiers.KEY, "")).getString("src").length() <= 121);

    T.done();
  }
}
