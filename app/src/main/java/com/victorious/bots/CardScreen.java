package com.victorious.bots;

import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;

/**
 * Victorious Framework: More → Import a character card (also from the Bots screen and Bot packs). The owner picks one
 * .json or .png file (read once through the system picker, no lasting access) or pastes card JSON. {@link CharacterCard}
 * parses and maps it; this screen shows every field and creates the bot only when the owner taps Create. Nothing in
 * the card is executed or logged. NEVER RUN on a device in the session that wrote it.
 */
final class CardScreen {
  private final Host h;
  private final Ui ui;
  private final BotApp app;
  private CharacterCard.Card card;
  private CharacterCard.BotDraft draft;
  private byte[] png;
  private Bitmap previewBmp;
  private boolean useAvatar, creating, useLore = true;
  private String error = "", pasted = "";

  CardScreen(Host h) {
    this.h = h;
    this.ui = h.ui();
    this.app = h.app();
  }

  /** The system file picker: JSON, PNG or plain text. Read once; no persistable permission is taken. */
  static Intent picker() {
    return new Intent(Intent.ACTION_OPEN_DOCUMENT)
        .addCategory(Intent.CATEGORY_OPENABLE)
        .setType("*/*")
        .putExtra(Intent.EXTRA_MIME_TYPES, new String[] {"application/json", "image/png", "text/plain", "application/octet-stream"});
  }

  /** A picked card file, parsed and mapped, with the small preview of its image already decoded. */
  static final class Read {
    final CharacterCard.Card card;
    final CharacterCard.BotDraft draft;
    final byte[] png;
    final Bitmap preview;
    final String error;

    private Read(CharacterCard.Card card, CharacterCard.BotDraft draft, byte[] png, Bitmap preview, String error) {
      this.card = card;
      this.draft = draft;
      this.png = png;
      this.preview = preview;
      this.error = error;
    }
  }

  /**
   * Parses the chosen file's bytes (at most {@link CharacterCard#MAX_FILE}) and decodes the image preview. MainActivity
   * runs this off the UI thread, so a large PNG never stalls the screen; nothing here saves anything.
   */
  static Read read(byte[] bytes) {
    try {
      CharacterCard.Card c = CharacterCard.fromFile(bytes);
      CharacterCard.BotDraft d = CharacterCard.toBot(c);
      byte[] p = CharacterCard.isPng(bytes) ? bytes : null;
      return new Read(c, d, p, p == null ? null : preview(p), "");
    } catch (CharacterCard.CardException e) {
      return new Read(null, null, null, null, e.getMessage());
    }
  }

  /** Called on the UI thread with what {@link #read} found. */
  void onFile(Read r) {
    reset();
    card = r.card;
    draft = r.draft;
    png = r.png;
    previewBmp = r.preview;
    error = r.error;
  }

  void onReadFailed(String why) {
    reset();
    error = why == null || why.isEmpty() ? "The file could not be read." : why;
  }

  private void reset() {
    card = null;
    draft = null;
    png = null;
    previewBmp = null;
    useAvatar = false;
    useLore = true;
    error = "";
  }

  void render(LinearLayout body) {
    if (draft != null) {
      review(body);
      return;
    }
    body.addView(ui.text("CHARACTER CARD", 11, Ui.ACCENT));
    body.addView(ui.heading("Import a character card.", 28));
    body.addView(ui.text("Character Card V1, V2 and simple V3 cards, as a .json file, a .png with the card inside, or pasted JSON. You see every field before anything is saved. Cards are text only: nothing in them is run, and lorebooks, extra assets and app extensions are left out.", 13, Ui.MUTED));
    if (!error.isEmpty()) {
      TextView e = ui.text(error, 13, Ui.WARN);
      e.setAccessibilityLiveRegion(android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE);
      body.addView(e);
    }
    LinearLayout file = ui.card(body);
    file.addView(ui.heading("From a file", 17));
    file.addView(ui.text("Up to 8 MB. VictorBots reads the file once and keeps no access to it.", 12, Ui.MUTED));
    file.addView(ui.button("Choose a .json or .png file…", () -> {
      try {
        h.startForResult(picker(), MainActivity.CARD);
      } catch (android.content.ActivityNotFoundException e) {
        ui.info("No file picker", "This phone has no system file picker. Paste the card JSON instead.");
      }
    }, true));
    LinearLayout paste = ui.card(body);
    paste.addView(ui.heading("Paste card JSON", 17));
    EditText field = ui.field(paste, "Card JSON", pasted, true);
    field.setContentDescription("Card JSON to import");
    paste.addView(ui.button("Review pasted card", () -> {
      pasted = field.getText().toString();
      reset();
      try {
        card = CharacterCard.fromJson(pasted);
        draft = CharacterCard.toBot(card);
      } catch (CharacterCard.CardException e) {
        error = e.getMessage();
      }
      h.refresh();
    }, false));
  }

  private void review(LinearLayout body) {
    body.addView(ui.text("REVIEW CHARACTER CARD", 11, Ui.ACCENT));
    body.addView(ui.heading("Read this before creating the bot.", 28));
    body.addView(ui.text("Nothing is saved until you tap Create this bot. It becomes an ordinary bot that you can edit or delete like any other.", 12, Ui.MUTED));
    if (draft.instructionsCut) body.addView(ui.text("The instructions were cut to fit the " + Rules.MAX_INSTRUCTIONS + "-character limit. The cut is marked at the end.", 13, Ui.WARN));
    if (png != null) {
      LinearLayout av = ui.card(body);
      av.addView(ui.text("AVATAR", 11, Ui.ACCENT));
      Bitmap bmp = previewBmp;
      if (bmp != null) {
        ImageView iv = new ImageView(h.act());
        iv.setImageBitmap(bmp);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        iv.setBackground(ui.bg(Ui.SURFACE_HI, 14, Ui.ACCENT));
        iv.setClipToOutline(true);
        iv.setContentDescription("Card image for " + draft.name);
        av.addView(iv, new LinearLayout.LayoutParams(ui.dp(96), ui.dp(96)));
        Switch sw = ui.toggle(av, "Use this image as the bot's avatar (shrunk to 512 pixels; avatars are never exported)", useAvatar);
        sw.setOnCheckedChangeListener((b, on) -> useAvatar = on);
      } else {
        av.addView(ui.text("The image itself could not be shown, so it cannot be used as the avatar. The bot gets the default symbol.", 12, Ui.MUTED));
      }
    }
    if (!card.lore.isEmpty()) {
      Switch ls = ui.toggle(body, "Add the lorebook's " + card.lore.size() + " fact" + (card.lore.size() == 1 ? "" : "s") + " to this bot's memory as suggestions (each waits for your Accept)", useLore);
      ls.setOnCheckedChangeListener((b, on) -> useLore = on);
    }
    LinearLayout c = ui.card(body);
    TextView t = ui.text(CharacterCard.review(card, draft), 13, Ui.FG);
    t.setTextIsSelectable(true);
    c.addView(t);
    body.addView(ui.button(creating ? "Creating…" : "Create this bot", this::create, true));
    body.addView(ui.button("Cancel", () -> { reset(); h.refresh(); }, false));
  }

  private static Bitmap preview(byte[] bytes) {
    BitmapFactory.Options o = new BitmapFactory.Options();
    o.inJustDecodeBounds = true;
    BitmapFactory.decodeByteArray(bytes, 0, bytes.length, o);
    if (o.outWidth <= 0 || o.outHeight <= 0) return null;
    o.inJustDecodeBounds = false;
    o.inSampleSize = 1;
    while (Math.max(o.outWidth, o.outHeight) / o.inSampleSize > 256) o.inSampleSize *= 2;
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.length, o);
  }

  /**
   * The only place a card becomes a bot: after the owner's tap, through the normal bot save. The save and the avatar's
   * decode and re-encode run off the UI thread; a second tap while it works does nothing.
   */
  private void create() {
    if (creating || draft == null) return;
    creating = true;
    CharacterCard.BotDraft d = draft;
    byte[] image = useAvatar ? png : null;
    final boolean lore = useLore && card != null && !card.lore.isEmpty();
    final List<String> lorebook = card == null ? new ArrayList<String>() : new ArrayList<>(card.lore);
    MainActivity m = (MainActivity) h.act();
    h.refresh();
    m.offMain("Creating the bot…", () -> {
      long id = app.store.saveBot(0, CharacterCard.uniqueName(app.db, d.name), d.description, d.instructions, d.symbol);
      OutsideContent.markBot(app.db, id, OutsideContent.CARD); // imported instructions are outside content for this bot's chats
      if (lore) for (String fact : lorebook) app.memory.add("bot", id, "", fact, CharacterCard.LORE_ORIGIN, "suggested", 0, 0, CharacterCard.LORE_SOURCE); // inert until accepted
      if (image != null) {
        try {
          m.saveAvatarBytes(image, id);
        } catch (Exception | OutOfMemoryError e) {
          return " The image could not be used as its avatar, so it has the default symbol.";
        }
      }
      return "";
    }, note -> {
      creating = false;
      reset();
      pasted = "";
      h.go("Bots", "", 0);
      ui.info("Bot created", "\u201c" + d.name + "\u201d is in your bots list." + note);
    }, e -> {
      creating = false;
      h.error(e);
    });
  }
}
