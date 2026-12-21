package com.victorious.bots;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.*;
import org.json.JSONObject;

/**
 * Visible job routing and provider usage preview (roadmap "Planned: show job destination and usage", PR #139).
 *
 * <p>Two read-only views:
 * <ul>
 *   <li><b>Preview</b>, before a request starts: the selected destination (on this phone through DroidCommand,
 *       a named PC, or a named cloud provider), whether it is known paid cloud usage, the price basis, and the
 *       remaining daily cloud budget where one is set. A missing route, price or metering result reads
 *       <i>unknown</i>. Self-hosted is never shown as zero cost.
 *   <li><b>Receipt</b>, after a run: the actual destination recorded with the reply and the provider-reported
 *       tokens. Absent usage is <i>unknown</i>, never zero. Providers report no charges to this app, so the actual
 *       charge is always unknown; an owner-rate estimate is shown separately and labelled as an estimate.
 *       Local receipts (DroidCommand, PC) and cloud receipts are worded differently.
 * </ul>
 *
 * <p>Nothing here sends a request, opens a connection, changes a provider, starts or retries a job, or writes to
 * the database. It reads the same plan {@link Gateway#plan} resolves for the send confirmation, the usage ledger,
 * the daily cloud budget (#142) and saved reply metadata. Starting a job or request is kept separate from allowing
 * paid cloud use: {@link Preview#paidCloudUseAllowed} is true only for an unchanged, unblocked cloud route that the
 * owner confirmed for that one request. Routing, approvals, limits and the planned-versus-actual route guard (#140)
 * are not changed.
 */
public final class JobRoutePreview {
  public static final String UNKNOWN = "unknown";

  public enum Place { THIS_PHONE, NAMED_PC, NAMED_CLOUD, UNKNOWN }

  /** Where the next request of a bot would go, and what it may cost. */
  public static final class Preview {
    public Place place = Place.UNKNOWN;
    public String destination = UNKNOWN;
    public String model = UNKNOWN;
    public String source = "";
    public String paidCloud = UNKNOWN;
    public String price = UNKNOWN;
    public String budget = "";
    public String policy = "";
    /** True when policy refuses this route outright (not merely "confirm this one request"). */
    public boolean blocked;
    /** True when policy lets the owner confirm this one request (PC first policy). */
    public boolean needsOwnerConfirmation;
    /** True when the daily cloud budget refuses the next direct cloud request. */
    public boolean budgetBlocked;
    /** True when the route differs from the one shown in an earlier preview. */
    public boolean routeChanged;
    public String note = "";

    public List<String> lines() {
      List<String> out = new ArrayList<>();
      out.add("Destination: " + destination + (source.isEmpty() ? "" : " · " + source));
      out.add("Model: " + model);
      out.add("Paid cloud usage: " + paidCloud);
      out.add("Price: " + price);
      if (!budget.isEmpty()) out.add(budget);
      if (!policy.isEmpty()) out.add("Policy: " + policy);
      if (routeChanged) out.add("Route changed since it was shown: review it before sending. Nothing is sent to the changed route.");
      if (blocked) out.add("Blocked: " + note);
      else if (budgetBlocked) out.add("Blocked by the daily cloud budget: " + note);
      else if (needsOwnerConfirmation) out.add("Needs your confirmation for this one request: " + note);
      return out;
    }
  }

  /** What actually happened for one finished reply. */
  public static final class Receipt {
    public Place place = Place.UNKNOWN;
    public boolean local;
    public String kindLabel = UNKNOWN;
    public String destination = UNKNOWN;
    public String tokensIn = UNKNOWN, tokensOut = UNKNOWN;
    public String actualCharge = UNKNOWN;
    public String estimate = "";

    public List<String> lines() {
      List<String> out = new ArrayList<>();
      out.add((local ? "Local receipt" : place == Place.NAMED_CLOUD ? "Cloud receipt" : "Receipt") + " · " + kindLabel);
      out.add("Actual destination: " + destination);
      out.add("Provider-reported tokens in/out: " + tokensIn + "/" + tokensOut);
      out.add("Actual charge: " + actualCharge);
      if (!estimate.isEmpty()) out.add(estimate);
      return out;
    }
  }

  // ---------------------------------------------------------------- preview

  /**
   * Preview for the next chat request of {@code botId}. {@code profileOverride} is the chat's own provider pick
   * (0 = none). {@code shown} is a plan from an earlier preview, or null. Reads only.
   */
  public static Preview preview(Db db, Gateway gateway, KV kv, long botId, long profileOverride, Gateway.Plan shown) {
    Gateway.Plan plan = gateway.plan(botId, profileOverride, Policy.Purpose.CHAT, false, "");
    Preview p = new Preview();
    Profile prof = plan.profile;
    if (prof == null) {
      p.destination = UNKNOWN + " (no provider is configured)";
      p.paidCloud = UNKNOWN + " (no route)";
      p.price = UNKNOWN + " (no route)";
      p.blocked = true;
      p.note = "No provider profile is configured.";
    } else {
      fill(p, prof, plan.model);
      long pick = profileOverride;
      JSONObject bot = botId == 0 ? null : db.one("SELECT profile FROM bots WHERE id=?", botId);
      if (pick != 0) p.source = "chosen for this chat";
      else if (bot != null && bot.optLong("profile", 0) == prof.id) p.source = "inherited from this bot";
      else p.source = "inherited from the workspace default";
      p.policy = plan.mode.label;
      if (!plan.decision.allowed) {
        Gateway.Plan confirmed = gateway.plan(botId, profileOverride, Policy.Purpose.CHAT, true, "");
        if (confirmed.decision.allowed) {
          p.needsOwnerConfirmation = true;
        } else {
          p.blocked = true;
        }
        p.note = plan.decision.reason;
      }
      if (prof.kind == Policy.Kind.CLOUD && kv != null) {
        CloudBudget.Status b = CloudBudget.status(db, kv, System.currentTimeMillis());
        if (b.blocked()) {
          p.budgetBlocked = true;
          if (p.note.isEmpty() || !p.blocked) p.note = CloudBudget.blockedNotice(b);
        }
      }
    }
    p.budget = budgetLine(db, kv, prof);
    if (shown != null && !sameRoute(shown, plan)) p.routeChanged = true;
    return p;
  }

  /** Preview for a saved job record (PC runner, DroidCommand on this phone, or manual draft). Reads only. */
  public static Preview previewJob(Db db, Profiles profiles, Jobs.Job j) {
    Preview p = new Preview();
    if (j == null) {
      p.destination = UNKNOWN + " (this job no longer exists)";
      return p;
    }
    if (j.backend.equals("MANUAL")) {
      p.destination = "nowhere: manual draft (you do the work yourself)";
      p.model = "not applicable";
      p.paidCloud = "none: nothing is sent";
      p.price = "not applicable";
      p.budget = "Daily cloud budget: does not apply (nothing is sent).";
      return p;
    }
    Profile prof = j.profile == 0 ? null : profiles.get(j.profile);
    if (prof == null) {
      p.destination = UNKNOWN + " (the " + (j.backend.equals("PC") ? "PC" : "DroidCommand") + " profile for this job is gone)";
      p.paidCloud = UNKNOWN;
      p.price = UNKNOWN;
      p.blocked = true;
      p.note = "The profile this job was created for no longer exists.";
      p.budget = budgetLine(db, null, null);
      return p;
    }
    fill(p, prof, "");
    p.model = j.backend.equals("PC") ? UNKNOWN + " (PC job records store no model)" : "chosen by DroidCommand";
    p.source = "job backend: " + (j.backend.equals("PC") ? "PC runner" : "DroidCommand");
    p.budget = "Daily cloud budget: does not apply to " + (j.backend.equals("PC") ? "PC" : "DroidCommand") + " jobs.";
    return p;
  }

  private static void fill(Preview p, Profile prof, String model) {
    String name = clean(prof.name, 60);
    switch (prof.kind) {
      case DROIDCOMMAND:
        p.place = Place.THIS_PHONE;
        p.destination = "on this phone · DroidCommand “" + name + "” (it decides where text goes)";
        p.paidCloud = UNKNOWN + " (DroidCommand decides where text goes, and VictorBots cannot see its metering)";
        p.price = UNKNOWN + " (set by DroidCommand)";
        break;
      case PC:
        p.place = Place.NAMED_PC;
        p.destination = "named PC · “" + name + "” (" + host(prof) + ")";
        p.paidCloud = "no paid cloud provider on this route (your own PC hardware, which is not the same as zero cost)";
        p.price = priceLine(prof, false);
        break;
      case CLOUD:
      default:
        p.place = Place.NAMED_CLOUD;
        p.destination = "named cloud provider · “" + name + "” (" + host(prof) + ")";
        String billing = prof.caps.optString("billing", "metered");
        if (billing.equals("metered")) p.paidCloud = "known paid cloud: this provider may charge per token";
        else if (billing.equals("subscription")) p.paidCloud = "subscription: you pay a subscription, not per token (not zero cost)";
        else if (billing.equals("self_hosted")) p.paidCloud = "marked self-hosted: no per-token charge from a provider, but not zero cost (your own hardware)";
        else p.paidCloud = UNKNOWN + " (unrecognised billing setting)";
        p.price = priceLine(prof, true);
        break;
    }
    if (model != null && !model.isEmpty()) p.model = clean(model, 80);
    else if (p.place != Place.THIS_PHONE) p.model = UNKNOWN + " (no model set)";
    else p.model = "chosen by DroidCommand";
  }

  private static String priceLine(Profile prof, boolean cloud) {
    BigDecimal in = CloudBudget.price(prof.caps, "price_in_per_m"), out = CloudBudget.price(prof.caps, "price_out_per_m");
    if (in == null || out == null)
      return UNKNOWN + (cloud ? " (no per-1M-token prices entered on this profile)" : " (no rates entered; running your own hardware is not free)");
    return "your entered rates, " + CloudBudget.usd(in) + " per 1M input and " + CloudBudget.usd(out)
        + " per 1M output tokens (an estimate basis, not a charge)";
  }

  /** Remaining daily cloud budget, from the #142 budget. Missing limits read "not set". */
  static String budgetLine(Db db, KV kv, Profile prof) {
    if (prof != null && prof.kind != Policy.Kind.CLOUD)
      return "Daily cloud budget: does not apply to " + (prof.kind == Policy.Kind.PC ? "PC" : "DroidCommand") + " requests.";
    if (kv == null) return "Remaining daily cloud budget: " + UNKNOWN;
    CloudBudget.Status s = CloudBudget.status(db, kv, System.currentTimeMillis());
    if (!s.limits.any()) return "Remaining daily cloud budget: not set (no daily token or cost limit).";
    List<String> parts = new ArrayList<>();
    if (s.limits.tokens != null) {
      BigInteger rem = BigInteger.valueOf(s.limits.tokens).subtract(s.tokens).max(BigInteger.ZERO);
      parts.add(rem + " of " + s.limits.tokens + " tokens" + (s.tokensEstimated() ? " (partly estimated)" : ""));
    }
    if (s.limits.usd != null) {
      BigDecimal rem = s.limits.usd.subtract(s.cost).max(BigDecimal.ZERO);
      parts.add(CloudBudget.usd(rem) + " of " + CloudBudget.usd(s.limits.usd) + " estimated" + (s.costEstimated() ? " (partly estimated)" : ""));
    }
    StringBuilder b = new StringBuilder("Remaining daily cloud budget: ").append(String.join(" · ", parts));
    if (s.unknownRequests > 0) b.append(" · ").append(s.unknownRequests).append(s.unknownRequests == 1 ? " request" : " requests").append(" with unknown usage not counted, so less may remain");
    if (s.limits.usd != null && s.unpricedRequests > 0) b.append(" · ").append(s.unpricedRequests).append(" unpriced, so the cost remainder is uncertain");
    if (s.blocked()) b.append(" · limit reached");
    return b.toString();
  }

  static boolean sameRoute(Gateway.Plan a, Gateway.Plan b) {
    Profile x = a.profile, y = b.profile;
    if (x == null || y == null) return x == y;
    return x.id == y.id && x.kind == y.kind && x.base.equals(y.base) && x.pin.equals(y.pin)
        && x.toolsEnabled() == y.toolsEnabled()
        && Objects.equals(a.model, b.model) && a.mode == b.mode;
  }

  /**
   * True only when a paid cloud request may go out: the route is a cloud provider, it is not blocked by policy or
   * the daily budget, it has not changed since it was shown, and the owner confirmed paid cloud use for this one
   * request. Starting a job or request never sets that confirmation by itself.
   */
  public static boolean paidCloudUseAllowed(Preview p, boolean ownerConfirmedPaidCloud) {
    return p != null && p.place == Place.NAMED_CLOUD && !p.blocked && !p.budgetBlocked && !p.routeChanged && ownerConfirmedPaidCloud;
  }

  // ---------------------------------------------------------------- receipts

  /** Receipt for a finished reply, from the metadata saved with it. Reads only. */
  public static Receipt receiptForReply(Db db, JSONObject meta) {
    Receipt r = new Receipt();
    if (meta == null) meta = new JSONObject();
    Profile prof = null;
    Policy.Kind kind = null;
    if (meta.optInt("dca", 0) == 1) {
      kind = Policy.Kind.DROIDCOMMAND;
    } else {
      String stored = meta.optString("profile_kind", "");
      for (Policy.Kind k : Policy.Kind.values()) if (k.name().equals(stored)) kind = k;
      long pid = meta.optLong("profile_id", 0);
      if (pid != 0) {
        JSONObject row = db.one("SELECT * FROM profiles WHERE id=?", pid);
        if (row != null) prof = Profile.from(row);
      }
      if (kind == null && prof != null) kind = prof.kind;
    }
    String name = clean(meta.optString("profile", prof == null ? "" : prof.name), 60);
    if (kind == Policy.Kind.DROIDCOMMAND) {
      r.place = Place.THIS_PHONE;
      r.local = true;
      r.kindLabel = "on this phone, through DroidCommand";
      r.destination = "DroidCommand AI on this phone" + (meta.optString("dca_used").isEmpty() ? "" : " · model " + clean(meta.optString("dca_used"), 80))
          + " (DroidCommand decides where text goes)";
      r.tokensIn = r.tokensOut = UNKNOWN + " (DroidCommand reports no token counts)";
      r.actualCharge = UNKNOWN + " (DroidCommand reports no charges)";
      return r;
    }
    if (kind == Policy.Kind.PC || kind == Policy.Kind.CLOUD) {
      boolean pc = kind == Policy.Kind.PC;
      r.place = pc ? Place.NAMED_PC : Place.NAMED_CLOUD;
      r.local = pc;
      r.kindLabel = pc ? "your PC (local)" : "cloud provider";
      String host = prof == null || prof.base.isEmpty() ? "" : host(prof);
      r.destination = (pc ? "named PC · " : "named cloud provider · ") + (name.isEmpty() ? UNKNOWN : "“" + name + "”")
          + (host.isEmpty() ? (prof == null ? " (profile since removed; host unknown)" : "") : " (" + host + ")");
    } else {
      r.kindLabel = UNKNOWN;
      r.destination = UNKNOWN + " (this reply did not record where it ran)";
    }
    r.tokensIn = tokens(meta, "in_tokens");
    r.tokensOut = tokens(meta, "out_tokens");
    r.actualCharge = UNKNOWN + " (providers do not report charges to VictorBots)";
    if (prof != null && kind != null) {
      Long in = num(meta, "in_tokens"), out = num(meta, "out_tokens");
      r.estimate = "Estimate only, not a charge: " + UsageStats.costLabel(prof, in, out);
    }
    return r;
  }

  /** Receipt for a saved job. Jobs record no tokens or charges, so those are unknown. Reads only. */
  public static Receipt receiptForJob(Db db, Profiles profiles, Jobs.Job j) {
    Receipt r = new Receipt();
    r.actualCharge = UNKNOWN + " (jobs report no charges)";
    if (j == null) {
      r.destination = UNKNOWN;
      return r;
    }
    Profile prof = j.profile == 0 ? null : profiles.get(j.profile);
    if (j.backend.equals("PC")) {
      r.place = Place.NAMED_PC;
      r.local = true;
      r.kindLabel = "your PC runner (local)";
      r.destination = prof == null ? UNKNOWN + " (the PC profile for this job is gone)" : "named PC · “" + clean(prof.name, 60) + "” (" + host(prof) + ")";
    } else if (j.backend.equals("DCA")) {
      r.place = Place.THIS_PHONE;
      r.local = true;
      r.kindLabel = "on this phone, through DroidCommand";
      r.destination = "DroidCommand AI on this phone";
    } else {
      r.kindLabel = "manual draft";
      r.destination = "nowhere: manual draft";
    }
    r.tokensIn = r.tokensOut = UNKNOWN + " (jobs do not record token usage)";
    return r;
  }

  /** Latest finished reply metadata of a bot's direct chats, or null. Reads only. */
  public static JSONObject latestReplyMeta(Db db, long botId) {
    JSONObject row = db.one("SELECT m.meta FROM messages m JOIN chats c ON c.id=m.chat WHERE c.bot=? AND m.role='assistant'"
        + " AND m.status='done' ORDER BY m.id DESC LIMIT 1", botId);
    if (row == null) return null;
    try {
      return new JSONObject(row.optString("meta", "{}"));
    } catch (Exception e) {
      return new JSONObject();
    }
  }

  public static List<JSONObject> bots(Db db) {
    return db.rows("SELECT id,name FROM bots ORDER BY name COLLATE NOCASE,id");
  }

  // ---------------------------------------------------------------- helpers

  private static String tokens(JSONObject meta, String key) {
    Long n = num(meta, key);
    return n == null ? UNKNOWN : n.toString();
  }

  private static Long num(JSONObject meta, String key) {
    if (!meta.has(key) || meta.isNull(key)) return null;
    try {
      long n = Long.parseLong(meta.optString(key).trim());
      return n < 0 ? null : n;
    } catch (NumberFormatException e) {
      return null;
    }
  }

  private static String host(Profile p) {
    try {
      return p.base.isEmpty() ? UNKNOWN : Hosts.host(p.base);
    } catch (RuntimeException e) {
      return UNKNOWN;
    }
  }

  static String clean(String s, int max) {
    return SessionStatus.clean(s, max);
  }

  private JobRoutePreview() {}
}
