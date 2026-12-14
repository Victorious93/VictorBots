package com.victorious.bots;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import java.util.List;
import org.json.JSONObject;

/**
 * Victorious Framework: the one small door for "share text to a bot" (the system Share sheet, text/plain only) and
 * "Ask a bot" (the text-selection menu). It is exported only for those two intent filters, is kept out of Recents and
 * the back stack, and shows no other screen: it parses the text with {@link ShareIn}, shows a bot picker, and hands
 * the draft to {@link ShareInbox}. The chat then opens through MainActivity with an intent that carries no text.
 *
 * <p>Nothing is sent: the draft lands in the composer and the owner reviews it and taps Send. Nothing is written back
 * to the app the text came from (a text selection gets no result, so even an editable field is left alone). No text,
 * images, files or URIs other than the plain text are read, and none of the shared text is logged. NEVER RUN on a
 * device in the session that wrote it.
 */
public final class ShareActivity extends Activity {
  private BotApp app;
  private Ui ui;
  private ShareIn.Shared shared;
  private ShareIn.Format format = ShareIn.Format.AS_IS;
  private LinearLayout page;

  @Override
  protected void onCreate(Bundle state) {
    super.onCreate(state);
    setResult(RESULT_CANCELED); // a text selection is never replaced: no result text is ever returned
    app = (BotApp) getApplication();
    ui = new Ui(this);
    shared = read(getIntent());
    if (shared.status == ShareIn.Status.UNSUPPORTED) {
      ui.toast("VictorBots can only take plain text here.");
      finish();
      return;
    }
    render();
  }

  /** Maps the intent to the pure parser. Only the plain-text extras are read. */
  static ShareIn.Shared read(Intent in) {
    if (in == null) return ShareIn.parse(ShareIn.Source.OTHER, null, null, null);
    String action = in.getAction();
    ShareIn.Source source = Intent.ACTION_SEND.equals(action) ? ShareIn.Source.SEND : Intent.ACTION_PROCESS_TEXT.equals(action) ? ShareIn.Source.PROCESS_TEXT : ShareIn.Source.OTHER;
    CharSequence text = null, subject = null;
    try {
      if (source == ShareIn.Source.SEND) {
        text = in.getCharSequenceExtra(Intent.EXTRA_TEXT);
        subject = in.getCharSequenceExtra(Intent.EXTRA_SUBJECT);
      } else if (source == ShareIn.Source.PROCESS_TEXT) {
        text = in.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT);
      }
    } catch (RuntimeException e) {
      text = null; // a malformed extra reads as "nothing shared"
    }
    return ShareIn.parse(source, in.getType(), text, subject);
  }

  private void render() {
    page = ui.column();
    page.setBackgroundColor(Ui.BG);
    page.setOnApplyWindowInsetsListener((v, insets) -> {
      int top, bottom;
      if (android.os.Build.VERSION.SDK_INT >= 30) {
        android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.ime());
        top = bars.top;
        bottom = bars.bottom;
      } else {
        top = insets.getSystemWindowInsetTop();
        bottom = insets.getSystemWindowInsetBottom();
      }
      v.setPadding(ui.dp(20), top + ui.dp(10), ui.dp(20), bottom + ui.dp(8));
      return insets;
    });
    setContentView(page);
    page.requestApplyInsets();
    LinearLayout body = ui.column();
    page.addView(ui.scroll(body), new LinearLayout.LayoutParams(-1, 0, 1));
    body.addView(ui.text("ASK A BOT", 11, Ui.ACCENT));
    body.addView(ui.heading("Which bot should see this?", 24));
    body.addView(ui.text("Your text opens in that bot's chat as a draft. Nothing is sent until you review it and tap Send, and nothing is written back to the app you came from.", 12, Ui.MUTED));
    if (shared.status == ShareIn.Status.EMPTY) {
      body.addView(ui.text("There was no text to ask about.", 14, Ui.WARN));
      body.addView(ui.button("Close", this::finish, false));
      return;
    }
    ShareIn.Draft draft = ShareIn.compose(shared, format);
    LinearLayout card = ui.card(body);
    card.addView(ui.text("DRAFT PREVIEW", 10, Ui.ACCENT));
    TextView preview = ui.text(ShareIn.preview(draft.text), 13, Ui.FG);
    preview.setContentDescription("Draft preview: " + ShareIn.preview(draft.text));
    card.addView(preview);
    card.addView(ui.text(draft.text.length() + " characters", 11, Ui.MUTED));
    if (draft.cut) {
      TextView cut = ui.text("The shared text is longer than one message can hold, so the draft ends with a notice where it was cut.", 12, Ui.WARN);
      cut.setAccessibilityLiveRegion(android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE);
      card.addView(cut);
    }
    Switch quote = ui.toggle(card, "Quote the text" + (shared.subject.isEmpty() ? "" : " and add the subject"), format == ShareIn.Format.QUOTED);
    quote.setOnCheckedChangeListener((b, on) -> {
      format = on ? ShareIn.Format.QUOTED : ShareIn.Format.AS_IS;
      render();
    });

    List<JSONObject> bots = app.db.rows("SELECT id,name,description,avatar FROM bots ORDER BY id");
    if (ShareIn.pickerMode(bots.size()) == ShareIn.PickerMode.NO_BOTS) {
      LinearLayout none = ui.card(body);
      none.addView(ui.heading("You have no bots yet", 18));
      none.addView(ui.text("Add the four starter bots (Chief of Staff, Android Engineer, QA Auditor and Knowledge Keeper), or open VictorBots and create your own. Creating one there does not keep this text, so share it again afterwards.", 12, Ui.MUTED));
      none.addView(ui.button("Add the four starter bots", () -> {
        Seeds.bots(app.db);
        render();
      }, true));
      none.addView(ui.button("Open VictorBots to create a bot", () -> {
        startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        finish();
      }, false));
    } else {
      for (JSONObject b : bots) {
        final long id = b.optLong("id");
        final String name = b.optString("name");
        LinearLayout c = ui.card(body);
        c.addView(ui.heading(b.optString("avatar", "✦") + "  " + name, 17));
        String desc = b.optString("description");
        if (!desc.isEmpty()) c.addView(ui.text(desc, 12, Ui.MUTED));
        Button pick = ui.button("Ask " + name, () -> choose(id, draft.text), true);
        pick.setContentDescription("Ask " + name + ": opens its chat with the shared text as an unsent draft");
        c.addView(pick);
      }
    }
    body.addView(ui.button("Cancel", this::finish, false));
  }

  /** Hands the draft to the chat screen. Nothing is sent and the opening intent carries no text. */
  private void choose(long botId, String draftText) {
    ShareInbox.put(botId, draftText, System.currentTimeMillis());
    Intent open = new Intent(this, MainActivity.class).setAction(ShareIn.OPEN_ACTION).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
    startActivity(open);
    finish();
  }

}
