package com.victorious.bots;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.util.*;
import org.json.JSONObject;

/**
 * Optional daily budget for direct cloud requests, built on the usage ledger that More → Usage & requests
 * already reads (#112). Nothing is limited until the owner sets a daily token limit, a daily USD cost limit,
 * or both. The day is the same UTC day #112 uses. DroidCommand and PC routes are never counted or blocked.
 *
 * <p>Tokens come from the provider's reported {@code usage} when both counts are present; otherwise from an
 * estimate stored when the request was made (prompt characters and images, plus the reply text), and such
 * totals are labelled as partly estimated. A successful request with neither reported nor estimated counts
 * is listed as unknown and not counted. Cost uses the per-million-token prices the owner entered on each
 * cloud profile; requests to a profile without prices are listed as unpriced.
 *
 * <p>The idea of checking a daily token/cost budget before each turn is inspired by
 * cosmicstack-labs/mercury-agent (MIT). No code was copied.
 */
public final class CloudBudget {
  public static final String KEY_TOKENS = "cloud_budget_daily_tokens";
  public static final String KEY_COST = "cloud_budget_daily_usd";
  public static final long MAX_TOKENS = 1_000_000_000_000L;
  public static final BigDecimal MAX_USD = new BigDecimal("1000000");
  /** Warn when today's usage reaches this share of a limit. */
  public static final int WARN_PERCENT = 80;
  static final long DAY_MS = 86_400_000L;

  /** Owner limits. Null means that limit is off. */
  public static final class Limits {
    public Long tokens;
    public BigDecimal usd;

    public boolean any() {
      return tokens != null || usd != null;
    }
  }

  public enum Level { OFF, OK, WARN, BLOCKED }

  /** Today's direct cloud totals and the verdict for the next turn. */
  public static final class Status {
    public Limits limits = new Limits();
    public long dayStart;
    public BigInteger tokens = BigInteger.ZERO;
    public long reportedRequests, estimatedRequests, unknownRequests;
    public BigDecimal cost = BigDecimal.ZERO;
    public long pricedRequests, estimatedCostRequests, unpricedRequests;
    public Level tokenLevel = Level.OFF, costLevel = Level.OFF;

    public boolean tokensEstimated() {
      return estimatedRequests > 0;
    }

    public boolean costEstimated() {
      return estimatedCostRequests > 0;
    }

    public Level level() {
      if (tokenLevel == Level.BLOCKED || costLevel == Level.BLOCKED) return Level.BLOCKED;
      if (tokenLevel == Level.WARN || costLevel == Level.WARN) return Level.WARN;
      if (!limits.any()) return Level.OFF;
      return Level.OK;
    }

    public boolean blocked() {
      return level() == Level.BLOCKED;
    }
  }

  // ---------------------------------------------------------------- settings

  /** Blank means off. Otherwise a whole number from 1 to {@link #MAX_TOKENS}. */
  public static Long parseTokenLimit(String raw) {
    String s = raw == null ? "" : raw.trim().replace(",", "").replace("_", "");
    if (s.isEmpty()) return null;
    if (!s.matches("[0-9]{1,19}")) throw new IllegalArgumentException("The daily token limit must be a whole number, or blank for no limit.");
    long v;
    try {
      v = Long.parseLong(s);
    } catch (NumberFormatException e) {
      throw new IllegalArgumentException("The daily token limit is too large.");
    }
    if (v < 1 || v > MAX_TOKENS) throw new IllegalArgumentException("The daily token limit must be between 1 and 1,000,000,000,000, or blank for no limit.");
    return v;
  }

  /** Blank means off. Otherwise a USD amount above 0 up to 1,000,000, with at most 6 decimals. */
  public static BigDecimal parseCostLimit(String raw) {
    String s = raw == null ? "" : raw.trim().replace("$", "").replace(",", "");
    if (s.isEmpty()) return null;
    if (!s.matches("[0-9]{1,7}(\\.[0-9]{1,6})?|\\.[0-9]{1,6}"))
      throw new IllegalArgumentException("The daily cost limit must be a USD amount such as 2 or 0.50, or blank for no limit.");
    BigDecimal v = new BigDecimal(s);
    if (v.signum() <= 0 || v.compareTo(MAX_USD) > 0)
      throw new IllegalArgumentException("The daily cost limit must be more than $0 and at most $1,000,000, or blank for no limit.");
    return v.stripTrailingZeros();
  }

  /** Validates both fields first, then saves; blank clears a limit. Nothing is saved if either is invalid. */
  public static void save(KV kv, String tokenText, String costText) {
    Long t = parseTokenLimit(tokenText);
    BigDecimal c = parseCostLimit(costText);
    kv.put(KEY_TOKENS, t == null ? "" : t.toString());
    kv.put(KEY_COST, c == null ? "" : c.toPlainString());
  }

  /** Stored limits. A stored value that no longer parses is treated as off rather than crashing. */
  public static Limits load(KV kv) {
    Limits l = new Limits();
    if (kv == null) return l;
    try { l.tokens = parseTokenLimit(kv.get(KEY_TOKENS, "")); } catch (IllegalArgumentException ignored) { }
    try { l.usd = parseCostLimit(kv.get(KEY_COST, "")); } catch (IllegalArgumentException ignored) { }
    return l;
  }

  public static String tokenField(KV kv) {
    Long t = load(kv).tokens;
    return t == null ? "" : t.toString();
  }

  public static String costField(KV kv) {
    BigDecimal c = load(kv).usd;
    return c == null ? "" : c.toPlainString();
  }

  /** Per-million-token price from a profile's caps, or null when missing, negative or not a number. */
  public static BigDecimal price(JSONObject caps, String key) {
    if (caps == null || !caps.has(key)) return null;
    try {
      BigDecimal v = new BigDecimal(caps.optString(key).trim());
      return v.signum() < 0 ? null : v;
    } catch (NumberFormatException e) {
      return null;
    }
  }

  // ---------------------------------------------------------------- day

  /** Start of the UTC day containing {@code now}: the same day boundary as the #112 daily readout. */
  public static long utcDayStart(long now) {
    return now - Math.floorMod(now, DAY_MS);
  }

  // ---------------------------------------------------------------- estimates

  /** Estimated prompt tokens: text by the profile's chars-per-token, plus the app's per-image estimate. */
  public static long estimateInput(Profile p, List<Rules.Turn> turns) {
    double cpt = p == null ? 3.0 : p.charsPerToken();
    long n = 0;
    if (turns != null)
      for (Rules.Turn t : turns) {
        n += Rules.tokens(t.content, cpt);
        if (t.toolCalls != null) n += Rules.tokens(t.toolCalls, cpt);
        n += (long) t.images.size() * Rules.IMAGE_TOKENS;
      }
    return n;
  }

  public static long estimateOutput(Profile p, String reply) {
    return Rules.tokens(reply, p == null ? 3.0 : p.charsPerToken());
  }

  // ---------------------------------------------------------------- totals

  public static Status status(Db db, KV kv, long now) {
    Status s = new Status();
    s.limits = load(kv);
    s.dayStart = utcDayStart(now);
    Map<Long, Profile> profiles = new HashMap<>();
    for (JSONObject r : db.rows("SELECT * FROM profiles")) {
      Profile p = Profile.from(r);
      profiles.put(p.id, p);
    }
    for (JSONObject row : db.rows(
        "SELECT profile,in_tokens,out_tokens,est_in,est_out FROM usage"
            + " WHERE ts>=? AND ts<=? AND kind='CLOUD' AND ok=1",
        s.dayStart, now)) {
      Long in = nonnegative(row, "in_tokens"), out = nonnegative(row, "out_tokens");
      boolean estimated = false;
      if (in == null || out == null) {
        Long ei = nonnegative(row, "est_in"), eo = nonnegative(row, "est_out");
        if (in == null) in = ei;
        if (out == null) out = eo;
        estimated = true;
      }
      if (in == null || out == null) {
        s.unknownRequests++;
        continue;
      }
      s.tokens = s.tokens.add(BigInteger.valueOf(in)).add(BigInteger.valueOf(out));
      if (estimated) s.estimatedRequests++; else s.reportedRequests++;
      Profile p = row.has("profile") ? profiles.get(row.optLong("profile")) : null;
      BigDecimal pin = p == null ? null : price(p.caps, "price_in_per_m");
      BigDecimal pout = p == null ? null : price(p.caps, "price_out_per_m");
      if (pin == null || pout == null) {
        s.unpricedRequests++;
        continue;
      }
      BigDecimal c = pin.multiply(BigDecimal.valueOf(in)).add(pout.multiply(BigDecimal.valueOf(out)))
          .divide(BigDecimal.valueOf(1_000_000L), 12, RoundingMode.HALF_UP);
      s.cost = s.cost.add(c);
      s.pricedRequests++;
      if (estimated) s.estimatedCostRequests++;
    }
    s.tokenLevel = level(s.limits.tokens == null ? null : new BigDecimal(s.tokens), s.limits.tokens == null ? null : BigDecimal.valueOf(s.limits.tokens));
    s.costLevel = level(s.limits.usd == null ? null : s.cost, s.limits.usd);
    return s;
  }

  /** OFF when no limit; BLOCKED at or above 100%; WARN from 80%; otherwise OK. Exact decimal comparison. */
  public static Level level(BigDecimal used, BigDecimal limit) {
    if (limit == null) return Level.OFF;
    if (used == null) used = BigDecimal.ZERO;
    if (used.compareTo(limit) >= 0) return Level.BLOCKED;
    if (used.multiply(BigDecimal.valueOf(100)).compareTo(limit.multiply(BigDecimal.valueOf(WARN_PERCENT))) >= 0) return Level.WARN;
    return Level.OK;
  }

  private static Long nonnegative(JSONObject row, String key) {
    if (!row.has(key)) return null;
    try {
      long n = Long.parseLong(row.optString(key));
      return n < 0 ? null : n;
    } catch (NumberFormatException e) {
      return null;
    }
  }

  // ---------------------------------------------------------------- wording

  public static String usd(BigDecimal v) {
    if (v == null) return "$0";
    BigDecimal r = v.setScale(v.abs().compareTo(new BigDecimal("0.01")) < 0 && v.signum() != 0 ? 6 : 4, RoundingMode.HALF_UP).stripTrailingZeros();
    if (r.scale() < 2) r = r.setScale(2);
    return "$" + r.toPlainString();
  }

  private static String pct(BigDecimal used, BigDecimal limit) {
    if (limit == null || limit.signum() == 0) return "";
    return used.multiply(BigDecimal.valueOf(100)).divide(limit, 0, RoundingMode.DOWN).toPlainString() + "%";
  }

  static final String WHERE = "More → Usage & requests → Daily cloud budget";

  /** Lines for the Usage & requests card. */
  public static List<String> summary(Status s) {
    List<String> out = new ArrayList<>();
    if (s.limits.tokens == null) out.add("Daily token limit: off");
    else out.add("Tokens today: " + s.tokens + (s.tokensEstimated() ? " (partly estimated)" : "") + " of " + s.limits.tokens
        + " · " + pct(new BigDecimal(s.tokens), BigDecimal.valueOf(s.limits.tokens)) + label(s.tokenLevel));
    if (s.limits.usd == null) out.add("Daily cost limit: off");
    else out.add("Estimated cost today: " + usd(s.cost) + (s.costEstimated() ? " (partly estimated)" : "") + " of " + usd(s.limits.usd)
        + " · " + pct(s.cost, s.limits.usd) + label(s.costLevel));
    if (s.limits.usd != null && s.limits.tokens == null)
      out.add("Tokens today: " + s.tokens + (s.tokensEstimated() ? " (partly estimated)" : ""));
    StringBuilder basis = new StringBuilder();
    basis.append(s.reportedRequests).append(s.reportedRequests == 1 ? " request" : " requests").append(" with provider-reported usage");
    if (s.estimatedRequests > 0) basis.append(", ").append(s.estimatedRequests).append(" estimated because the provider did not report usage");
    if (s.unknownRequests > 0) basis.append(", ").append(s.unknownRequests).append(" with unknown usage (not counted)");
    if (s.limits.usd != null && s.unpricedRequests > 0) basis.append(", ").append(s.unpricedRequests).append(" to profiles without prices (not counted in cost)");
    basis.append(".");
    out.add(basis.toString());
    return out;
  }

  private static String label(Level l) {
    return l == Level.BLOCKED ? " · limit reached" : l == Level.WARN ? " · 80% reached" : "";
  }

  /** Warning shown before a cloud turn when 80% of a limit is reached (but not yet 100%). Empty otherwise. */
  public static String warning(Status s) {
    if (s.level() != Level.WARN) return "";
    StringBuilder b = new StringBuilder("Daily cloud budget warning: ");
    List<String> parts = new ArrayList<>();
    if (s.tokenLevel == Level.WARN) parts.add(s.tokens + (s.tokensEstimated() ? " (partly estimated)" : "") + " of " + s.limits.tokens + " tokens used today");
    if (s.costLevel == Level.WARN) parts.add(usd(s.cost) + (s.costEstimated() ? " (partly estimated)" : "") + " of " + usd(s.limits.usd) + " used today");
    b.append(String.join("; ", parts)).append(". Cloud requests stop when a limit is reached. Change limits in ").append(WHERE).append(".");
    return b.toString();
  }

  /** Notice when a cloud turn is blocked because a limit is reached. */
  public static String blockedNotice(Status s) {
    StringBuilder b = new StringBuilder("Daily cloud budget reached, so this cloud request was not sent. ");
    List<String> parts = new ArrayList<>();
    if (s.tokenLevel == Level.BLOCKED) parts.add(s.tokens + (s.tokensEstimated() ? " (partly estimated)" : "") + " of " + s.limits.tokens + " tokens used today");
    if (s.costLevel == Level.BLOCKED) parts.add(usd(s.cost) + (s.costEstimated() ? " (partly estimated)" : "") + " of " + usd(s.limits.usd) + " used today");
    b.append(String.join("; ", parts)).append(". To continue, raise or clear the limit in ").append(WHERE)
        .append(", or use a DroidCommand or PC bot. The budget resets at 00:00 UTC.");
    return b.toString();
  }

  private CloudBudget() {}
}
