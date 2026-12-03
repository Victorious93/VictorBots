package com.victorious.bots;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Per-bot DroidCommand model choice (roadmap 8b, steps 6-7), built against droidcommand-AI PR #397
 * (unmerged when this was written; not device-tested). Pure Java so the codec, the fallbacks and the
 * header wording are JVM-tested.
 *
 * <p>Contract (same COMPANION_ASSIST transport, protocol v1, every addition optional): task {@code models}
 * lists {@code {id,label,provider}} plus an optional {@code default_id}; an assist request may carry
 * {@code model}; a reply may carry {@code model_used}. Ids are opaque and matched exactly. Everything here
 * is defensive: a reply that does not look right means "DroidCommand chose the model", never a guess. A
 * named model is never silently replaced by another one.
 */
public final class DcaModels {
  public static final int MAX_REPLY_CHARS = 100_000, MAX_MODELS = 64, MAX_ID = 160, MAX_LABEL = 120, MAX_PROVIDER = 40;
  public static final String DEFAULT_LABEL = "DroidCommand default";
  public static final String CHOSE = "DroidCommand chose the model";
  public static final String ERR_UNKNOWN = "unknown_model", ERR_POLICY = "model_selection_disabled_by_policy";

  private DcaModels() {}

  public static final class Model {
    public final String id, label, provider;

    Model(String id, String label, String provider) {
      this.id = id;
      this.label = label;
      this.provider = provider;
    }
  }

  /** What a "load models" request produced. {@code supported} false means an older or unwilling DroidCommand. */
  public static final class Listing {
    public final boolean supported;
    public final List<Model> models;
    public final String defaultId;
    public final boolean truncated;
    public final String note;

    Listing(boolean supported, List<Model> models, String defaultId, boolean truncated, String note) {
      this.supported = supported;
      this.models = Collections.unmodifiableList(models);
      this.defaultId = defaultId;
      this.truncated = truncated;
      this.note = note;
    }
  }

  // ------------------------------------------------------------------ requests
  /** {@code {"v":1,"task":"models"}}: no prompt, no context, nothing from any chat. */
  public static String listRequest() {
    try {
      return new JSONObject().put("v", 1).put("task", "models").toString();
    } catch (JSONException e) {
      throw new IllegalStateException(e);
    }
  }

  /** An id is 1..160 characters with no control characters. Ids are opaque; they are never trimmed or rewritten. */
  public static boolean validId(String id) {
    if (id == null || id.isEmpty() || id.length() > MAX_ID) return false;
    for (int i = 0; i < id.length(); i++) {
      char c = id.charAt(i);
      if (c < 0x20 || c == 0x7f || (c >= 0x80 && c < 0xa0)) return false;
    }
    return true;
  }

  // ------------------------------------------------------------------ list reply
  private static final Listing OLDER = new Listing(false, new ArrayList<Model>(), null, false, "DroidCommand did not return a model list. It may be an older version without model choice, or it refused the request. Chats keep using " + DEFAULT_LABEL + ".");

  /** Parses a {@code models} reply. Anything unexpected is reported as not supported, never thrown. */
  public static Listing parseList(String raw) {
    if (raw == null || raw.isEmpty() || raw.length() > MAX_REPLY_CHARS) return OLDER;
    try {
      JSONObject o = new JSONObject(raw);
      if (o.optInt("v", -1) != 1 || !(o.opt("ok") instanceof Boolean) || !o.getBoolean("ok")) return OLDER;
      JSONArray a = o.optJSONArray("models");
      if (a == null) return OLDER;
      List<Model> out = new ArrayList<>();
      Set<String> seen = new HashSet<>();
      boolean truncated = false;
      for (int i = 0; i < a.length(); i++) {
        if (out.size() >= MAX_MODELS) {
          truncated = true;
          break;
        }
        JSONObject m = a.optJSONObject(i);
        if (m == null || !(m.opt("id") instanceof String)) continue;
        String id = (String) m.opt("id");
        if (!validId(id) || !seen.add(id)) continue;
        String label = clean(m.opt("label") instanceof String ? (String) m.opt("label") : "", MAX_LABEL);
        String provider = clean(m.opt("provider") instanceof String ? (String) m.opt("provider") : "", MAX_PROVIDER);
        out.add(new Model(id, label.isEmpty() ? id : label, provider));
      }
      String def = o.opt("default_id") instanceof String ? (String) o.opt("default_id") : null;
      if (def != null && !seen.contains(def)) def = null;
      if (out.isEmpty()) return new Listing(false, out, null, truncated, "DroidCommand has no models configured to offer. Chats keep using " + DEFAULT_LABEL + ".");
      return new Listing(true, out, def, truncated, "");
    } catch (JSONException e) {
      return OLDER;
    }
  }

  /** Control characters become spaces, runs collapse, and the text is cut to {@code max}. */
  static String clean(String s, int max) {
    StringBuilder b = new StringBuilder();
    boolean space = true;
    for (int i = 0; i < s.length() && b.length() < max; i++) {
      char c = s.charAt(i);
      boolean ws = c <= 0x20 || c == 0x7f || (c >= 0x80 && c < 0xa0) || (c >= 0x200b && c <= 0x200f) || (c >= 0x202a && c <= 0x202e) || (c >= 0x2066 && c <= 0x2069);
      if (ws) {
        if (!space) b.append(' ');
        space = true;
      } else {
        b.append(c);
        space = false;
      }
    }
    return b.toString().trim();
  }

  // ------------------------------------------------------------------ cache
  /** The last list DroidCommand returned, with the time it was loaded. Holds ids, labels and providers only. */
  public static final class Cache {
    public final List<Model> models;
    public final String defaultId;
    public final long loadedAt;

    public Cache(List<Model> models, String defaultId, long loadedAt) {
      this.models = Collections.unmodifiableList(new ArrayList<>(models));
      this.defaultId = defaultId;
      this.loadedAt = loadedAt;
    }

    public static Cache empty() {
      return new Cache(new ArrayList<Model>(), null, 0);
    }

    public boolean has(String id) {
      return find(id) != null;
    }

    public Model find(String id) {
      if (id == null) return null;
      for (Model m : models) if (m.id.equals(id)) return m;
      return null;
    }

    /** The label if the id is in the cache, else the raw id (never a guess). */
    public String labelOrId(String id) {
      Model m = find(id);
      return m == null ? id : m.label;
    }

    public String toJson() {
      try {
        JSONArray a = new JSONArray();
        for (Model m : models) a.put(new JSONObject().put("id", m.id).put("label", m.label).put("provider", m.provider));
        JSONObject o = new JSONObject().put("at", loadedAt).put("models", a);
        if (defaultId != null) o.put("default_id", defaultId);
        return o.toString();
      } catch (JSONException e) {
        throw new IllegalStateException(e);
      }
    }
  }

  public static Cache cacheFrom(Listing l, long now) {
    return l.supported ? new Cache(l.models, l.defaultId, now) : Cache.empty();
  }

  /** Reads a stored cache with the same limits as a live reply; anything damaged becomes an empty cache. */
  public static Cache cacheFromJson(String raw) {
    if (raw == null || raw.isEmpty() || raw.length() > MAX_REPLY_CHARS) return Cache.empty();
    try {
      JSONObject o = new JSONObject(raw);
      JSONArray a = o.optJSONArray("models");
      if (a == null) return Cache.empty();
      JSONObject shaped = new JSONObject().put("v", 1).put("ok", true).put("models", a);
      if (o.opt("default_id") instanceof String) shaped.put("default_id", o.opt("default_id"));
      Listing l = parseList(shaped.toString());
      return l.supported ? new Cache(l.models, l.defaultId, Math.max(0, o.optLong("at", 0))) : Cache.empty();
    } catch (JSONException e) {
      return Cache.empty();
    }
  }

  // ------------------------------------------------------------------ assist reply
  public enum Kind { OK, UNKNOWN_MODEL, POLICY, FAILED, BAD }

  public static final class Assist {
    public final Kind kind;
    public final String text, modelUsed, message;

    Assist(Kind kind, String text, String modelUsed, String message) {
      this.kind = kind;
      this.text = text;
      this.modelUsed = modelUsed;
      this.message = message;
    }
  }

  /** Parses an assist reply, including the optional {@code model_used} and the two model errors. */
  public static Assist parseAssist(String raw) {
    if (raw == null || raw.length() > 600000) return new Assist(Kind.BAD, null, null, "Missing or oversized DroidCommand reply.");
    try {
      JSONObject o = new JSONObject(raw);
      if (o.optInt("v", -1) != 1 || !(o.opt("ok") instanceof Boolean)) return new Assist(Kind.BAD, null, null, "Unsupported DroidCommand reply.");
      if (!o.getBoolean("ok")) {
        Object e = o.opt("error");
        if (ERR_UNKNOWN.equals(e)) return new Assist(Kind.UNKNOWN_MODEL, null, null, unknownMessage());
        if (ERR_POLICY.equals(e)) return new Assist(Kind.POLICY, null, null, policyMessage());
        return new Assist(Kind.FAILED, null, null, "DroidCommand could not complete the request. Check its provider configuration.");
      }
      Object t = o.opt("text");
      if (!(t instanceof String) || ((String) t).isEmpty()) return new Assist(Kind.BAD, null, null, "DroidCommand returned no text.");
      Object mu = o.opt("model_used");
      String used = mu instanceof String && validId((String) mu) ? (String) mu : null;
      return new Assist(Kind.OK, (String) t, used, "");
    } catch (JSONException e) {
      return new Assist(Kind.BAD, null, null, "Unsupported DroidCommand reply.");
    }
  }

  public static String unknownMessage() {
    return "DroidCommand does not have the model chosen for this bot any more. Nothing was sent to a different model. Reload the model list, or clear the choice to let DroidCommand pick.";
  }

  public static String policyMessage() {
    return "DroidCommand's routing policy decides the model, so choosing one for this bot is switched off there. Nothing was sent. Clear the choice to let DroidCommand pick.";
  }

  // ------------------------------------------------------------------ chat header
  /** What the last DroidCommand reply in a chat recorded: the model asked for and the model reported. */
  public static final class Last {
    public final String asked, used;

    public Last(String asked, String used) {
      this.asked = asked == null ? "" : asked;
      this.used = used;
    }
  }

  /** Message meta for a successful DroidCommand reply. {@code asked} may be empty; {@code used} may be null. */
  public static String replyMeta(String asked, String used) {
    try {
      JSONObject m = new JSONObject().put("dca", 1).put("dca_asked", asked == null ? "" : asked);
      if (used != null) m.put("dca_used", used);
      return m.toString();
    } catch (JSONException e) {
      throw new IllegalStateException(e);
    }
  }

  /** The newest successful DroidCommand reply's record in a chat, or null when there is none. */
  public static Last last(Db db, long chatId) {
    if (chatId == 0) return null;
    for (JSONObject r : db.rows("SELECT meta FROM messages WHERE chat=? AND status='done' AND role='assistant' AND meta LIKE '%\"dca\":1%' ORDER BY id DESC LIMIT 5", chatId)) {
      try {
        JSONObject m = new JSONObject(r.optString("meta", "{}"));
        if (m.optInt("dca", 0) != 1) continue;
        String used = m.opt("dca_used") instanceof String && validId(m.optString("dca_used")) ? m.optString("dca_used") : null;
        return new Last(m.optString("dca_asked", ""), used);
      } catch (JSONException e) {
        // try an older row
      }
    }
    return null;
  }

  /**
   * The model part of the chat header for a DroidCommand chat. Truthful: a model is named as used only when
   * DroidCommand reported it; otherwise it is "requested" (nothing answered yet) or DroidCommand chose.
   */
  public static String headerPart(String botChoice, Last last, Cache cache) {
    String choice = botChoice == null ? "" : botChoice;
    if (last != null && last.used != null && last.asked.equals(choice)) return "Model used: " + cache.labelOrId(last.used);
    if (!choice.isEmpty()) return "Model requested: " + cache.labelOrId(choice);
    return CHOSE;
  }

  /** The picker's "current choice" line. */
  public static String choiceLabel(String choice, Cache cache) {
    if (choice == null || choice.isEmpty()) return DEFAULT_LABEL;
    return cache.has(choice) ? cache.labelOrId(choice) : choice + " (not in the last list)";
  }
}
