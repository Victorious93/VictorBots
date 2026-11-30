package com.victorious.bots;

import java.util.*;
import org.json.*;

/**
 * Victorious Framework: client side of droidcommand-AI's COMPANION_COMMS v1 (docs/COMPANION_COMMS.md in that repo).
 * Pure encoding/decoding. VictorBots never decides an outcome: it records what droidcommand-AI reports, and only
 * {@code completed} becomes COMPLETED. {@code unknown} (the gateway could not tell) becomes "outcome unknown" and is
 * never resent. Approvals happen in droidcommand-AI; nothing here approves.
 */
public final class CommsCodec {
  public static final String ACTION = "ai.droidcommand.action.COMPANION_COMMS";
  public static final int MIN_VERSION = 1, MAX_VERSION = 1;
  public static final long TTL_MS = 120_000;

  public static String discover(String requestId) throws JSONException {
    checkId(requestId);
    return new JSONObject().put("v", MAX_VERSION).put("min_v", MIN_VERSION).put("task", "discover").put("request_id", requestId).toString();
  }

  public static String receipt(String requestId) throws JSONException {
    checkId(requestId);
    return new JSONObject().put("v", MAX_VERSION).put("task", "receipt").put("request_id", requestId).toString();
  }

  /**
   * @param nonce 32 lowercase hex characters, fresh for EVERY send (including re-sends of the same request id)
   * @param mode  what the bot is configured for ("approval", "auto"...). Only a claim: droidcommand-AI honours "auto"
   *              solely when the owner granted auto-reply for this bot, and VictorSMS re-checks it independently.
   */
  public static String call(String requestId, String nonce, long nowMs, String capability, Map<String, String> args, String botId, String mode, String reason) throws JSONException {
    checkId(requestId);
    if (nonce == null || !nonce.matches("[0-9a-f]{32}")) throw new IllegalArgumentException("Bad nonce.");
    if (capability == null || !capability.startsWith("communications.")) throw new IllegalArgumentException("Not a communications capability.");
    JSONObject a = new JSONObject();
    if (args != null)
      for (Map.Entry<String, String> e : args.entrySet()) {
        if (e.getKey() == null || e.getKey().isEmpty()) throw new IllegalArgumentException("An argument has no name.");
        // JSONObject.put(name, null) silently removes the name; refuse instead of sending something other than asked.
        if (e.getValue() == null) throw new IllegalArgumentException("Argument '" + e.getKey() + "' has no value.");
        a.put(e.getKey(), e.getValue());
      }
    JSONObject o = new JSONObject().put("v", MAX_VERSION).put("min_v", MIN_VERSION).put("task", "call").put("request_id", requestId).put("nonce", nonce)
        .put("ts", nowMs).put("expires_at", nowMs + TTL_MS).put("capability", capability).put("args", a)
        .put("reason", clip(reason, 200));
    if (botId != null || mode != null) {
      JSONObject actor = new JSONObject();
      if (botId != null) actor.put("bot_id", botId);
      if (mode != null) actor.put("mode", mode);
      o.put("actor", actor);
    }
    return o.toString();
  }

  /** At most [max] UTF-16 units, never ending in half of a surrogate pair. */
  public static String clip(String s, int max) {
    if (s == null) return "";
    if (s.length() <= max) return s;
    int end = max;
    if (end > 0 && Character.isHighSurrogate(s.charAt(end - 1))) end--;
    return s.substring(0, end);
  }

  /** A string field, or "" when it is absent, JSON null or not a string (org.json would turn null into "null"). */
  static String str(JSONObject o, String key) {
    Object v = o.opt(key);
    if (v == null || v == JSONObject.NULL) return "";
    return v instanceof String ? (String) v : String.valueOf(v);
  }

  private static void checkId(String id) {
    if (id == null || !id.matches("[A-Za-z0-9_-]{8,64}")) throw new IllegalArgumentException("Bad request id.");
  }

  public static final class Reply {
    public boolean parsed, ok;
    public String state = "", code = "", detail = "", requestId = "", approvalId = "", jobId = "", resultJson = "{}";
    public int minVersion = -1, maxVersion = -1;
    /**
     * Empty for a reply droidcommand-AI produced. {@code not_sent} or {@code no_reply} for an outcome this app decided
     * itself because there was no reply: {@code not_sent} means nothing left this app; {@code no_reply} means the request
     * was handed over and nothing came back, so it may have run.
     */
    public String transport = "";
    /** capability id to "available" or the reason it is unavailable. */
    public Map<String, String> capabilities = new LinkedHashMap<>();

    public boolean incompatible() {
      return "incompatible_version".equals(code);
    }

    /** True only when discovery said this capability can run right now. */
    public boolean supports(String capability) {
      return "available".equals(capabilities.get(capability));
    }
  }

  public static Reply parse(String raw) {
    Reply r = new Reply();
    if (raw == null || raw.length() > 700_000) return r;
    try {
      JSONObject o = new JSONObject(raw);
      Object vRaw = o.opt("v");
      if (!(vRaw instanceof Number) || !(o.opt("ok") instanceof Boolean)) return r;
      int ver = ((Number) vRaw).intValue();
      if (ver < 1) return r;
      r.parsed = true;
      JSONObject v = o.optJSONObject("versions");
      if (v != null) { r.minVersion = v.optInt("min", -1); r.maxVersion = v.optInt("max", -1); }
      r.requestId = str(o, "request_id");
      if (ver < MIN_VERSION || ver > MAX_VERSION) {
        // A reply in a version this app does not speak is never read as if it were v1: it is a version mismatch.
        r.ok = false;
        r.state = "error";
        r.code = "incompatible_version";
        if (r.minVersion < 0) r.minVersion = ver;
        if (r.maxVersion < 0) r.maxVersion = ver;
        return r;
      }
      r.ok = o.getBoolean("ok");
      r.state = str(o, "state").toLowerCase(Locale.ROOT);
      r.code = str(o, "code");
      r.detail = Redact.snippet(str(o, "detail"), 300);
      r.approvalId = str(o, "approval_id");
      r.jobId = str(o, "job_id");
      JSONObject res = o.optJSONObject("result");
      if (res != null) r.resultJson = Redact.text(res.toString());
      JSONArray caps = o.optJSONArray("capabilities");
      for (int i = 0; caps != null && i < caps.length(); i++) {
        JSONObject c = caps.optJSONObject(i);
        if (c == null) continue; // one malformed entry does not discard the rest of the answer
        String id = str(c, "id");
        if (id.isEmpty()) continue;
        String reason = str(c, "reason");
        r.capabilities.put(id, "available".equals(str(c, "status")) ? "available" : reason.isEmpty() ? "unavailable" : reason);
      }
    } catch (JSONException e) {
      r.parsed = false;
    }
    return r;
  }

  /** Nothing left this app: the pinned certificate did not match, droidcommand-AI is absent, or the connection was refused. */
  public static Reply notSent(String detail) {
    Reply r = new Reply();
    r.transport = "not_sent";
    r.state = "failed";
    r.code = "not_sent";
    r.detail = Redact.snippet(detail == null ? "" : detail, 300);
    return r;
  }

  /** Handed over, nothing came back: it may or may not have run. Never to be resent automatically. */
  public static Reply noReply(String detail) {
    Reply r = new Reply();
    r.transport = "no_reply";
    r.state = "unknown";
    r.code = "outcome_unknown";
    r.detail = Redact.snippet(detail == null ? "" : detail, 300);
    return r;
  }

  /** The job state a reply justifies, or null if it justifies none. Anything not listed here changes nothing. */
  public static Jobs.State stateFor(Reply r) {
    if ("no_reply".equals(r.transport)) return Jobs.State.UNKNOWN;
    if ("not_sent".equals(r.transport)) return Jobs.State.DRAFT;
    if (!r.parsed) return null;
    switch (r.state) {
      case "completed": return r.ok ? Jobs.State.COMPLETED : null; // a contradictory reply is never a completion
      case "running": return r.ok ? Jobs.State.RUNNING : null;
      case "pending_approval": return r.ok ? Jobs.State.AWAITING_APPROVAL : null;
      case "failed":
      case "refused": return Jobs.State.FAILED;
      case "unknown": return Jobs.State.UNKNOWN;
      default: return null;
    }
  }

  /** Applies a reply through the same backend-report path as every other backend. Returns whether anything changed. */
  public static boolean apply(Jobs jobs, long jobId, String expectedRequestId, Reply r) {
    // A reply droidcommand-AI produced must name this job's request; outcomes this app decided itself (not_sent, no_reply) carry none.
    if (r.transport.isEmpty() && (expectedRequestId == null || !expectedRequestId.equals(r.requestId))) return false;
    Jobs.State s = stateFor(r);
    if (s == null) return false;
    if (s == Jobs.State.DRAFT) {
      // Nothing left this app, so the job goes back to a draft the owner can send again. Only a job being sent can go back.
      Jobs.Job before = jobs.get(jobId);
      if (before == null || before.state != Jobs.State.SUBMITTING) return false;
      jobs.markNotSent(jobId, r.detail);
      return true;
    }
    if (s == Jobs.State.UNKNOWN) {
      Jobs.Job before = jobs.get(jobId);
      if (before == null || before.state.terminal() || before.state == Jobs.State.UNKNOWN) return false;
      jobs.markUnknown(jobId, r.detail.isEmpty() ? "droidcommand-AI could not confirm the outcome." : r.detail);
      return true;
    }
    Jobs.Remote remote = new Jobs.Remote();
    remote.id = expectedRequestId;
    remote.state = s == Jobs.State.AWAITING_APPROVAL ? "awaiting_approval" : s.name().toLowerCase(Locale.ROOT);
    remote.error = s == Jobs.State.FAILED ? (r.detail.isEmpty() ? r.code : r.detail) : "";
    if (s == Jobs.State.COMPLETED) remote.resultJson = r.resultJson.length() > 8000 ? "{}" : r.resultJson;
    remote.finished = System.currentTimeMillis();
    return jobs.applyRemote(jobId, remote);
  }

  /** Plain words for the owner about what a discovery (or any) reply says. Never claims more than the reply did. */
  public static String describe(Reply r) {
    if ("not_sent".equals(r.transport)) return "Not connected: " + (r.detail.isEmpty() ? "the request could not be sent" : r.detail) + "\nNothing was sent.";
    if ("no_reply".equals(r.transport)) return "droidcommand-AI did not reply in time. If a request was sent it may have run; it was not repeated.\n" + r.detail;
    if (!r.parsed) return "droidcommand-AI sent a reply this app could not read. Nothing was changed.";
    if ("not_paired".equals(r.code)) return "droidcommand-AI has not allowed VictorBots yet. Open droidcommand-AI, go to Connected apps, and allow VictorBots. Nothing ran.\n" + r.detail;
    if (r.incompatible()) return "droidcommand-AI speaks messaging versions " + r.minVersion + " to " + r.maxVersion + "; this app speaks " + MIN_VERSION + " to " + MAX_VERSION + ". Update the older app.";
    if ("pending_approval".equals(r.state) && r.ok)
      return "Waiting for your approval in droidcommand-AI. Nothing has been done yet. Allow or deny it there, then tap the same button again to collect the answer.";
    if ("running".equals(r.state) && r.ok)
      return "droidcommand-AI accepted the request and is still working on it. Tap the same button again to check its outcome; it will not be sent twice.";
    if (!r.ok) return "droidcommand-AI refused (" + (r.code.isEmpty() ? r.state : r.code) + "): " + r.detail;
    if (r.capabilities.isEmpty()) return "droidcommand-AI answered: " + (r.state.isEmpty() ? "ok" : r.state) + ".";
    int up = 0;
    StringBuilder down = new StringBuilder();
    for (Map.Entry<String, String> e : r.capabilities.entrySet()) {
      if ("available".equals(e.getValue())) up++;
      else down.append("\n• ").append(e.getKey().replace("communications.", "")).append(": ").append(Redact.snippet(e.getValue(), 120));
    }
    return "Connected. " + up + " of " + r.capabilities.size() + " messaging capabilities are available right now."
        + (down.length() == 0 ? "" : "\nNot available:" + down)
        + "\nAvailability is what droidcommand-AI reports; nothing has been sent.";
  }

  /**
   * Plain words for the answer to {@code communications.list_conversations}. Titles are the owner's own saved conversations,
   * shown only on this phone. Says what was read and that nothing was sent or changed.
   */
  public static String describeConversations(Reply r) {
    if (r.transport.length() > 0 || !r.parsed || !r.ok || !"completed".equals(r.state)) {
      if ("not_granted".equals(r.code))
        return "droidcommand-AI has not allowed VictorBots to read messages. In DroidCommand open Communications, choose Allow an app, pick VictorBots and tick the read permissions. Nothing was read.";
      return describe(r);
    }
    try {
      JSONObject res = new JSONObject(r.resultJson);
      JSONArray list = res.optJSONArray("conversations");
      if (list == null) return "droidcommand-AI answered, but not with a conversation list. Nothing was changed.";
      if (list.length() == 0)
        return "No conversation is shared with the assistant yet. In VictorSMS open a saved conversation and switch on \"Let my assistant read this conversation\". Read only: nothing was sent or changed.";
      StringBuilder b = new StringBuilder(list.length() + " conversation" + (list.length() == 1 ? "" : "s") + " shared with the assistant:");
      for (int i = 0; i < list.length() && i < 20; i++) {
        JSONObject c = list.getJSONObject(i);
        String title = c.optString("title", "").trim();
        b.append("\n• ").append(title.isEmpty() ? "(no title)" : Redact.snippet(title, 60)).append(" · ").append(c.optLong("message_count", 0)).append(" messages");
      }
      return b.append("\nRead only: nothing was sent or changed.").toString();
    } catch (JSONException e) {
      return "droidcommand-AI answered, but the list could not be read. Nothing was changed.";
    }
  }


  /** One archive identity returned by VictorSMS through DroidCommand, never a guessed recipient or phone number. */
  public static final class ConversationChoice {
    public final String id, title, provider;
    public final long messageCount;
    private ConversationChoice(String id, String title, String provider, long messageCount) {
      this.id = id; this.title = title; this.provider = provider; this.messageCount = messageCount;
    }
    public String label() {
      return title + " · " + provider + " · " + messageCount + " messages · " + id;
    }
  }

  /** Null means no valid completed list; an empty list is a valid answer. Ambiguous duplicate identities fail closed. */
  public static List<ConversationChoice> conversationChoices(Reply r) {
    if (r == null || !r.parsed || !r.ok || !r.transport.isEmpty() || !"completed".equals(r.state)) return null;
    try {
      JSONArray a = new JSONObject(r.resultJson).optJSONArray("conversations");
      if (a == null || a.length() > 100) return null;
      List<ConversationChoice> choices = new ArrayList<>();
      Set<String> ids = new HashSet<>();
      for (int i = 0; i < a.length(); i++) {
        JSONObject c = a.getJSONObject(i);
        String id = str(c, "id");
        if (!id.matches("[a-f0-9]{32}") || !ids.add(id)) return null;
        String title = Redact.snippet(str(c, "title"), 80);
        String provider = Redact.snippet(str(c, "provider"), 40);
        choices.add(new ConversationChoice(id, title.isEmpty() ? "(untitled)" : title,
            provider.isEmpty() ? "unknown provider" : provider, Math.max(0, c.optLong("message_count", 0))));
      }
      return choices;
    } catch (JSONException e) {
      return null;
    }
  }

  /** Accept only the actual one-message review-only result of generate_reply. Never turn errors or missing facts into a draft. */
  public static String reviewDraftText(Reply r) {
    if (r == null || !r.parsed || !r.ok || !r.transport.isEmpty() || !"completed".equals(r.state)) return null;
    try {
      JSONObject o = new JSONObject(r.resultJson);
      if (!Boolean.FALSE.equals(o.opt("sent")) || !Boolean.TRUE.equals(o.opt("requires_review"))) return null;
      Object needs = o.opt("needs_info");
      if (needs != null && needs != JSONObject.NULL && (!(needs instanceof String) || !((String) needs).trim().isEmpty())) return null;
      JSONArray a = o.optJSONArray("messages");
      if (a == null || a.length() != 1 || !(a.opt(0) instanceof String)) return null;
      String text = a.getString(0);
      return text.trim().isEmpty() || text.length() > 1600 ? null : text;
    } catch (JSONException e) {
      return null;
    }
  }

  /** The broker's metadata-only folder result. Never open these references in VictorBots. */
  public static final class SharedEntry {
    public final String ref, name, mime;
    public final boolean directory;
    public final long size;
    private SharedEntry(String ref, String name, String mime, boolean directory, long size) {
      this.ref = ref; this.name = name; this.mime = mime; this.directory = directory; this.size = size;
    }
    public String label() {
      return name + (directory ? " · Folder" : " · " + (mime.isEmpty() ? "File" : mime) + (size < 0 ? "" : " · " + size + " bytes"));
    }
  }

  public static final class SharedListing {
    public final List<SharedEntry> entries;
    public final boolean truncated;
    private SharedListing(List<SharedEntry> entries, boolean truncated) {
      this.entries = Collections.unmodifiableList(entries);
      this.truncated = truncated;
    }
  }

  private static final String TREE_PREFIX = "content://com.android.externalstorage.documents/tree/";
  private static boolean treeRef(String ref) {
    return ref.length() <= 2048 && ref.startsWith(TREE_PREFIX) &&
        ref.substring(TREE_PREFIX.length()).matches("[A-Za-z0-9._~%-]+");
  }

  private static String rootOf(String ref) {
    int split = ref.indexOf("/document/", TREE_PREFIX.length());
    String root = split < 0 ? ref : ref.substring(0, split);
    if (!treeRef(root) || ref.length() > 2048) return null;
    if (split >= 0) {
      String rootId = root.substring(TREE_PREFIX.length());
      String doc = ref.substring(split + "/document/".length());
      if (!doc.matches("[A-Za-z0-9._~%-]+") || !doc.startsWith(rootId + "%2F") || doc.length() <= rootId.length() + 3) return null;
    }
    return root;
  }

  private static boolean directChild(String child, String folder) {
    String root = rootOf(folder);
    if (root == null || !root.equals(rootOf(child)) || !child.startsWith(root + "/document/")) return false;
    String parent = folder.equals(root) ? root.substring(TREE_PREFIX.length()) : folder.substring((root + "/document/").length());
    String doc = child.substring((root + "/document/").length());
    String prefix = parent + "%2F";
    if (!doc.startsWith(prefix)) return false;
    String leaf = doc.substring(prefix.length());
    return !leaf.isEmpty() && !leaf.contains("%2F") && !leaf.equals(".") && !leaf.equals("..");
  }

  /** Parent within the same original tree; null means return to the shared-root list. */
  public static String parentFolder(String folder) {
    String root = folder == null ? null : rootOf(folder);
    if (root == null || root.equals(folder)) return null;
    int last = folder.lastIndexOf("%2F");
    String parent = folder.substring(0, last);
    return parent.equals(root + "/document/" + root.substring(TREE_PREFIX.length())) ? root : parent;
  }

  /** Fail closed on a mismatched conversation, folder, ambiguous identity or malformed result. */
  public static SharedListing sharedListing(Reply reply, String conversation, String folder) {
    if (reply == null || !reply.parsed || !reply.ok || !reply.transport.isEmpty() || !"completed".equals(reply.state) ||
        conversation == null || !conversation.matches("[a-f0-9]{32}") || (folder != null && rootOf(folder) == null)) return null;
    try {
      JSONObject result = new JSONObject(reply.resultJson);
      if (!conversation.equals(result.opt("conversation")) ||
          (folder == null ? result.has("folder_ref") : !folder.equals(result.opt("folder_ref"))) ||
          !(result.opt("truncated") instanceof Boolean)) return null;
      JSONArray entries = result.optJSONArray("entries");
      if (entries == null || entries.length() > 20) return null;
      List<SharedEntry> out = new ArrayList<>();
      Set<String> seen = new HashSet<>();
      for (int i = 0; i < entries.length(); i++) {
        JSONObject e = entries.getJSONObject(i);
        if (!(e.opt("ref") instanceof String) || !(e.opt("directory") instanceof Boolean)) return null;
        String ref = e.getString("ref");
        boolean directory = e.getBoolean("directory");
        if (ref.length() > 2048 || !seen.add(ref)) return null;
        if (folder == null) {
          if (!directory || !treeRef(ref)) return null;
        } else if (!directChild(ref, folder)) return null;
        String name = Redact.snippet(str(e, "name"), 100);
        if (folder == null) name = Redact.snippet(ref.substring(TREE_PREFIX.length()), 180);
        String mime = Redact.snippet(str(e, "mime"), 100);
        Object rawSize = e.opt("size");
        if (rawSize != null && rawSize != JSONObject.NULL && (!(rawSize instanceof Number) || ((Number) rawSize).longValue() < 0)) return null;
        long size = rawSize instanceof Number ? ((Number) rawSize).longValue() : -1;
        out.add(new SharedEntry(ref, name.isEmpty() ? "(unnamed)" : name, mime, directory, size));
      }
      return new SharedListing(out, result.getBoolean("truncated"));
    } catch (JSONException ex) {
      return null;
    }
  }

  /** Metadata only: this is a UI hint; DroidCommand validates the actual bytes and permissions. */
  public static boolean canReviewMedia(SharedEntry entry) {
    return entry != null && !entry.directory && entry.size > 0 && entry.size <= 128 * 1024 &&
        Arrays.asList("image/jpeg", "image/png", "image/gif", "audio/amr", "audio/mpeg", "audio/mp4").contains(entry.mime);
  }

  /** A completed broker handoff is NOT a delivery receipt. Accept only the known review protocol. */
  public static String mediaReviewDraftId(Reply r) {
    if (r == null || !r.parsed || !r.ok || !r.transport.isEmpty() || !"completed".equals(r.state)) return null;
    try {
      JSONObject o = new JSONObject(r.resultJson);
      Object id = o.opt("draft_id");
      if (!(id instanceof String) || !((String) id).matches("dca-media-[a-f0-9]{48}") ||
          !Boolean.FALSE.equals(o.opt("delivery_confirmed")) ||
          !Boolean.TRUE.equals(o.opt("awaiting_owner")) || !"awaiting_owner".equals(o.opt("state"))) return null;
      return (String) id;
    } catch (JSONException ex) {
      return null;
    }
  }

  private CommsCodec() {}
}
