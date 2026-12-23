package com.victorious.bots;

import java.util.*;
import org.json.JSONObject;

/**
 * Builds the exact request for one bot: its instructions, owner-approved memory, the (labelled)
 * conversation summary, whole recent turns that fit the token budget, and the current message.
 * Other bots' messages and attachments are quoted as untrusted data.
 */
public final class PromptBuilder {
  public static final class Built {
    public Rules.Plan plan;
    public List<Memory.Item> memory = new ArrayList<>();
    public boolean summaryUsed;
  }

  public static final class Attachment {
    public String name, text;
    public List<String> images = new ArrayList<>();
    public boolean truncated;
  }

  private final Db db;
  private final Memory mem;
  private ChatImages.Files imageFiles;

  public PromptBuilder(Db db, Memory mem) {
    this.db = db;
    this.mem = mem;
  }

  /** Lets earlier images of this chat go to the model again (only on a profile with image input on). */
  public PromptBuilder withImages(ChatImages.Files files) {
    this.imageFiles = files;
    return this;
  }

  public Built build(JSONObject bot, JSONObject chat, Profile profile, String input, List<Attachment> files, String extraSystem) {
    return build(bot, chat, profile, input, files, extraSystem, null);
  }

  /** @param exclude message ids that are about to be replaced (regenerate / edit) and must not appear as history */
  public Built build(JSONObject bot, JSONObject chat, Profile profile, String input, List<Attachment> files, String extraSystem, java.util.Collection<Long> exclude) {
    long botId = bot.optLong("id");
    double cpt = profile == null ? 3.0 : profile.charsPerToken();
    String basis = profile == null ? "assumed" : profile.budgetBasis() + "; " + profile.tokenBasis();
    int window = profile == null ? 4096 : profile.budgetTokens();
    int reserve = Math.max(256, Math.min(window / 4, 2048));
    Built b = new Built();
    b.memory = mem.retrieve(botId, bot.optString("project"), input, mem.budgetTokens(), cpt);
    // Prompt variables: only the bot's own instructions, never memory, summaries or attachments.
    String model = bot.optString("model");
    if (model.trim().isEmpty() && profile != null) model = profile.model;
    StringBuilder system = new StringBuilder(PromptVars.expand(bot.optString("instructions"), bot.optString("name"), model));
    system.append(Memory.block(b.memory));
    String summary = chat == null ? "" : chat.optString("summary");
    if (!summary.isEmpty()) {
      system.append("\n\n").append(Untrusted.wrap("model-generated summary of earlier turns in this conversation (may be inaccurate)", summary));
      b.summaryUsed = true;
    }
    if (extraSystem != null && !extraSystem.isEmpty()) system.append("\n\n").append(extraSystem);

    StringBuilder user = new StringBuilder(input);
    List<String> images = new ArrayList<>();
    if (files != null)
      for (Attachment f : files) {
        if (f.text != null && !f.text.isEmpty())
          user.append("\n\n").append(Untrusted.wrap("attached file " + f.name + (f.truncated ? " (shortened)" : ""), f.text));
        images.addAll(f.images);
      }

    List<Rules.Turn> history = new ArrayList<>();
    if (chat != null) {
      boolean team = chat.optString("kind").equals("team");
      List<JSONObject> rows = db.rows("SELECT id,role,body,author FROM messages WHERE chat=? AND status='done'" + ChatHistory.notIn(exclude) + " ORDER BY id", chat.optLong("id"));
      // Earlier images: only the newest few, only where the profile takes images and the files are still there.
      int imageRoom = imageFiles != null && profile != null && profile.images() ? ChatImages.MAX_HISTORY_IMAGES : 0;
      List<Rules.Turn> reversed = new ArrayList<>();
      for (int k = rows.size() - 1; k >= 0; k--) {
        JSONObject m = rows.get(k);
        long author = m.optLong("author");
        String body = m.optString("body");
        if (team && author != 0 && author != botId) {
          JSONObject other = db.one("SELECT name FROM bots WHERE id=?", author);
          reversed.add(new Rules.Turn("user", Untrusted.wrap("peer message from the bot " + (other == null ? "?" : other.optString("name")), body)));
        } else if (team && author == botId) reversed.add(new Rules.Turn("assistant", body));
        else if ("user".equals(m.optString("role"))) {
          // The owner's own message: what was attached to it comes along, as it did when it was sent.
          StringBuilder content = new StringBuilder(body);
          List<String> imgs = new ArrayList<>();
          for (JSONObject a : db.rows("SELECT name,kind,body,truncated,path FROM attachments WHERE message=? ORDER BY id", m.optLong("id"))) {
            String name = a.optString("name");
            if ("text".equals(a.optString("kind")) && !a.optString("body").isEmpty())
              content.append("\n\n").append(Untrusted.wrap("attached file " + name + (a.optInt("truncated") == 1 ? " (shortened)" : ""), a.optString("body")));
            else if ("image".equals(a.optString("kind"))) {
              String uri = imgs.size() < imageRoom ? ChatImages.dataUri(imageFiles, a.optString("path")) : null;
              if (uri != null) {
                imgs.add(uri);
                content.append("\n\n[Image “").append(name).append("” attached to this message]");
              } else content.append("\n\n[An image “").append(name).append("” was attached to this message; it is not included now]");
            }
          }
          imageRoom -= imgs.size();
          reversed.add(new Rules.Turn("user", content.toString(), imgs));
        } else reversed.add(new Rules.Turn(m.optString("role"), body));
      }
      for (int k = reversed.size() - 1; k >= 0; k--) history.add(reversed.get(k));
    }
    b.plan = Rules.plan(history, system.toString(), user.toString(), window, reserve, cpt, basis);
    if (!images.isEmpty()) {
      List<Rules.Turn> t = b.plan.turns;
      Rules.Turn last = t.get(t.size() - 1);
      t.set(t.size() - 1, new Rules.Turn(last.role, last.content, images));
    }
    return b;
  }
}
