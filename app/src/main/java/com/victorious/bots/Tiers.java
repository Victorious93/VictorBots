package com.victorious.bots;

import java.util.*;
import org.json.*;

/**
 * What DroidCommand says about the privileged tiers and Victorious Browser capabilities on this
 * phone. VictorBots only records what DroidCommand reports in its {@code discover} reply; it never
 * probes Shizuku or root itself. If the reply carries no tier information, Shizuku and root are
 * shown as "unavailable". A report never enables anything: {@link ActionGate} decides from owner
 * switches in {@link Policy}, and it sends only the named read-only diagnostics in
 * {@code ActionGate.SHIZUKU_READ_ONLY}.
 */
public final class Tiers {
  public enum Status {
    AVAILABLE("Available"),
    UNAVAILABLE("Unavailable"),
    UNKNOWN("Unknown");

    public final String label;

    Status(String l) {
      label = l;
    }
  }

  public static final String KEY = "tiers_report";
  /** A report older than this is shown as "unknown" until DroidCommand is asked again. */
  public static final long FRESH_MS = 24L * 60 * 60 * 1000;

  public static final class Report {
    public final Status shizuku, root;
    /** Known {@code browser.*} capabilities listed by DroidCommand in its last discover reply. */
    public final List<String> browserCapabilities;
    /** True when DroidCommand's last discover reply listed VictorLaunch Island app capabilities ({@link IslandExec}). */
    public final boolean islandListed;
    /** 0 when DroidCommand has never been asked. */
    public final long checkedAt;
    /** Short owner-facing note on where the status came from. */
    public final String source;

    Report(Status s, Status r, long t, String src) {
      this(s, r, Collections.emptyList(), t, src);
    }

    Report(Status s, Status r, List<String> browserCaps, long t, String src) {
      this(s, r, browserCaps, false, t, src);
    }

    Report(Status s, Status r, List<String> browserCaps, boolean island, long t, String src) {
      islandListed = island;
      shizuku = s;
      root = r;
      browserCapabilities = Collections.unmodifiableList(new ArrayList<>(browserCaps));
      checkedAt = t;
      source = src;
    }

    /** Status for a tier at a given time. Non-root is always available (it needs nothing). */
    public Status of(Policy.Tier t, long now) {
      if (t == Policy.Tier.NON_ROOT) return Status.AVAILABLE;
      Status s;
      if (t == Policy.Tier.BROWSER) s = browserCapabilities.isEmpty() ? Status.UNAVAILABLE : Status.AVAILABLE;
      else if (t == Policy.Tier.ISLAND) s = islandListed ? Status.AVAILABLE : Status.UNAVAILABLE;
      else s = t == Policy.Tier.SHIZUKU ? shizuku : root;
      if (checkedAt > 0 && (now - checkedAt > FRESH_MS || now < checkedAt - 60_000) && s != Status.UNAVAILABLE) return Status.UNKNOWN;
      return s;
    }
  }

  /** Nothing reported yet: optional tiers are unavailable and nothing has been sent. */
  public static Report none() {
    return new Report(Status.UNAVAILABLE, Status.UNAVAILABLE, Collections.emptyList(), 0, "DroidCommand has not been asked, so no tier is reported.");
  }

  /**
   * Builds a report from a parsed discover reply. Returns null when the reply is not a usable answer
   * (the previous report is then kept). No {@code tiers} field means "unavailable", not "unknown".
   * A discover reply never enables any owner switch in {@link Policy}.
   */
  public static Report fromReply(DcaExecCodec.Reply r, long now) {
    if (r == null || !r.ok) return null;
    List<String> browserCaps = new ArrayList<>();
    for (String cap : r.capabilities) if (BrowserExec.isKnown(cap) && !browserCaps.contains(cap)) browserCaps.add(cap);
    boolean island = false;
    for (String cap : r.capabilities) if (IslandExec.isKnown(cap)) island = true;
    if (!r.hasTiers) return new Report(Status.UNAVAILABLE, Status.UNAVAILABLE, browserCaps, island, now,
        browserCaps.isEmpty() ? "This DroidCommand does not report tiers yet." : "Reported " + browserCaps.size() + " Victorious Browser capabilities; no privileged tiers reported.");
    return new Report(status(r.tiers.get("shizuku")), status(r.tiers.get("root")), browserCaps, island, now, "Reported by DroidCommand.");
  }

  static Status status(String s) {
    if ("available".equals(s)) return Status.AVAILABLE;
    if ("unavailable".equals(s)) return Status.UNAVAILABLE;
    return Status.UNKNOWN;
  }

  /** Normalises one tier value from a reply: a string, a boolean, or an object with status/available. */
  static String normalise(Object v) {
    if (v instanceof Boolean) return ((Boolean) v) ? "available" : "unavailable";
    if (v instanceof JSONObject) {
      JSONObject o = (JSONObject) v;
      if (o.opt("available") instanceof Boolean) return normalise(o.opt("available"));
      return normalise(o.opt("status"));
    }
    if (v instanceof String) {
      String s = ((String) v).toLowerCase(Locale.ROOT).trim();
      if (s.equals("available") || s.equals("running") || s.equals("present")) return "available";
      if (s.equals("unavailable") || s.equals("absent") || s.equals("not_running") || s.equals("none")) return "unavailable";
    }
    return "unknown";
  }

  public static void store(KV kv, Report r) {
    try {
      JSONObject o = new JSONObject().put("t", r.checkedAt).put("shizuku", r.shizuku.name()).put("root", r.root.name()).put("src", Redact.snippet(r.source, 120));
      if (!r.browserCapabilities.isEmpty()) o.put("browser_caps", new JSONArray(r.browserCapabilities));
      if (r.islandListed) o.put("island", true);
      kv.put(KEY, o.toString());
    } catch (JSONException e) {
      // cannot happen for these value types
    }
  }

  public static Report load(KV kv) {
    String raw = kv.get(KEY, "");
    if (raw == null || raw.isEmpty()) return none();
    try {
      JSONObject o = new JSONObject(raw);
      List<String> browserCaps = new ArrayList<>();
      JSONArray bc = o.optJSONArray("browser_caps");
      if (bc != null)
        for (int i = 0; i < bc.length() && browserCaps.size() < 16; i++) {
          String cap = bc.optString(i);
          if (BrowserExec.isKnown(cap) && !browserCaps.contains(cap)) browserCaps.add(cap);
        }
      return new Report(parse(o.optString("shizuku")), parse(o.optString("root")), browserCaps, o.optBoolean("island", false), Math.max(0, o.optLong("t")), o.optString("src", ""));
    } catch (JSONException e) {
      return none();
    }
  }

  private static Status parse(String s) {
    try {
      return Status.valueOf(s);
    } catch (IllegalArgumentException e) {
      return Status.UNKNOWN;
    }
  }

  private Tiers() {}
}
