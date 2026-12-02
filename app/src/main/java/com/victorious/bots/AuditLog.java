package com.victorious.bots;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import org.json.*;

/**
 * Local, bounded, redacted record of every {@link ActionGate} decision. It stores the capability id,
 * a short hash of the arguments (never the arguments), the tier, the decision and the outcome. It lives
 * in the settings store (no table, no schema change), is capped by entry count and bytes, and is not part
 * of backups. A receipt other than "executed" is never a success.
 */
public final class AuditLog {
  public static final String KEY = "action_audit";
  public static final int MAX_ENTRIES = 200;
  public static final int MAX_BYTES = 64 * 1024;

  /** What the gate (or a receipt) decided. */
  public static final String SENT = "sent", REFUSED = "refused", UNAVAILABLE = "unavailable", SEND_FAILED = "send_failed", RECEIPT = "receipt", DISCOVER = "discover";
  private static final Set<String> DECISIONS = new HashSet<>(Arrays.asList(SENT, REFUSED, UNAVAILABLE, SEND_FAILED, RECEIPT, DISCOVER));
  /** Receipt outcomes DroidCommand can report; anything else is recorded as "unknown". */
  private static final Set<String> OUTCOMES = new HashSet<>(Arrays.asList("executed", "denied", "expired", "failed", "refused", "unknown", "no receipt"));

  public static final class Entry {
    public long time;
    public String capability = "", argsHash = "", tier = "unknown", decision = "", outcome = "", note = "";

    /** True only for a receipt DroidCommand reported as executed. Nothing else is ever a success. */
    public boolean isSuccess() {
      return RECEIPT.equals(decision) && "executed".equals(outcome);
    }

    public String label() {
      if (isSuccess()) return "Executed (DroidCommand receipt)";
      switch (decision) {
        case SENT: return "Sent to DroidCommand · not executed yet";
        case REFUSED: return "Refused here · nothing sent";
        case UNAVAILABLE: return "Unavailable · nothing sent";
        case SEND_FAILED: return "Could not be sent · nothing ran";
        case DISCOVER: return "Asked DroidCommand what it reports";
        default: return "Receipt: " + outcome + " · not a success";
      }
    }
  }

  private static final Object LOCK = new Object();
  private final KV kv;
  private final java.util.function.LongSupplier clock;

  public AuditLog(KV kv, java.util.function.LongSupplier clock) {
    this.kv = kv;
    this.clock = clock;
  }

  /** Adds one entry (sanitised) and trims the log to its bounds. */
  public void add(String capability, String argsHash, String tier, String decision, String outcome, String note) {
    Entry e = new Entry();
    e.time = clock.getAsLong();
    e.capability = cap(capability);
    e.argsHash = argsHash != null && argsHash.matches("[0-9a-f]{1,16}") ? argsHash : "";
    e.tier = Policy.Tier.parse(tier) != null ? tier : "unknown";
    e.decision = DECISIONS.contains(decision) ? decision : REFUSED;
    String o = outcome == null ? "" : outcome.toLowerCase(Locale.ROOT).trim();
    e.outcome = RECEIPT.equals(e.decision) ? (OUTCOMES.contains(o) ? o : "unknown") : Redact.snippet(outcome, 60);
    e.note = Redact.snippet(note, 120);
    synchronized (LOCK) {
      List<Entry> all = readAll();
      all.add(e);
      while (all.size() > MAX_ENTRIES) all.remove(0);
      String json = write(all);
      while (json.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES && all.size() > 1) {
        all.remove(0);
        json = write(all);
      }
      kv.put(KEY, json);
    }
  }

  /** Newest first. */
  public List<Entry> list() {
    synchronized (LOCK) {
      List<Entry> all = readAll();
      Collections.reverse(all);
      return all;
    }
  }

  static String cap(String s) {
    if (s == null) return "";
    String r = Redact.snippet(s, 60);
    return r.matches("[A-Za-z0-9_.-]{1,60}") ? r : "[unrecognised]";
  }

  /** First 16 hex chars of SHA-256 over a canonical (sorted-key) form of the args. The args are never stored. */
  public static String argsHash(JSONObject args) {
    try {
      byte[] d = MessageDigest.getInstance("SHA-256").digest(canonical(args == null ? new JSONObject() : args).getBytes(StandardCharsets.UTF_8));
      StringBuilder sb = new StringBuilder();
      for (int i = 0; i < 8; i++) sb.append(String.format("%02x", d[i] & 0xff));
      return sb.toString();
    } catch (java.security.NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }

  static String canonical(Object v) {
    if (v instanceof JSONObject) {
      JSONObject o = (JSONObject) v;
      List<String> keys = new ArrayList<>();
      for (Iterator<String> it = o.keys(); it.hasNext(); ) keys.add(it.next());
      Collections.sort(keys);
      StringBuilder sb = new StringBuilder("{");
      for (String k : keys) sb.append(JSONObject.quote(k)).append(':').append(canonical(o.opt(k))).append(',');
      return sb.append('}').toString();
    }
    if (v instanceof JSONArray) {
      JSONArray a = (JSONArray) v;
      StringBuilder sb = new StringBuilder("[");
      for (int i = 0; i < a.length(); i++) sb.append(canonical(a.opt(i))).append(',');
      return sb.append(']').toString();
    }
    return v == null || v == JSONObject.NULL ? "null" : v instanceof String ? JSONObject.quote((String) v) : String.valueOf(v);
  }

  private List<Entry> readAll() {
    List<Entry> out = new ArrayList<>();
    String raw = kv.get(KEY, "");
    if (raw == null || raw.isEmpty()) return out;
    try {
      JSONArray a = new JSONArray(raw);
      for (int i = Math.max(0, a.length() - MAX_ENTRIES); i < a.length(); i++) {
        JSONObject o = a.getJSONObject(i);
        Entry e = new Entry();
        e.time = o.optLong("t");
        e.capability = cap(o.optString("c"));
        e.argsHash = o.optString("h").matches("[0-9a-f]{0,16}") ? o.optString("h") : "";
        e.tier = Policy.Tier.parse(o.optString("tier")) != null ? o.optString("tier") : "unknown";
        e.decision = DECISIONS.contains(o.optString("d")) ? o.optString("d") : REFUSED;
        e.outcome = Redact.snippet(o.optString("o"), 60);
        e.note = Redact.snippet(o.optString("n"), 120);
        out.add(e);
      }
    } catch (JSONException e) {
      // A damaged log is dropped rather than shown half-trusted.
      out.clear();
    }
    return out;
  }

  private static String write(List<Entry> all) {
    JSONArray a = new JSONArray();
    try {
      for (Entry e : all) a.put(new JSONObject().put("t", e.time).put("c", e.capability).put("h", e.argsHash).put("tier", e.tier).put("d", e.decision).put("o", e.outcome).put("n", e.note));
    } catch (JSONException x) {
      throw new IllegalStateException(x);
    }
    return a.toString();
  }
}
