package com.victorious.bots;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import org.json.JSONObject;

/**
 * Markdown export of one conversation (direct or team) as readable text, with secrets hidden by {@link Redact}.
 *
 * <p>Pure Java: it only formats rows it is given. It sends nothing, writes nothing and reads no keys, profiles'
 * credentials or avatar pictures. Replaced, pending and failed messages are left out, like the earlier export.
 * Redaction is on by default ({@link #markdown}); the unredacted form exists only for the owner to choose
 * explicitly in the export dialog.
 */
public final class ChatExport {
  /** Label written into every redacted export. */
  public static final String REDACTED_LABEL = "Redaction: ON. Credential values VictorBots recognises (API keys, tokens, passwords, sign-in headers) are replaced with [redacted].";
  /** Label written into an export the owner chose to leave unredacted. */
  public static final String UNREDACTED_LABEL = "Redaction: OFF (chosen by you). This export may contain credentials exactly as they appear in the chat.";
  /** Bound for one export, in characters (well under the share sheet limit of 100,000 and the bot-folder write limit). */
  public static final int MAX_CHARS = 90_000;

  private ChatExport() {}

  /** One stored message, as read from the {@code messages} table. */
  public static final class Turn {
    public final long id, created, author;
    public final String role, status, kind, body, meta;

    public Turn(long id, String role, String status, String kind, String body, long created, long author, String meta) {
      this.id = id;
      this.role = role == null ? "" : role;
      this.status = status == null ? "" : status;
      this.kind = kind == null || kind.isEmpty() ? "text" : kind;
      this.body = body == null ? "" : body;
      this.created = created;
      this.author = author;
      this.meta = meta == null ? "" : meta;
    }

    public static Turn from(JSONObject r) {
      return new Turn(r.optLong("id"), r.optString("role"), r.optString("status"), r.optString("kind", "text"), r.optString("body"),
          r.optLong("created"), r.optLong("author"), r.optString("meta", "{}"));
    }
  }

  public static List<Turn> from(List<JSONObject> rows) {
    List<Turn> out = new ArrayList<>();
    for (JSONObject r : rows) out.add(Turn.from(r));
    return out;
  }

  /** Who the chat belongs to, for the header. {@code team} chats have no single bot. */
  public static final class Chat {
    public final String title, botName, botSymbol;
    public final boolean team;
    public final List<String> members;

    public Chat(String title, String botName, String botSymbol, boolean team, List<String> members) {
      this.title = title == null ? "" : title;
      this.botName = botName == null ? "" : botName;
      this.botSymbol = botSymbol == null ? "" : botSymbol;
      this.team = team;
      this.members = members == null ? new ArrayList<String>() : members;
    }
  }

  /** True when the turn is part of the export: done and not replaced. */
  static boolean exported(Turn t) {
    return "done".equals(t.status);
  }

  static String roleLabel(Turn t, Chat c, Map<Long, String> authors) {
    if ("user".equals(t.role)) return "User";
    if ("assistant".equals(t.role) && !"notice".equals(t.kind)) {
      String who = c.team ? (authors != null && authors.containsKey(t.author) ? authors.get(t.author) : "") : c.botName;
      who = oneLine(who);
      return who.isEmpty() ? "Bot" : "Bot (" + who + ")";
    }
    return "notice".equals(t.kind) ? "System (notice)" : "System";
  }

  /** Short model / route receipt from a reply's stored metadata, or "" when there is none. Never reads keys. */
  public static String receipt(String meta) {
    JSONObject m;
    try {
      m = new JSONObject(meta == null || meta.isEmpty() ? "{}" : meta);
    } catch (Exception e) {
      return "";
    }
    List<String> parts = new ArrayList<>();
    if (m.optInt("dca", 0) == 1) {
      parts.add("route: DroidCommand on this phone");
      String used = oneLine(m.optString("dca_used"));
      if (!used.isEmpty()) parts.add("model: " + clip(used, 80));
    } else if (m.has("model_requested") || m.has("profile") || m.has("profile_kind")) {
      String kind = m.optString("profile_kind", "");
      if ("PC".equals(kind)) parts.add("route: PC");
      else if ("CLOUD".equals(kind)) parts.add("route: cloud");
      else if ("DROIDCOMMAND".equals(kind)) parts.add("route: DroidCommand on this phone");
      String profile = oneLine(m.optString("profile"));
      if (!profile.isEmpty()) parts.add("provider: " + clip(profile, 60));
      String req = oneLine(m.optString("model_requested"));
      String rep = oneLine(m.optString("model_reported"));
      if (!req.isEmpty()) parts.add("model: " + clip(req, 80) + (!rep.isEmpty() && !rep.equals(req) ? " (server reported " + clip(rep, 80) + ")" : ""));
      else if (!rep.isEmpty()) parts.add("model: " + clip(rep, 80));
      if (m.has("in_tokens") || m.has("out_tokens"))
        parts.add("tokens in/out: " + (m.has("in_tokens") ? String.valueOf(m.optLong("in_tokens")) : "unknown") + "/" + (m.has("out_tokens") ? String.valueOf(m.optLong("out_tokens")) : "unknown"));
    }
    if (parts.isEmpty()) return "";
    StringBuilder b = new StringBuilder();
    for (String p : parts) b.append(b.length() == 0 ? "" : " · ").append(p);
    return b.toString();
  }

  /** Redacted Markdown (the default). */
  public static String markdown(Chat chat, List<Turn> turns, Map<Long, String> authors, long when, TimeZone zone) {
    return markdown(chat, turns, authors, when, zone, true);
  }

  /** Markdown export. {@code redact} false is only for an explicit owner choice; the header says which was used. */
  public static String markdown(Chat chat, List<Turn> turns, Map<Long, String> authors, long when, TimeZone zone, boolean redact) {
    SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd HH:mm zzz", Locale.ENGLISH);
    f.setTimeZone(zone == null ? TimeZone.getDefault() : zone);
    List<Turn> keep = new ArrayList<>();
    if (turns != null) for (Turn t : turns) if (exported(t)) keep.add(t);
    StringBuilder b = new StringBuilder();
    b.append("# ").append(oneLine(chat.title).isEmpty() ? "Conversation" : oneLine(chat.title)).append("\n\n");
    if (chat.team) {
      b.append("- Team chat");
      if (!chat.members.isEmpty()) {
        b.append(" · members: ");
        for (int i = 0; i < chat.members.size(); i++) b.append(i == 0 ? "" : ", ").append(oneLine(chat.members.get(i)));
      }
      b.append("\n");
    } else {
      String sym = oneLine(chat.botSymbol);
      b.append("- Bot: ").append(sym.isEmpty() ? "" : sym + " ").append(oneLine(chat.botName).isEmpty() ? "Bot" : oneLine(chat.botName)).append("\n");
    }
    b.append("- Chat: ").append(oneLine(chat.title).isEmpty() ? "Conversation" : oneLine(chat.title)).append("\n");
    b.append("- Exported: ").append(f.format(new Date(when))).append(" by VictorBots\n");
    b.append("- Messages: ").append(keep.size()).append("\n");
    b.append("- ").append(redact ? REDACTED_LABEL : UNREDACTED_LABEL).append("\n");
    if (keep.isEmpty()) b.append("\n_No messages._\n");
    boolean cut = false;
    for (Turn t : keep) {
      StringBuilder s = new StringBuilder();
      s.append("\n## ").append(roleLabel(t, chat, authors));
      if (t.created > 0) s.append(" · ").append(f.format(new Date(t.created)));
      s.append("\n\n").append(t.body.trim()).append("\n");
      String rc = "user".equals(t.role) ? "" : receipt(t.meta);
      if (!rc.isEmpty()) s.append("\n_").append(rc).append("_\n");
      if (b.length() + s.length() > MAX_CHARS) { cut = true; break; }
      b.append(s);
    }
    if (cut) b.append("\n…[export cut at the size limit]\n");
    String out = b.toString();
    return redact ? Redact.text(out) : out;
  }

  /** File name for a saved export: the existing {@code chat-<title>-<yyyyMMdd-HHmm>.md} rule. */
  public static String fileName(String chatTitle, long when, TimeZone zone) {
    return BotFolders.chatExportName(chatTitle, when, zone);
  }

  private static String oneLine(String s) {
    return s == null ? "" : s.replaceAll("[\\r\\n\\t]+", " ").trim();
  }

  private static String clip(String s, int max) {
    return s.length() <= max ? s : s.substring(0, max) + "…";
  }
}
