package com.victorious.bots;

import java.util.regex.Pattern;
import org.json.JSONObject;

/** A local rehearsal. Only an explicitly approved owner reply can become private bot memory. */
public final class ReplyPractice {
  private static final String[] QUESTIONS = {
    "What are you up to today?",
    "I missed your call. Everything okay?",
    "That interview was rough. Can we talk?",
    "Still up for this weekend?",
    "Can you cover my shift? It's fine if you need to check first.",
    "Thanks for listening yesterday.",
    "I'm running ten minutes late. Should I still come?",
    "I forgot which day we picked. Was it Friday?"
  };
  private static final String PREFIX = "My texting style example (tone only, never copy facts): ";
  private static final Pattern SENSITIVE = Pattern.compile(
      "(?i)\\b(otp|pin|passcode|password|verification code|access code|api[ _-]?key|bearer)\\b|\\d{4,}|@");

  private final long bot, chat;
  private final String botUid, chatUid;
  private int index;

  public ReplyPractice(Db db, long bot, long chat) {
    this.bot = bot;
    this.chat = chat;
    JSONObject row = current(db);
    botUid = row.optString("bot_uid");
    chatUid = row.optString("chat_uid");
    if (botUid.isEmpty() || chatUid.isEmpty()) throw changed();
  }

  private static IllegalStateException changed() {
    return new IllegalStateException("Open the bot conversation again.");
  }

  private JSONObject current(Db db) {
    JSONObject row = db.one("SELECT b.uid bot_uid,c.uid chat_uid FROM chats c JOIN bots b ON b.id=c.bot "
        + "WHERE c.id=? AND c.bot=? AND c.kind='dm'", chat, bot);
    if (row == null) throw changed();
    return row;
  }

  public String question() { return QUESTIONS[index]; }

  public void next() { index = (index + 1) % QUESTIONS.length; }

  /** The switch starts off for every turn. No prompt, clipboard or chat history is read. */
  public long finish(Db db, Memory memory, String typed, boolean approved) {
    if (!approved) return 0;
    String text = typed == null ? "" : typed.trim();
    if (!StyleProfiles.acceptable(text) || SENSITIVE.matcher(text).find() || !Redact.text(text).equals(text))
      throw new IllegalArgumentException("Use 2 to 300 characters. Remove links, numbers and private details.");
    return db.tx(() -> {
      JSONObject row = current(db);
      if (!botUid.equals(row.optString("bot_uid")) || !chatUid.equals(row.optString("chat_uid"))) throw changed();
      long id = memory.add("bot", bot, "", PREFIX + text, "owner", "active", chat, 0, "Reply practice");
      Memory.Item item = memory.get(id);
      if (item == null || !"active".equals(item.status) || !"owner".equals(item.origin))
        throw new IllegalStateException("A similar memory already exists. Review it in Memory for this bot.");
      return id;
    });
  }
}
