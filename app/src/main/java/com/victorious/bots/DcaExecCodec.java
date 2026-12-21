package com.victorious.bots;

import java.util.*;
import org.json.*;

/**
 * Pure encoding/decoding for droidcommand-AI's COMPANION_EXEC v1 (a separate contract from the
 * text-only COMPANION_ASSIST). VictorBots never decides an outcome: it only records the receipt
 * DroidCommand returns. The owner's Allow tap happens inside DroidCommand; nothing here approves.
 */
public final class DcaExecCodec {
  public static final String ACTION = "ai.droidcommand.action.COMPANION_EXEC";
  public static final int VERSION = 1;
  public static final long TTL_MS = 120_000;
  public static final int MAX_OUTPUT_CHARS = 20_000;

  public static String discover(String requestId) throws JSONException {
    return new JSONObject().put("v", VERSION).put("task", "discover").put("request_id", requestId).toString();
  }

  public static String receipt(String requestId) throws JSONException {
    return new JSONObject().put("v", VERSION).put("task", "receipt").put("request_id", requestId).toString();
  }

  public static String execute(String requestId, String capability, JSONObject args, long nowMs, String reason) throws JSONException {
    if (!requestId.matches("[A-Za-z0-9_-]{8,64}")) throw new IllegalArgumentException("Bad request id.");
    return new JSONObject().put("v", VERSION).put("task", "execute").put("request_id", requestId).put("capability", capability).put("args", args == null ? new JSONObject() : args).put("expires_at", nowMs + TTL_MS).put("reason", reason == null ? "" : reason.substring(0, Math.min(200, reason.length()))).toString();
  }

  /** Confirmation metadata returned by Victorious Browser on {@code outcome: "requires_confirm"}. */
  public static final class Confirm {
    public String confirmId = "", op = "", tabId = "", url = "", summary = "";
    public long expiresAtMs;

    public boolean isUsable() {
      return !confirmId.isEmpty();
    }

    public boolean isExpired(long nowMs) {
      return expiresAtMs > 0 && nowMs >= expiresAtMs;
    }

    public JSONObject toJson() throws JSONException {
      return new JSONObject()
          .put("confirmId", confirmId)
          .put("op", op)
          .put("tabId", tabId)
          .put("url", url)
          .put("summary", summary)
          .put("expiresAtMs", expiresAtMs);
    }

    public static Confirm fromJson(JSONObject o) {
      if (o == null) return null;
      String id = o.optString("confirmId", "").trim();
      if (id.isEmpty() || id.length() > 128) return null;
      Confirm c = new Confirm();
      c.confirmId = id;
      c.op = Redact.snippet(o.optString("op"), 80);
      c.tabId = Redact.snippet(o.optString("tabId"), 128);
      c.url = Redact.snippet(o.optString("url"), 500);
      c.summary = Redact.snippet(o.optString("summary"), 300);
      c.expiresAtMs = o.optLong("expiresAtMs", 0L);
      return c;
    }
  }

  public static final class Reply {
    public boolean ok, known;
    public String error = "", outcome = "", detail = "", output = "", requestId = "", capability = "";
    public boolean requiresConfirm;
    public Confirm confirm;
    /** True when the reply carries untrusted outside content (e.g. {@code browser.page.read}). */
    public boolean untrustedContent;
    public List<String> capabilities = new ArrayList<>();
    /** True only when the reply carried a {@code tiers} object. Values are available/unavailable/unknown. */
    public boolean hasTiers;
    public Map<String, String> tiers = new HashMap<>();
  }

  public static Reply parse(String raw) {
    Reply r = new Reply();
    if (raw == null || raw.length() > 600000) {
      r.error = "Missing or oversized DroidCommand reply.";
      return r;
    }
    try {
      JSONObject o = new JSONObject(raw);
      if (o.optInt("v", -1) != VERSION || !(o.opt("ok") instanceof Boolean)) {
        r.error = "Unsupported DroidCommand reply.";
        return r;
      }
      r.ok = o.getBoolean("ok");
      if (!r.ok) {
        r.error = Redact.snippet(o.optString("error", "DroidCommand refused the request."), 300);
        return r;
      }
      r.known = o.optBoolean("known", o.has("outcome"));
      r.outcome = o.optString("outcome", "").toLowerCase(Locale.ROOT);
      r.capability = o.optString("capability", "");
      r.detail = Redact.snippet(o.optString("detail"), 300);
      String rawOutput = o.optString("output");
      r.output = Redact.text(rawOutput);
      r.requestId = o.optString("request_id");
      r.requiresConfirm = o.optBoolean("requires_confirm", false) || "requires_confirm".equals(r.outcome);
      JSONObject c = o.optJSONObject("confirm");
      if (c == null && r.requiresConfirm && !rawOutput.isEmpty()) {
        try {
          c = new JSONObject(rawOutput).optJSONObject("result");
        } catch (JSONException ignored) {
        }
      }
      if (c != null) r.confirm = Confirm.fromJson(c);
      r.untrustedContent = BrowserExec.isUntrustedCapability(r.capability) || BrowserExec.isUntrustedOutput(rawOutput);
      JSONArray caps = o.optJSONArray("capabilities");
      if (caps != null) for (int i = 0; i < caps.length(); i++) r.capabilities.add(caps.getJSONObject(i).optString("id"));
      JSONObject t = o.optJSONObject("tiers");
      if (t != null) {
        r.hasTiers = true;
        for (String k : new String[] {"shizuku", "root"}) r.tiers.put(k, t.has(k) ? Tiers.normalise(t.opt(k)) : "unknown");
      }
    } catch (JSONException e) {
      r.ok = false;
      r.error = "DroidCommand sent a malformed reply.";
    }
    return r;
  }

  /**
   * Maps a DroidCommand receipt to a job state. Only "executed" becomes COMPLETED; "requires_confirm"
   * becomes AWAITING_APPROVAL (never auto-confirmed); every other outcome is terminal and honest.
   * Unknown strings leave the job unchanged (null).
   */
  public static Jobs.State stateFor(String outcome) {
    switch (outcome) {
      case "executed": return Jobs.State.COMPLETED;
      case "requires_confirm": return Jobs.State.AWAITING_APPROVAL;
      case "denied":
      case "expired": return Jobs.State.CANCELLED;
      case "failed":
      case "refused": return Jobs.State.FAILED;
      default: return null;
    }
  }

  /** Extracts stored {@link Confirm} metadata from {@code job.result}, or null when absent/invalid. */
  public static Confirm parseStoredConfirm(String resultJson) {
    if (resultJson == null || resultJson.isEmpty()) return null;
    try {
      JSONObject o = new JSONObject(resultJson);
      if (!o.optBoolean("requires_confirm", false)) return null;
      return Confirm.fromJson(o.optJSONObject("confirm"));
    } catch (JSONException e) {
      return null;
    }
  }

  /** Applies a receipt through the same backend-report path the PC runner uses. */
  public static boolean apply(Jobs jobs, long jobId, Reply r) {
    Jobs.State s = stateFor(r.outcome);
    if (!r.ok || !r.known || s == null) return false;
    Jobs.Job existing = jobs.get(jobId);
    Jobs.Remote remote = new Jobs.Remote();
    remote.id = r.requestId.isEmpty() ? "dca" : r.requestId;
    remote.state = s.name().toLowerCase(Locale.ROOT);
    remote.error = s == Jobs.State.COMPLETED ? "" : r.detail;
    boolean untrusted = r.untrustedContent
        || (existing != null && BrowserExec.isUntrustedCapability(existing.tool))
        || BrowserExec.isUntrustedOutput(r.output);
    if (s == Jobs.State.COMPLETED) {
      try {
        String clipped = r.output.length() > MAX_OUTPUT_CHARS ? r.output.substring(0, MAX_OUTPUT_CHARS) : r.output;
        JSONObject res = new JSONObject().put("output", clipped);
        if (untrusted) res.put("untrusted_content", true);
        remote.resultJson = res.toString();
      } catch (JSONException ignored) { }
    } else if (s == Jobs.State.AWAITING_APPROVAL) {
      if (remote.error.isEmpty()) remote.error = "Victorious Browser requires your approval before retrying.";
      try {
        JSONObject res = new JSONObject().put("requires_confirm", true);
        if (r.confirm != null && r.confirm.isUsable()) res.put("confirm", r.confirm.toJson());
        remote.resultJson = res.toString();
      } catch (JSONException ignored) { }
    }
    remote.finished = System.currentTimeMillis();
    boolean changed = jobs.applyRemote(jobId, remote);
    if (changed && s == Jobs.State.COMPLETED && untrusted && existing != null && existing.chat != 0)
      jobs.markChatOutside(existing.chat, OutsideContent.BROWSER);
    return changed;
  }

  private DcaExecCodec() {}
}
