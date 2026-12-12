package com.victorious.bots;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Unsent composer text, kept per conversation (direct chats and team chats share the chat id space).
 * Pure Java so the storage rules are JVM-tested; the screens keep the JSON string in the private
 * settings file under {@link #PREF}.
 *
 * <p>Stored form: {@code {"v":1,"d":[{"id":<chat id>,"t":"<text>"}, ...]}} ordered oldest first, so the
 * least recently saved conversation is dropped first when more than {@link #MAX_CONVERSATIONS} are kept.
 * Each text is cut at {@link #MAX_TEXT} characters without splitting a surrogate pair. Malformed,
 * wrong-version or oversized stored JSON is ignored (read as no drafts). Empty text is not stored.
 * It holds only what the owner typed and never sent; it is not part of the workspace export.
 */
public final class ChatDrafts {
  public static final String PREF = "chat_drafts";
  public static final int MAX_TEXT = 20_000;
  public static final int MAX_CONVERSATIONS = 50;
  /** Upper bound for stored JSON: every kept draft fully escaped (6 characters per char) plus overhead. */
  public static final int MAX_JSON = MAX_CONVERSATIONS * (MAX_TEXT * 6 + 64) + 64;

  private ChatDrafts() {}

  /** Cuts {@code s} to at most {@link #MAX_TEXT} UTF-16 units, never leaving half of a surrogate pair. */
  public static String bound(String s) {
    if (s == null) return "";
    if (s.length() <= MAX_TEXT) return s;
    int end = MAX_TEXT;
    if (Character.isHighSurrogate(s.charAt(end - 1)) && Character.isLowSurrogate(s.charAt(end))) end--;
    return s.substring(0, end);
  }

  /** Parses stored JSON into an insertion-ordered map (oldest first). Never throws; bad input gives an empty map. */
  static LinkedHashMap<Long, String> parse(String json) {
    LinkedHashMap<Long, String> out = new LinkedHashMap<>();
    if (json == null || json.isEmpty() || json.length() > MAX_JSON) return out;
    try {
      JSONObject o = new JSONObject(json);
      if (o.optInt("v") != 1) return out;
      JSONArray a = o.optJSONArray("d");
      if (a == null) return out;
      for (int i = 0; i < a.length(); i++) {
        JSONObject e = a.optJSONObject(i);
        if (e == null) continue;
        long id = e.optLong("id", 0);
        Object t = e.opt("t");
        if (id <= 0 || !(t instanceof String)) continue;
        String text = bound((String) t);
        if (text.isEmpty()) continue;
        out.remove(id);
        out.put(id, text);
      }
    } catch (Exception e) {
      return new LinkedHashMap<>();
    }
    trim(out);
    return out;
  }

  private static void trim(LinkedHashMap<Long, String> m) {
    Iterator<Long> it = m.keySet().iterator();
    while (m.size() > MAX_CONVERSATIONS && it.hasNext()) {
      it.next();
      it.remove();
    }
  }

  static String write(Map<Long, String> m) {
    try {
      JSONArray a = new JSONArray();
      for (Map.Entry<Long, String> e : m.entrySet()) a.put(new JSONObject().put("id", e.getKey().longValue()).put("t", e.getValue()));
      return new JSONObject().put("v", 1).put("d", a).toString();
    } catch (JSONException e) {
      throw new IllegalStateException(e);
    }
  }

  /** The stored unsent text for {@code chatId}, or "" when there is none. */
  public static String get(String json, long chatId) {
    String t = parse(json).get(chatId);
    return t == null ? "" : t;
  }

  /**
   * Returns the stored JSON with {@code chatId}'s draft set to {@code text} (now the newest entry).
   * Empty text removes the draft instead.
   */
  public static String put(String json, long chatId, String text) {
    LinkedHashMap<Long, String> m = parse(json);
    if (chatId <= 0) return write(m);
    m.remove(chatId);
    String t = bound(text);
    if (!t.isEmpty()) m.put(chatId, t);
    trim(m);
    return write(m);
  }

  /** Returns the stored JSON without {@code chatId}'s draft. */
  public static String remove(String json, long chatId) {
    LinkedHashMap<Long, String> m = parse(json);
    m.remove(chatId);
    return write(m);
  }

  /** Returns the stored JSON without the drafts of any of {@code chatIds} (deleted conversations). */
  public static String removeAll(String json, List<Long> chatIds) {
    LinkedHashMap<Long, String> m = parse(json);
    if (chatIds != null) for (Long id : chatIds) if (id != null) m.remove(id);
    return write(m);
  }

  /** Number of stored drafts (for tests and diagnostics). */
  public static int size(String json) {
    return parse(json).size();
  }

  /** Stored conversation ids, oldest first (for tests). */
  public static List<Long> ids(String json) {
    return new ArrayList<>(parse(json).keySet());
  }
}
