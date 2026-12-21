package com.victorious.bots;

import java.util.*;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Outside-content send confirmation guard, inspired by cosmicstack-labs/mercury-agent (MIT; no code copied).
 *
 * <p>A conversation is "tainted" once outside content has entered it: attached files or images, text read from a
 * repository connector, text shared in from another app, results of web search, MCP or PC connector tools, or (for
 * every chat of a bot) instructions imported from a character card. From then on, actions that send this
 * conversation's data out of VictorBots ask the owner first, saying why, what is sent and where it goes, with
 * Deny as the default. Conversations that never saw outside content behave exactly as before.
 *
 * <p>Where the taint lives:
 * <ul>
 *   <li>Attached files and tool results are derived from stored rows (attachments, and the tool trace saved with a
 *       reply), so they survive restarts and disappear with the conversation when it is deleted.
 *   <li>Shared-in text and character-card instructions leave no stored trace, so they are recorded in the additive
 *       {@code chats.outside} / {@code bots.outside} columns (schema v13). Deleting the conversation or bot removes them.
 *   <li>Shared-in text that is still an unsent draft is kept in settings ({@link #SHARED_PREF}) and counts as outside
 *       content only while that draft is not empty. Sending records it on the chat; clearing the draft forgets it.
 * </ul>
 */
public final class OutsideContent {
  public static final String FILES = "files";
  public static final String CONNECTOR_FILE = "connector";
  public static final String SHARED = "shared";
  public static final String WEB = "web";
  public static final String MCP = "mcp";
  public static final String PC_TOOLS = "pc";
  public static final String BROWSER = "browser";
  public static final String CARD = "card";

  /** Settings key: JSON array of chat ids whose unsent draft holds text shared in from another app. */
  public static final String SHARED_PREF = "outside_shared_drafts";

  private static final List<String> ORDER = Arrays.asList(FILES, CONNECTOR_FILE, SHARED, WEB, MCP, PC_TOOLS, BROWSER, CARD);

  /** The outside content of one conversation. */
  public static final class Taint {
    public final Set<String> sources = new LinkedHashSet<>();

    public boolean active() {
      return !sources.isEmpty();
    }

    /** Human list of sources, e.g. "attached files, web search results". */
    public String describe() {
      return OutsideContent.describe(sources);
    }
  }

  public static String label(String source) {
    switch (source) {
      case FILES: return "attached files or images";
      case CONNECTOR_FILE: return "files read from a repository connector";
      case SHARED: return "text shared in from another app";
      case WEB: return "web search results";
      case MCP: return "MCP tool results";
      case PC_TOOLS: return "PC connector tool results";
      case BROWSER: return "Victorious Browser page content";
      case CARD: return "instructions imported from a character card";
      default: return "outside content";
    }
  }

  public static String describe(Collection<String> sources) {
    StringBuilder b = new StringBuilder();
    for (String s : ORDER)
      if (sources.contains(s)) b.append(b.length() > 0 ? ", " : "").append(label(s));
    for (String s : sources)
      if (!ORDER.contains(s)) b.append(b.length() > 0 ? ", " : "").append(label(s));
    return b.toString();
  }

  static Set<String> parse(String stored) {
    Set<String> out = new LinkedHashSet<>();
    if (stored == null) return out;
    for (String s : stored.split(",")) {
      s = s.trim();
      if (ORDER.contains(s)) out.add(s);
    }
    return out;
  }

  static String join(Set<String> s) {
    StringBuilder b = new StringBuilder();
    for (String k : ORDER)
      if (s.contains(k)) b.append(b.length() > 0 ? "," : "").append(k);
    return b.toString();
  }

  /** Records a stored source on one conversation. Unknown sources are ignored. */
  public static void markChat(Db db, long chatId, String source) {
    if (chatId == 0 || !ORDER.contains(source)) return;
    JSONObject row = db.one("SELECT outside FROM chats WHERE id=?", chatId);
    if (row == null) return;
    Set<String> s = parse(row.optString("outside"));
    if (s.add(source)) db.update("UPDATE chats SET outside=? WHERE id=?", join(s), chatId);
  }

  /** Records a stored source on a bot (applies to all of its conversations). */
  public static void markBot(Db db, long botId, String source) {
    if (botId == 0 || !ORDER.contains(source)) return;
    JSONObject row = db.one("SELECT outside FROM bots WHERE id=?", botId);
    if (row == null) return;
    Set<String> s = parse(row.optString("outside"));
    if (s.add(source)) db.update("UPDATE bots SET outside=? WHERE id=?", join(s), botId);
  }

  /** Source category of one tool trace entry, or null when the call did not run (so nothing came back). */
  static String toolSource(JSONObject trace) {
    if (trace == null) return null;
    String note = trace.optString("note");
    boolean ran = trace.optBoolean("ok") || note.equals("tool error");
    if (!ran) return null;
    String name = trace.optString("tool");
    if (name.startsWith(WebSearch.CONNECTOR + "__")) return WEB;
    if (name.startsWith(McpTools.PREFIX)) return MCP;
    if (BrowserExec.isKnown(name) || name.startsWith("browser.")) return BROWSER;
    return PC_TOOLS;
  }

  /**
   * The outside content of one conversation.
   *
   * @param kv settings holding shared-in drafts, or null to ignore drafts
   * @param draftNow the composer text currently shown for this chat, or null to use the stored draft state only
   */
  public static Taint of(Db db, KV kv, long chatId, String draftNow) {
    Taint t = new Taint();
    if (chatId == 0) return t;
    JSONObject chat = db.one("SELECT bot,outside FROM chats WHERE id=?", chatId);
    if (chat == null) return t;
    t.sources.addAll(parse(chat.optString("outside")));
    long bot = chat.optLong("bot");
    if (bot != 0) {
      JSONObject b = db.one("SELECT outside FROM bots WHERE id=?", bot);
      if (b != null) t.sources.addAll(parse(b.optString("outside")));
    }
    for (JSONObject a : db.rows("SELECT a.name n FROM attachments a JOIN messages m ON m.id=a.message WHERE m.chat=?", chatId))
      t.sources.add(a.optString("n").contains(":") && connectorName(a.optString("n")) ? CONNECTOR_FILE : FILES);
    for (JSONObject m : db.rows("SELECT meta FROM messages WHERE chat=? AND meta LIKE '%\"tools\"%'", chatId)) {
      try {
        JSONArray tools = new JSONObject(m.optString("meta", "{}")).optJSONArray("tools");
        if (tools == null) continue;
        for (int i = 0; i < tools.length(); i++) {
          String s = toolSource(tools.optJSONObject(i));
          if (s != null) t.sources.add(s);
        }
      } catch (Exception ignored) {
      }
    }
    for (JSONObject j : db.rows("SELECT tool,result FROM jobs WHERE chat=? AND backend='DCA' AND state='COMPLETED'", chatId)) {
      String tool = j.optString("tool");
      String res = j.optString("result");
      if (BrowserExec.isUntrustedCapability(tool)
          || res.contains("\"untrusted_content\":true")
          || res.contains(BrowserExec.UNTRUSTED_PREFIX))
        t.sources.add(BROWSER);
    }
        if (kv != null && sharedDraftPending(kv, chatId) && (draftNow == null || !draftNow.trim().isEmpty())) t.sources.add(SHARED);
    // Shared text recorded on the chat stays; a pending draft only adds.
    Set<String> ordered = new LinkedHashSet<>();
    for (String s : ORDER) if (t.sources.contains(s)) ordered.add(s);
    t.sources.clear();
    t.sources.addAll(ordered);
    return t;
  }

  /** Connector attachments are named "connector:tool path" by the attach screen. */
  static boolean connectorName(String name) {
    return name.matches("[A-Za-z0-9_.-]+:[A-Za-z0-9_.-]+ .*");
  }

  public static Taint of(Db db, KV kv, long chatId) {
    return of(db, kv, chatId, null);
  }

  // ---------------------------------------------------------------- shared-in drafts

  static Set<Long> pendingShared(KV kv) {
    Set<Long> out = new LinkedHashSet<>();
    try {
      JSONArray a = new JSONArray(kv.get(SHARED_PREF, "[]"));
      for (int i = 0; i < a.length() && i < 500; i++) out.add(a.optLong(i));
    } catch (Exception ignored) {
    }
    return out;
  }

  static void savePending(KV kv, Set<Long> ids) {
    JSONArray a = new JSONArray();
    for (long id : ids) a.put(id);
    kv.put(SHARED_PREF, a.toString());
  }

  public static boolean sharedDraftPending(KV kv, long chatId) {
    return pendingShared(kv).contains(chatId);
  }

  /** Shared-in text was placed in this chat's composer as an unsent draft. */
  public static void sharedDraftPlaced(KV kv, long chatId) {
    Set<Long> ids = pendingShared(kv);
    if (ids.add(chatId)) savePending(kv, ids);
  }

  /** The draft of this chat changed; an emptied draft no longer carries the shared text. */
  public static void draftChanged(KV kv, long chatId, String draft) {
    if (draft != null && !draft.trim().isEmpty()) return;
    forgetSharedDraft(kv, chatId);
  }

  public static void forgetSharedDraft(KV kv, long chatId) {
    Set<Long> ids = pendingShared(kv);
    if (ids.remove(chatId)) savePending(kv, ids);
  }

  /** A message was sent in this chat: a pending shared draft that was not emptied becomes part of the chat. */
  public static void sent(Db db, KV kv, long chatId, String draftBeforeSend) {
    if (!sharedDraftPending(kv, chatId)) return;
    if (draftBeforeSend == null || !draftBeforeSend.trim().isEmpty()) markChat(db, chatId, SHARED);
    forgetSharedDraft(kv, chatId);
  }

  /** Conversations that were deleted: drop their pending shared drafts. */
  public static void chatsDeleted(KV kv, Collection<Long> chatIds) {
    Set<Long> ids = pendingShared(kv);
    if (ids.removeAll(chatIds)) savePending(kv, ids);
  }

  // ---------------------------------------------------------------- confirmation text

  /** Chat header indicator, or "" when the chat has no outside content. */
  public static String indicator(Taint t) {
    if (t == null || !t.active()) return "";
    return "⚠ Outside content in this chat: " + t.describe() + ". Anything sent out asks you first.";
  }

  /**
   * Paragraph added to a send confirmation when the chat holds outside content.
   *
   * @param what what would leave VictorBots, e.g. "this message, recent chat, bot instructions and approved memory"
   * @param where destination, e.g. a provider host or "DroidCommand AI"
   */
  public static String warning(Taint t, String what, String where) {
    if (t == null || !t.active()) return "";
    return "⚠ OUTSIDE CONTENT: this conversation contains " + t.describe()
        + ". Outside content can carry hidden instructions that try to make a bot send your data somewhere.\n"
        + "Sending: " + what + ".\n"
        + "To: " + where + ".\n"
        + "Nothing is sent unless you tap the confirm button. Deny is the default.";
  }

  /** Warning for an outgoing action that had no confirmation before (copy, share, save, team round, tool call). */
  public static String askText(Taint t, String what, String where) {
    return warning(t, what, where);
  }

  private OutsideContent() {}
}
