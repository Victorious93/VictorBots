package com.victorious.bots;

import android.graphics.Typeface;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.text.style.UnderlineSpan;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.time.ZoneId;
import org.json.JSONObject;

/**
 * Victorious Framework: More → Search chats (all chats), or "Search this conversation" from a chat menu (one chat).
 * Results show the bot or team, a one-line snippet with the match highlighted in the neon accent, and the time;
 * a tap opens that chat at the message. The search text stays in memory on this screen only: it is not saved,
 * logged or sent anywhere. NEVER RUN on a device in the session that wrote it.
 */
final class SearchScreen {
  private final Host h;
  private final Ui ui;
  private final BotApp app;
  private String query = "";
  private long scope = -1;
  private ChatSearch.Result result;

  SearchScreen(Host h) {
    this.h = h;
    this.ui = h.ui();
    this.app = h.app();
  }

  /** {@code chatId} 0 searches every chat; otherwise only that chat. */
  void render(LinearLayout body, long chatId) {
    if (chatId != scope) {
      scope = chatId;
      result = null;
    }
    JSONObject chat = chatId > 0 ? app.db.one("SELECT c.id,c.kind,c.title,b.name AS bot_name FROM chats c LEFT JOIN bots b ON b.id=c.bot WHERE c.id=?", chatId) : null;
    if (chatId > 0 && chat == null) {
      h.go("More", "search", 0);
      return;
    }
    body.addView(ui.text("SEARCH", 11, Ui.ACCENT));
    String label = chat == null ? "Search all chats." : "Search this conversation.";
    body.addView(ui.heading(label, 28));
    if (chat != null) {
      String name = chat.optString("kind").equals("team") ? chat.optString("title") + " (team)" : chat.optString("bot_name") + " · " + chat.optString("title");
      body.addView(ui.text("In: " + ShareIn.oneLine(name, 120), 13, Ui.MUTED));
      body.addView(ui.button("Search all chats instead", () -> h.go("More", "search", 0), false));
    }
    body.addView(ui.text("Finds finished messages from you and your bots. Words match from their start (\"deploy\" also finds \"deployment\"); every word must appear. Nothing you type here is saved or logged.", 12, Ui.MUTED));
    LinearLayout box = ui.card(body);
    EditText field = ui.field(box, "Words to find", query, false);
    field.setContentDescription("Words to find in your chats");
    field.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
    Runnable run = () -> {
      query = field.getText().toString();
      result = ChatSearch.search(app.db, query, chatId);
      h.refresh();
    };
    field.setOnEditorActionListener((v, action, e) -> {
      if (action != EditorInfo.IME_ACTION_SEARCH) return false;
      run.run();
      return true;
    });
    box.addView(ui.button("Search", run, true));
    if (result == null) return;
    TextView summary;
    if (result.terms.isEmpty()) summary = ui.text("Type a word of at least " + ChatSearch.MIN_TERM + " letters or numbers.", 13, Ui.WARN);
    else if (result.hits.isEmpty()) summary = ui.text("No messages found.", 13, Ui.MUTED);
    else summary = ui.text(result.hits.size() + (result.more ? "+" : "") + " message" + (result.hits.size() == 1 ? "" : "s") + " found" + (result.more ? " (newest " + ChatSearch.LIMIT + " shown; add a word to narrow it down)" : "") + ".", 13, Ui.ACCENT);
    summary.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    body.addView(summary);
    long now = System.currentTimeMillis();
    ZoneId zone = ZoneId.systemDefault();
    for (ChatSearch.Hit hit : result.hits) {
      String when = ChatSearch.when(hit.created, now, zone);
      LinearLayout card = ui.card(body);
      card.addView(ui.text(hit.where + (hit.chatKind.equals("dm") && !hit.chatTitle.isEmpty() ? " · " + hit.chatTitle : ""), 13, Ui.ACCENT));
      card.addView(ui.text(hit.who + " · " + when, 11, Ui.MUTED));
      TextView snip = ui.text("", 14, Ui.FG);
      snip.setText(highlight(hit.snippet));
      card.addView(snip);
      card.setClickable(true);
      card.setFocusable(true);
      card.setContentDescription(ChatSearch.spoken(hit, when));
      final long chat2 = hit.chatId, msg = hit.messageId;
      card.setOnClickListener(v -> ((MainActivity) h.act()).openAt(chat2, msg));
    }
  }

  private static CharSequence highlight(ChatSearch.Snippet s) {
    SpannableString out = new SpannableString(s.text);
    if (s.highlighted()) {
      out.setSpan(new ForegroundColorSpan(Ui.ACCENT), s.start, s.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
      out.setSpan(new StyleSpan(Typeface.BOLD), s.start, s.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
      out.setSpan(new UnderlineSpan(), s.start, s.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }
    return out;
  }
}
