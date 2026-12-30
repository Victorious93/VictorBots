package com.victorious.bots;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentValues;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.*;
import java.io.*;
import java.util.*;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

public final class MainActivity extends Activity implements Host {
  static final int DCA = 40, EXPORT = 41, IMAGE = 42, ATTACH = 43, IMPORT = 44, DCA_EXEC = 45, SAVE_ARTIFACT = 46, BOT_FOLDER = 47, DCA_MODELS = 48, VOICE = 49, DCA_TEST = 50, CARD = 51, DCA_COMPARE = 52;
  private BotApp app;
  private Ui ui;
  private SharedPreferences prefs;
  private LinearLayout page, body;
  /** Where chat() and the team chat draw: the page, or the right pane on a wide screen. */
  private LinearLayout chatHost;
  private boolean split = false;
  private EditText composer;
  private long botId = 0, chatId = 0, imageBot = 0, subId = 0, dcaCompareBot = 0;
  private String dcaCompareAsked = "";
  private String tab = "Bots", sub = "", draft = "";
  private boolean foreground = false;
  /** Set by quick-ask: focus the composer (and show the keyboard) the next time the chat is drawn. */
  private boolean focusComposer = false;
  /** Id of the user message being edited (0 = none). Sending replaces it and the replies after it. */
  private long editUserId = 0;
  private MarkdownView markdown;
  private final VoiceIO voice = new VoiceIO();
  /** True while the recognizer was opened from a team chat, so its text goes to the team message box. */
  private boolean dictationForTeam = false;
  private final List<PromptBuilder.Attachment> pending = new ArrayList<>();
  /** A message to scroll to once when the direct chat is drawn next (chat search); 0 = none. Never saved. */
  private long focusMessage;
  private final List<Attachments.Result> pendingMeta = new ArrayList<>();
  private ProvidersScreen providers;
  private TeamScreen teamScreen;
  private JobsScreen jobsScreen;
  private MoreScreens more;
  private ConnectScreen connect;
  private byte[] artifactToSave;
  /** The open bot editor (if any) and a snapshot of its unsaved fields; null when no editor is showing. */
  private AlertDialog editorDialog;
  private java.util.function.Supplier<EditorDraft> editorSource;
  private EditorDraft restoreEditor;

  @Override
  public void onCreate(Bundle state) {
    super.onCreate(state);
    app = (BotApp) getApplication();
    ui = new Ui(this);
    prefs = getSharedPreferences("settings", 0);
    providers = new ProvidersScreen(this);
    teamScreen = new TeamScreen(this);
    jobsScreen = new JobsScreen(this);
    more = new MoreScreens(this);
    connect = new ConnectScreen(this);
    markdown = new MarkdownView(ui);
    if (state != null) {
      editUserId = state.getLong("editUser");
      botId = state.getLong("bot");
      chatId = state.getLong("chat");
      tab = state.getString("tab", "Bots");
      sub = state.getString("sub", "");
      subId = state.getLong("subId");
      draft = state.getString("draft", "");
      imageBot = state.getLong("imageBot");
      restoreEditor = EditorDraft.fromJson(state.getString("editorDraft"));
    } else {
      handleIncoming(getIntent());
    }
    render();
    if (restoreEditor != null) {
      EditorDraft d = restoreEditor;
      restoreEditor = null;
      reopenEditor(d.bot, d);
    }
  }

  @Override
  protected void onNewIntent(Intent intent) {
    super.onNewIntent(intent);
    handleIncoming(intent);
  }

  private void handleIncoming(Intent in) {
    handleQuickAsk(in);
    handleRoutineOpen(in);
    handleShareOpen(in);
    handleSignInReturn(in);
  }

  /**
   * The browser coming back from an MCP server's OAuth sign-in. Only the address is taken; McpAuth checks it against
   * the sign-in started here (one-time state, 10 minutes), so another app sending this intent achieves nothing.
   */
  private void handleSignInReturn(Intent in) {
    if (in == null || !Intent.ACTION_VIEW.equals(in.getAction()) || in.getData() == null) return;
    String uri = in.getDataString();
    setIntent(new Intent());
    if (!McpAuth.isReturn(uri)) return;
    more.mcpSignInReturned(uri);
  }

  /**
   * Opens the bot chosen on the share screen with the shared text as an UNSENT draft. The intent carries no text and no bot
   * id: both come from {@link ShareInbox} (this process only, one item, two minutes), so another app cannot use this
   * action to put text in a composer. Never sends.
   */
  private void handleShareOpen(Intent in) {
    if (in == null || !ShareIn.OPEN_ACTION.equals(in.getAction())) return;
    setIntent(new Intent());
    ShareInbox.Item item = ShareInbox.take(System.currentTimeMillis());
    if (item == null) return;
    if (app.db.one("SELECT id FROM bots WHERE id=?", item.bot) == null) {
      ui.info("Bot not found", "That bot no longer exists. Share the text again.");
      return;
    }
    leaveConversation();
    List<JSONObject> chats = app.db.rows("SELECT id FROM chats WHERE bot=? AND kind='dm' ORDER BY id DESC LIMIT 1", item.bot);
    long latest = chats.isEmpty() ? 0 : chats.get(0).optLong("id");
    JSONObject n = latest == 0 ? null : app.db.one("SELECT COUNT(*) AS n FROM messages WHERE chat=?", latest);
    botId = item.bot;
    chatId = QuickAsk.reuseChat(latest, n == null ? 0 : n.optInt("n")) ? latest : app.store.newChat(item.bot);
    tab = "Bots";
    sub = "";
    subId = 0;
    editUserId = 0;
    pending.clear();
    pendingMeta.clear();
    draft = ShareIn.mergeDraft(storedDraft(chatId), item.draft);
    storeDraft(chatId, draft);
    OutsideContent.sharedDraftPlaced(app.kv, chatId); // outside content once it is sent
    focusComposer = true;
    render();
  }

  /** Opens the routine summary from a completion notice. Navigation only. */
  private void handleRoutineOpen(Intent in) {
    if (in == null || !RoutineNotice.isOpen(in.getAction())) return;
    setIntent(new Intent());
    String uid = in.getStringExtra(RoutineNotice.EXTRA_UID);
    if (uid == null || uid.isEmpty()) {
      go("More", "routines", 0);
      return;
    }
    org.json.JSONObject r = app.db.one("SELECT id FROM routines WHERE uid=?", uid);
    if (r == null) {
      go("More", "routines", 0);
      ui.info("Routine no longer exists", "That routine was deleted.");
      return;
    }
    go("More", "routines", r.optLong("id"));
  }

  // ---- Quick-ask (widget, launcher shortcut and Quick Settings tile). Navigation only: nothing is sent from here. ----
  private void handleQuickAsk(Intent in) {
    if (in == null || !QuickAsk.isQuickAsk(in.getAction())) return;
    setIntent(new Intent());
    List<QuickAsk.Bot> bots = new ArrayList<>();
    for (JSONObject b : app.db.rows("SELECT id,name FROM bots ORDER BY id")) bots.add(new QuickAsk.Bot(b.optLong("id"), b.optString("name")));
    QuickAsk.Target t = QuickAsk.resolve(prefs.getLong(QuickAsk.PREF_BOT, 0), prefs.getString(QuickAsk.PREF_NAME, ""), bots, in.getBooleanExtra(QuickAsk.EXTRA_CHOOSE, false));
    switch (t.kind) {
      case NO_BOTS:
        go("Bots", "", 0);
        ui.info("No bots yet", "Create a bot first, then use Ask… from the widget, shortcut or Quick Settings tile.");
        break;
      case OPEN:
        quickOpen(t.bot, bots);
        break;
      default:
        String[] names = new String[bots.size()];
        for (int i = 0; i < names.length; i++) names[i] = QuickAsk.widgetLabel(bots.get(i).name);
        ui.choose("Ask which bot?", names, which -> {
          quickOpen(bots.get(which).id, bots);
          focusComposer = false;
        });
    }
  }

  private void quickOpen(long id, List<QuickAsk.Bot> bots) {
    String name = "";
    for (QuickAsk.Bot b : bots) if (b.id == id) name = b.name;
    prefs.edit().putLong(QuickAsk.PREF_BOT, id).putString(QuickAsk.PREF_NAME, name).apply();
    AskWidget.refresh(this);
    focusComposer = true;
    if (botId == id && chatId != 0) {
      render();
      return;
    }
    leaveConversation();
    List<JSONObject> chats = app.db.rows("SELECT id FROM chats WHERE bot=? AND kind='dm' ORDER BY id DESC LIMIT 1", id);
    long latest = chats.isEmpty() ? 0 : chats.get(0).optLong("id");
    JSONObject n = latest == 0 ? null : app.db.one("SELECT COUNT(*) AS n FROM messages WHERE chat=?", latest);
    botId = id;
    chatId = QuickAsk.reuseChat(latest, n == null ? 0 : n.optInt("n")) ? latest : app.store.newChat(id);
    tab = "Bots";
    sub = "";
    subId = 0;
    editUserId = 0;
    draft = "";
    restoreDirectDraft();
    pending.clear();
    pendingMeta.clear();
    render();
  }

  @Override
  protected void onResume() {
    super.onResume();
    foreground = true;
    app.toolPrompt = this::showToolPrompt;
    app.changed = () -> {
      if (foreground) {
        captureDraft();
        render();
      }
    };
    render();
    focusComposer = false; // quick-ask focus applies to the draws of this launch only
  }

  @Override
  protected void onPause() {
    captureDraft();
    saveOpenDraft(); // leaving the app keeps unsent composer text for this conversation
    voice.stop();
    foreground = false;
    app.toolPrompt = null;
    app.changed = null;
    super.onPause();
  }

  @Override
  protected void onDestroy() {
    voice.release();
    super.onDestroy();
  }

  @Override
  protected void onSaveInstanceState(Bundle b) {
    captureDraft();
    b.putLong("bot", botId);
    b.putLong("chat", chatId);
    b.putString("tab", tab);
    b.putString("sub", sub);
    b.putLong("subId", subId);
    b.putString("draft", draft);
    b.putLong("imageBot", imageBot);
    b.putLong("editUser", editUserId);
    EditorDraft open = editorSource == null ? null : editorSource.get();
    if (open != null) b.putString("editorDraft", open.toJson());
    super.onSaveInstanceState(b);
  }

  @Override
  public void onBackPressed() {
    if (botId != 0 || chatId != 0) {
      leaveConversation();
      botId = chatId = 0;
      editUserId = 0;
      draft = "";
      pending.clear();
      pendingMeta.clear();
      render();
    } else if (!sub.isEmpty()) {
      sub = "";
      subId = 0;
      render();
    } else super.onBackPressed();
  }

  // ---- Host ----
  @Override public Activity act() { return this; }
  @Override public BotApp app() { return app; }
  @Override public Ui ui() { return ui; }
  @Override public void refresh() { captureDraft(); render(); }
  @Override public void startForResult(Intent i, int r) { startActivityForResult(i, r); }

  @Override
  public void error(Exception e) {
    if (e instanceof android.content.pm.PackageManager.NameNotFoundException) e = new IllegalStateException("Install DroidCommand AI on this device, or use a provider profile.");
    ui.info("Could not continue", e.getMessage() == null ? "The operation failed. No success has been recorded." : e.getMessage());
  }

  @Override
  public void go(String t, String s, long id) {
    leaveConversation();
    tab = t;
    sub = s;
    subId = id;
    botId = chatId = 0;
    render();
  }

  private void captureDraft() {
    if (composer != null) draft = composer.getText().toString();
    teamScreen.captureDraft();
  }

  // ---- Unsent composer text kept per conversation (ChatDrafts, private settings file) ----
  String storedDraft(long chat) {
    return chat == 0 ? "" : ChatDrafts.get(prefs.getString(ChatDrafts.PREF, ""), chat);
  }

  void storeDraft(long chat, String text) {
    if (chat == 0) return;
    prefs.edit().putString(ChatDrafts.PREF, ChatDrafts.put(prefs.getString(ChatDrafts.PREF, ""), chat, text)).commit();
    OutsideContent.draftChanged(app.kv, chat, text);
  }

  void dropStoredDrafts(List<Long> chats) {
    if (chats == null || chats.isEmpty()) return;
    prefs.edit().putString(ChatDrafts.PREF, ChatDrafts.removeAll(prefs.getString(ChatDrafts.PREF, ""), chats)).commit();
  }

  /**
   * Call before leaving the open direct or team conversation. Captures the composer and stores its text for that
   * conversation, unless the composer holds an in-progress edit (the text from before the edit was stored when the
   * edit started). Then clears the in-memory drafts so they cannot appear in another conversation.
   */
  void leaveConversation() {
    captureDraft();
    if (botId != 0 && chatId != 0) {
      if (editUserId == 0) storeDraft(chatId, draft);
      draft = "";
      editUserId = 0;
    } else if (chatId != 0) {
      teamScreen.leave(chatId, this);
    }
  }

  /** On pause: keeps the open conversation's unsent text without leaving it. An in-progress edit is not stored. */
  private void saveOpenDraft() {
    if (botId != 0 && chatId != 0) {
      if (editUserId == 0) storeDraft(chatId, draft);
    } else if (chatId != 0) {
      teamScreen.saveIfNotEditing(chatId, this);
    }
  }

  /** When a direct conversation is opened with an empty composer, brings back its stored unsent text. */
  private void restoreDirectDraft() {
    if (draft.isEmpty() && editUserId == 0) draft = storedDraft(chatId);
  }

  /**
   * After a direct message was actually recorded as sent: a normal send forgets the stored draft; a sent edit brings
   * back the unsent text that was typed before the edit. A retry/regenerate leaves both alone.
   */
  private String afterSend(boolean replacement, boolean wasEdit) {
    if (!replacement) {
      storeDraft(chatId, "");
      return "";
    }
    return wasEdit ? storedDraft(chatId) : "";
  }

  /**
   * Opens the chat that holds {@code messageId} (from chat search) and scrolls to that message once. A team chat
   * opens in the team screen. If the chat is gone, says so.
   */
  void openAt(long chat, long messageId) {
    JSONObject c = app.db.one("SELECT id,bot,kind FROM chats WHERE id=?", chat);
    if (c == null) {
      ui.info("Not found", "That conversation was deleted.");
      return;
    }
    if (c.optString("kind").equals("team")) {
      teamScreen.focus(messageId);
      openTeam(chat);
      return;
    }
    leaveConversation();
    botId = c.optLong("bot");
    chatId = chat;
    editUserId = 0;
    draft = "";
    restoreDirectDraft();
    pending.clear();
    pendingMeta.clear();
    focusMessage = messageId;
    render();
  }

  void openTeam(long id) {
    leaveConversation();
    botId = 0;
    chatId = id;
    teamScreen.enter(id);
    render();
  }

  void closeChats() {
    leaveConversation();
    botId = chatId = 0;
    tab = "Teams";
    render();
  }

  void requestJobCancel(Jobs.Job j) {
    jobsScreen.requestCancel(j);
  }

  void reviewProposal(JobProposals.Proposal p, long bot, long chat, long msg) {
    jobsScreen.reviewProposal(p, bot, chat, msg);
  }

  void newJobFromTask(String title, String body) {
    jobsScreen.newJob(0, 0, 0, title);
  }

  private void render() {
    composer = null;
    int sideDp = LayoutMetrics.sidePaddingDp(ui.widthDp());
    if (LayoutMetrics.twoPane(ui.widthDp()) && (botId != 0 || chatId != 0 || tab.equals("Bots") || tab.equals("Teams"))) sideDp = LayoutMetrics.BASE_SIDE_DP;
    final int sidePadDp = sideDp;
    page = ui.column();
    page.setBackgroundColor(Ui.BG);
    page.setPadding(ui.dp(sidePadDp), 0, ui.dp(sidePadDp), 0);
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
      v.setPadding(ui.dp(sidePadDp), top + ui.dp(10), ui.dp(sidePadDp), bottom + ui.dp(8));
      return insets;
    });
    setContentView(page);
    page.requestApplyInsets();
    chatHost = page;
    split = false;
    try {
      int widthDp = ui.widthDp();
      boolean direct = botId != 0;
      boolean team = !direct && chatId != 0;
      boolean hub = direct || team || tab.equals("Bots") || tab.equals("Teams");
      if (LayoutMetrics.twoPane(widthDp) && hub) {
        // Tablet / wide window: list on the left, the open chat (or a hint) on the right.
        split = true;
        LinearLayout panes = ui.row();
        panes.setGravity(Gravity.TOP);
        LinearLayout left = ui.column();
        LinearLayout right = ui.column();
        int listW = ui.dp(LayoutMetrics.listPaneWidthDp(widthDp));
        panes.addView(left, new LinearLayout.LayoutParams(listW, -1));
        View divider = new View(this);
        divider.setBackgroundColor(Ui.SURFACE_HI);
        LinearLayout.LayoutParams dp = new LinearLayout.LayoutParams(ui.dp(1), -1);
        dp.setMargins(ui.dp(10), 0, ui.dp(10), 0);
        panes.addView(divider, dp);
        panes.addView(right, new LinearLayout.LayoutParams(0, -1, 1));
        page.addView(panes, new LinearLayout.LayoutParams(-1, -1));
        hubColumn(left, team || (!direct && tab.equals("Teams")));
        chatHost = right;
        if (direct) {
          chat();
        } else if (team) {
          teamScreen.chat(right, chatId);
        } else {
          right.addView(ui.heading(tab.equals("Teams") ? "Choose a team chat" : "Choose a bot", 22));
          right.addView(ui.text("Open a conversation from the list on the left. It stays open here beside the list.", 14, Ui.MUTED));
        }
        return;
      }
      if (direct) {
        chat();
        return;
      }
      if (team) {
        teamScreen.chat(page, chatId);
        return;
      }
      hubColumn(page, tab.equals("Teams"));
    } catch (RuntimeException e) {
      body = ui.column();
      page.removeAllViews();
      page.addView(ui.text("This screen could not be drawn: " + Ui.clip(String.valueOf(e.getMessage()), 200), 14, Ui.BAD));
      page.addView(ui.button("Back to bots", () -> go("Bots", "", 0), true));
    }
  }

  /** The list column: app title, the current tab's list, and the bottom tab bar. */
  private void hubColumn(LinearLayout col, boolean teamsList) {
      LinearLayout top = ui.row();
      top.addView(ui.heading("victor / bots", 22), new LinearLayout.LayoutParams(0, -2, 1));
      top.addView(ui.text("VF", 14, Ui.ACCENT));
      col.addView(top);
      ui.gap(col, 14);
      body = ui.column();
      col.addView(ui.scroll(body), new LinearLayout.LayoutParams(-1, 0, 1));
      if (split && (botId != 0 || chatId != 0)) {
        if (teamsList) teamScreen.list(body); else bots();
      } else {
        switch (tab) {
          case "Teams": teamScreen.list(body); break;
          case "Jobs": jobsScreen.render(body, sub, subId); break;
          case "More": more.render(body, sub, subId); break;
          default: bots();
        }
      }
      LinearLayout nav = ui.row();
      String shown = split && botId != 0 ? "Bots" : split && chatId != 0 ? "Teams" : tab;
      for (String name : new String[] {"Bots", "Teams", "Jobs", "More"}) {
        Button b = ui.navButton(name, () -> {
          if (split && (botId != 0 || chatId != 0)) {
            leaveConversation();
            botId = chatId = 0;
            editUserId = 0;
            draft = "";
            pending.clear();
            pendingMeta.clear();
          }
          tab = name; sub = ""; subId = 0; render();
        }, shown.equals(name));
        b.setContentDescription(name + " tab" + (shown.equals(name) ? ", selected" : ""));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, ui.dp(48), 1);
        p.setMargins(ui.dp(3), ui.dp(10), ui.dp(3), 0);
        nav.addView(b, p);
      }
      col.addView(nav);
  }

  // ---------------------------------------------------------------- bots
  private void bots() {
    body.addView(ui.text("YOUR AI WORKSPACE", 11, Ui.ACCENT));
    body.addView(ui.heading("A bot for every\nbig idea.", 34));
    body.addView(ui.text("Give each specialist a role and a model. Keep the work yours.", 15, Ui.MUTED));
    String note = app.kv.get("migration_note", "");
    if (!note.isEmpty()) body.addView(ui.text("⚠ " + note, 13, Ui.WARN));
    Policy.Mode gm = app.profiles.globalMode();
    body.addView(ui.text("Inference policy: " + gm.label, 12, gm == Policy.Mode.ALLOW_CLOUD ? Ui.MUTED : Ui.ACCENT));
    ui.gap(body, 12);
    for (JSONObject b : app.db.rows("SELECT * FROM bots ORDER BY id")) {
      long id = b.optLong("id");
      LinearLayout c = ui.card(body);
      LinearLayout r = ui.row();
      r.addView(avatar(b), new LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)));
      LinearLayout labels = ui.column();
      labels.setPadding(ui.dp(14), 0, 0, 0);
      labels.addView(ui.heading(b.optString("name"), 19));
      Gateway.Plan plan = app.gateway.plan(id, 0, Policy.Purpose.CHAT, false, "");
      labels.addView(ui.text((plan.profile == null ? "no provider" : plan.profile.name) + " · " + (plan.model.isEmpty() ? "model not set" : plan.model) + (b.optLong("profile") == 0 ? " (default)" : ""), 10, Ui.ACCENT));
      r.addView(labels, new LinearLayout.LayoutParams(0, -2, 1));
      c.addView(r);
      ui.gap(c, 8);
      c.addView(ui.text(b.optString("description"), 14, Ui.MUTED));
      c.addView(ui.button("Open conversation  →", () -> openBot(id), false));
      String providerLine = (plan.profile == null ? "no provider" : plan.profile.name) + ", " + (plan.model.isEmpty() ? "model not set" : plan.model);
      ui.combineRow(c, LayoutMetrics.rowSummary(b.optString("name"), providerLine, b.optString("description"), "Opens the conversation"), () -> openBot(id));
    }
    body.addView(ui.button("＋  Create a bot", () -> editBot(0), true));
    body.addView(ui.button("Import character card…", () -> go("More", "cards", 0), false));
    body.addView(ui.button("Search chats…", () -> go("More", "search", 0), false));
    connect.homeCard(body); // below the bot list, so the first screen and its first bot stay where they were
    ui.gap(body, 10);
    body.addView(ui.text("Victorious Framework · v0.2\nChat answers are text. Only a job the backend reports completed counts as work done.", 12, Ui.MUTED));
  }

  private View avatar(JSONObject b) {
    String path = b.optString("image");
    if (!path.isEmpty() && !path.contains("/") && !path.contains("..")) {
      Bitmap bmp = BitmapFactory.decodeFile(new File(getFilesDir(), path).getPath());
      if (bmp != null) {
        ImageView img = new ImageView(this);
        img.setImageBitmap(bmp);
        img.setScaleType(ImageView.ScaleType.CENTER_CROP);
        img.setBackground(ui.bg(Ui.SURFACE_HI, 14, Ui.ACCENT));
        img.setClipToOutline(true);
        img.setContentDescription(b.optString("name") + " avatar");
        return img;
      }
    }
    TextView t = ui.text(b.optString("avatar", "✦"), 26, Ui.ACCENT);
    t.setGravity(Gravity.CENTER);
    t.setBackground(ui.bg(Ui.SURFACE_HI, 14, Ui.ACCENT));
    return t;
  }

  private void openBot(long id) {
    leaveConversation();
    botId = id;
    List<JSONObject> chats = app.db.rows("SELECT id FROM chats WHERE bot=? AND kind='dm' ORDER BY id DESC LIMIT 1", id);
    chatId = chats.isEmpty() ? app.store.newChat(id) : chats.get(0).optLong("id");
    draft = "";
    editUserId = 0;
    restoreDirectDraft();
    pending.clear();
    pendingMeta.clear();
    render();
  }

  /** Bot editor: identity plus per-bot provider, model, policy, reasoning and project. */
  private void editBot(long id) {
    editBot(id, null);
  }

  /** Reopens the editor with an unsaved draft; if the bot is gone or the screen fails, says so and keeps nothing stale. */
  private void reopenEditor(long id, EditorDraft d) {
    try {
      editBot(id, d);
    } catch (Exception e) {
      error(e);
    }
  }

  /** {@code draft} (null = none) wins over the saved row for every field, so edits survive a trip to DroidCommand. */
  private void editBot(long id, EditorDraft draft) {
    JSONObject b = id == 0 ? new JSONObject() : app.store.bot(id);
    if (draft != null && !draft.isFor(id)) draft = null;
    if (editorDialog != null) { // never stack a second editor over a stale one
      AlertDialog old = editorDialog;
      editorDialog = null;
      editorSource = null;
      old.dismiss();
    }
    LinearLayout form = ui.column();
    form.setPadding(ui.dp(20), ui.dp(12), ui.dp(20), ui.dp(12));
    EditText name = ui.field(form, "Name", draft != null ? draft.name : b.optString("name"), false), description = ui.field(form, "Description", draft != null ? draft.description : b.optString("description"), false),
        icon = ui.field(form, "Avatar symbol", draft != null ? draft.avatar : b.optString("avatar", "✦"), false), instructions = ui.field(form, "Instructions", draft != null ? draft.instructions : b.optString("instructions"), true);
    instructions.setMinLines(5);
    form.addView(ui.text(PromptVars.HINT, 12, Ui.MUTED));
    EditText project = ui.field(form, "Project (bots with the same project can share project memory when you allow it)", draft != null ? draft.project : b.optString("project"), false);
    List<Profile> all = app.profiles.all();
    String[] pn = new String[all.size() + 1];
    pn[0] = "Inherit default (" + (app.profiles.defaultProfile() == null ? "none" : app.profiles.defaultProfile().name) + ")";
    int sel = 0;
    long[] profileIds = new long[all.size()];
    for (int i = 0; i < all.size(); i++) {
      pn[i + 1] = all.get(i).describe();
      profileIds[i] = all.get(i).id;
      if (all.get(i).id == b.optLong("profile")) sel = i + 1;
    }
    if (draft != null) sel = draft.providerRow(profileIds);
    form.addView(ui.text("Provider", 12, Ui.ACCENT));
    Spinner provider = new Spinner(this);
    provider.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, pn));
    provider.setSelection(sel);
    form.addView(provider);
    EditText model = ui.field(form, "Model override (blank = the profile's model)", draft != null ? draft.model : b.optString("model"), false);
    final String[] dcaPick = {draft != null ? draft.safeDcaModel() : b.optString("dca_model")};
    addDcaModelPicker(form, id, dcaPick);
    String[] pol = EditorDraft.POLICIES;
    String[] poln = {"Inherit the owner's policy", "Stricter: PC only for this bot", "Stricter: PC first, cloud only if I confirm"};
    form.addView(ui.text("Policy for this bot (can only be stricter than your global policy)", 12, Ui.ACCENT));
    Spinner policy = new Spinner(this);
    policy.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, poln));
    int ps = 0;
    for (int i = 0; i < pol.length; i++) if (pol[i].equals(b.optString("policy"))) ps = i;
    if (draft != null) ps = draft.policyIndex();
    policy.setSelection(ps);
    form.addView(policy);
    if (id != 0) {
      form.addView(ui.text("APP & TASK ACCESS", 11, Ui.ACCENT));
      form.addView(ui.text("Choose which apps this bot may use and which tasks inside each app. Every app and task is off until you turn it on. Opening this closes the editor without saving, so save first if you changed anything above.", 12, Ui.MUTED));
      form.addView(ui.button("App & task access", () -> {
        if (editorDialog != null) editorDialog.dismiss();
        go("More", "botaccess", id);
      }, false));
    }
    EditText reasoning = ui.field(form, "Reasoning effort to send (blank = not sent; only if your provider supports it)", draft != null ? draft.reasoning : b.optString("reasoning"), false);
    // Model settings: HTTPS OpenAI-compatible providers only. Blank = provider default (the field is not sent).
    form.addView(ui.text("MODEL SETTINGS (HTTPS PROVIDERS)", 11, Ui.ACCENT));
    form.addView(ui.text("Blank = provider default: the field is not sent. A value outside its range is clamped when you save. DroidCommand chooses its own settings, so these are never sent to DroidCommand.", 12, Ui.MUTED));
    TextView dcSet = ui.text("Set by DroidCommand: this bot's provider is DroidCommand, so these values are not sent. They apply if you switch to an HTTPS provider.", 12, Ui.WARN);
    form.addView(dcSet);
    ModelSettings savedSettings = ModelSettings.fromJson(b.optString("sampling"));
    ModelSettings.Field[] sf = ModelSettings.Field.values();
    EditText[] samp = new EditText[sf.length];
    for (int i = 0; i < sf.length; i++) {
      samp[i] = ui.field(form, sf[i].label + " (" + sf[i].range() + ", blank = provider default)", draft != null ? draft.sampling[i] : savedSettings.text(sf[i]), false);
      samp[i].setInputType(android.text.InputType.TYPE_CLASS_NUMBER | (sf[i].whole ? 0 : android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL) | (sf[i].min < 0 ? android.text.InputType.TYPE_NUMBER_FLAG_SIGNED : 0));
      samp[i].setContentDescription(sf[i].label + ", " + sf[i].range() + ", leave blank for the provider default");
    }
    Runnable dcCheck = () -> {
      int pi = provider.getSelectedItemPosition();
      Profile pp = pi <= 0 || pi > all.size() ? app.profiles.defaultProfile() : all.get(pi - 1);
      dcSet.setVisibility(pp != null && pp.kind == Policy.Kind.DROIDCOMMAND ? View.VISIBLE : View.GONE);
    };
    dcCheck.run();
    provider.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
      @Override
      public void onItemSelected(android.widget.AdapterView<?> parent, View v, int pos, long rowId) {
        dcCheck.run();
      }

      @Override
      public void onNothingSelected(android.widget.AdapterView<?> parent) {
        dcCheck.run();
      }
    });
    final java.util.function.Supplier<String[]> sampTexts = () -> {
      String[] t = new String[samp.length];
      for (int i = 0; i < samp.length; i++) t[i] = samp[i].getText().toString();
      return t;
    };
    final java.util.function.Supplier<EditorDraft> source = () -> {
      int pi = provider.getSelectedItemPosition();
      return new EditorDraft(id, name.getText().toString(), description.getText().toString(), icon.getText().toString(), instructions.getText().toString(),
          project.getText().toString(), pi <= 0 || pi > profileIds.length ? 0 : profileIds[pi - 1], model.getText().toString(), dcaPick[0],
          pol[Math.max(0, policy.getSelectedItemPosition())], reasoning.getText().toString(), sampTexts.get());
    };
    AlertDialog shown = ui.form(id == 0 ? "Create a specialist" : "Edit bot", form, "Save", () -> {
      ModelSettings.Parsed settings = ModelSettings.parse(sampTexts.get()); // a non-number refuses the save before anything is written
      long saved = app.store.saveBot(id, name.getText().toString(), description.getText().toString(), instructions.getText().toString(), icon.getText().toString());
      int pi = provider.getSelectedItemPosition();
      String re = reasoning.getText().toString().trim();
      if (!re.matches("[a-z]{0,12}")) throw new IllegalArgumentException("Reasoning effort is a short lowercase word such as low, medium or high.");
      app.db.update("UPDATE bots SET profile=?,model=?,policy=?,project=?,reasoning=?,dca_model=?,sampling=? WHERE id=?", pi == 0 ? null : (Object) all.get(pi - 1).id, model.getText().toString().trim(), pol[policy.getSelectedItemPosition()], project.getText().toString().trim(), re, dcaPick[0], settings.settings.toJson(), saved);
      PackInstall.markModified(app.db, saved);
      prefs.edit().remove("dca_models_draft").apply();
      render();
      if (!settings.notes.isEmpty()) ui.info("Model settings adjusted", String.join("\n", settings.notes));
      return true;
    }, null);
    editorDialog = shown;
    editorSource = source;
    shown.setOnDismissListener(d -> {
      if (editorDialog == shown) { // a replaced editor must not clear its successor
        editorDialog = null;
        editorSource = null;
      }
    });
  }


  // ---------------------------------------------------------------- DroidCommand model choice
  private static final long MODELS_PENDING_MS = 5 * 60 * 1000L;

  DcaModels.Cache dcaCache() {
    return DcaModels.cacheFromJson(prefs.getString("dca_models_cache", ""));
  }

  /** True while a chat reply, a job request, a model-list request or a setup test ask to DroidCommand is waiting. */
  private boolean dcaBusy() {
    return dcaCompareBot != 0 || ConnectWizard.busy(prefs.getLong("dca_reply", 0), prefs.getLong("dca_exec_job", 0), prefs.getLong("dca_models_pending", 0), MODELS_PENDING_MS, prefs.getLong(ConnectWizard.PREF_PENDING, 0), System.currentTimeMillis());
  }

  /** The bot editor's "DroidCommand model" section: a picker over the cached list and an owner-initiated load. */
  private void addDcaModelPicker(LinearLayout form, long botIdForEdit, String[] pick) {
    DcaModels.Cache cache = dcaCache();
    form.addView(ui.text("DroidCommand model (used only when this bot's provider is DroidCommand AI)", 12, Ui.ACCENT));
    List<String> ids = new ArrayList<>(), names = new ArrayList<>();
    ids.add("");
    names.add(DcaModels.DEFAULT_LABEL + (cache.defaultId == null ? "" : " (now: " + cache.labelOrId(cache.defaultId) + ")"));
    for (DcaModels.Model m : cache.models) {
      ids.add(m.id);
      names.add(m.label + (m.provider.isEmpty() ? "" : " · " + m.provider));
    }
    if (!pick[0].isEmpty() && !cache.has(pick[0])) {
      ids.add(pick[0]);
      names.add(pick[0] + " (saved; not in the last list)");
    }
    Spinner sp = new Spinner(this);
    sp.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, names));
    sp.setSelection(Math.max(0, ids.indexOf(pick[0])));
    sp.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
      @Override public void onItemSelected(AdapterView<?> p, View v, int position, long rowId) { pick[0] = ids.get(position); }
      @Override public void onNothingSelected(AdapterView<?> p) {}
    });
    form.addView(sp);
    form.addView(ui.text(cache.loadedAt == 0 ? "No model list loaded yet. DroidCommand picks the model until you choose one." : "List loaded " + new java.text.SimpleDateFormat("MMM d, HH:mm", java.util.Locale.US).format(new java.util.Date(cache.loadedAt)) + " · " + cache.models.size() + " model(s)", 11, Ui.MUTED));
    if (botIdForEdit == 0) {
      form.addView(ui.text("Save the bot first to load DroidCommand's models.", 11, Ui.MUTED));
      return;
    }
    form.addView(ui.button("Load models from DroidCommand", () -> loadDcaModels(botIdForEdit), false));
    form.addView(ui.text("Loading opens DroidCommand and asks you to Allow. Nothing from any chat is sent. Your edits in this form are kept and come back when you return.", 11, Ui.MUTED));
  }

  /** Owner-initiated. One DroidCommand request at a time. */
  private void loadDcaModels(long editBotId) {
    try {
      if (dcaBusy()) throw new IllegalStateException("A DroidCommand request is already pending. Finish it first.");
      DcaBridge.verify(this, prefs.getString("pin", DcaBridge.DEBUG_PIN));
      Intent request = DcaBridge.modelsRequest();
      EditorDraft open = editorSource == null ? null : editorSource.get();
      SharedPreferences.Editor pe = prefs.edit().putLong("dca_models_pending", System.currentTimeMillis()).putLong("dca_models_bot", editBotId);
      if (open != null && open.isFor(editBotId)) pe.putString("dca_models_draft", open.toJson());
      else pe.remove("dca_models_draft");
      pe.commit(); // synchronous: the draft must be on disk before this app can be stopped
      try {
        startActivityForResult(request, DCA_MODELS);
      } catch (Exception e) {
        prefs.edit().remove("dca_models_pending").remove("dca_models_bot").remove("dca_models_draft").apply();
        throw new IllegalStateException("DroidCommand companion interface could not be opened. Install a compatible build.");
      }
    } catch (Exception e) {
      error(e);
    }
  }

  private void onDcaModels(int result, Intent data) {
    long editBot = prefs.getLong("dca_models_bot", 0);
    EditorDraft keep = EditorDraft.forBot(prefs.getString("dca_models_draft", ""), editBot);
    if (editorDialog != null && editorSource != null) { // the editor is still on screen: its current fields beat the stored copy
      EditorDraft live = editorSource.get();
      if (live != null && live.isFor(editBot)) keep = live;
    }
    prefs.edit().remove("dca_models_pending").remove("dca_models_bot").remove("dca_models_draft").apply();
    DcaModels.Listing l;
    if (result == RESULT_OK) {
      try {
        DcaBridge.verify(this, prefs.getString("pin", DcaBridge.DEBUG_PIN));
        l = DcaBridge.modelsResult(data);
      } catch (Exception e) {
        error(e);
        if (editBot != 0) reopenEditor(editBot, keep);
        return;
      }
    } else {
      l = DcaModels.parseList(null);
      ui.toast("DroidCommand cancelled or does not support model choice. Chats keep using " + DcaModels.DEFAULT_LABEL + ".");
    }
    if (l.supported) {
      prefs.edit().putString("dca_models_cache", DcaModels.cacheFrom(l, System.currentTimeMillis()).toJson()).apply();
      ui.toast(l.models.size() + " model(s) loaded" + (l.truncated ? " (list cut at " + DcaModels.MAX_MODELS + ")" : ""));
    } else if (result == RESULT_OK) {
      ui.info("No model list", l.note);
    }
    if (editBot != 0) reopenEditor(editBot, keep);
  }

  /** After unknown_model or a policy refusal: say so plainly and offer reload or clear. Never retries. */
  private void offerDcaModelFix(DcaModels.Kind kind) {
    final long bid = botId;
    String clear = "Clear the choice (" + DcaModels.DEFAULT_LABEL + ")";
    if (kind == DcaModels.Kind.UNKNOWN_MODEL) {
      ui.choose("Model not available", new String[] {"Reload models from DroidCommand", clear, "Keep the choice"}, which -> {
        if (which == 0) loadDcaModels(bid);
        else if (which == 1) clearDcaModel(bid);
      });
    } else {
      ui.choose("Model choice is switched off", new String[] {clear, "Keep the choice"}, which -> {
        if (which == 0) clearDcaModel(bid);
      });
    }
  }

  private void clearDcaModel(long bid) {
    app.db.update("UPDATE bots SET dca_model='' WHERE id=?", bid);
    ui.toast("DroidCommand will pick the model for this bot");
    render();
  }

  // ---------------------------------------------------------------- DM chat
  private void chat() {
    JSONObject bot;
    try {
      bot = app.store.bot(botId);
    } catch (Exception e) {
      botId = chatId = 0;
      render();
      return;
    }
    Gateway.Plan plan = app.gateway.plan(botId, ChatProvider.route(app.db, chatId, botId), Policy.Purpose.CHAT, false, "");
    ChatProvider.Effective eff = ChatProvider.effective(app.db, app.profiles, chatId, botId);
    LinearLayout head = ui.row();
    head.addView(ui.iconButton("‹", "Back to bots", () -> { leaveConversation(); botId = chatId = 0; editUserId = 0; draft = ""; pending.clear(); pendingMeta.clear(); render(); }), new LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)));
    LinearLayout title = ui.column();
    title.setPadding(ui.dp(12), 0, ui.dp(8), 0);
    title.addView(ui.heading(bot.optString("name"), 18));
    String headerLine = plan.profile != null && plan.profile.kind == Policy.Kind.DROIDCOMMAND
        ? plan.header(DcaModels.headerPart(bot.optString("dca_model"), DcaModels.last(app.db, chatId), dcaCache()))
        : plan.header();
    title.addView(ui.text(headerLine, 11, plan.decision.allowed ? Ui.ACCENT : Ui.WARN));
    title.addView(ui.text(eff.describe(), 10, eff.source == ChatProvider.Source.CHAT ? Ui.ACCENT : Ui.MUTED));
    String outsideLine = OutsideContent.indicator(outsideTaint());
    if (!outsideLine.isEmpty()) title.addView(ui.text(outsideLine, 10, Ui.WARN));
    head.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
    head.addView(ui.iconButton("⇄", "Choose a provider for this chat", this::chatProviderMenu), new LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)));
    head.addView(ui.iconButton("⋮", "Bot and conversation menu", this::botMenu), new LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)));
    chatHost.addView(head);
    ui.gap(chatHost, 8);
    LinearLayout messages = ui.column();
    List<JSONObject> items = app.db.rows("SELECT * FROM messages WHERE chat=? AND status!=? ORDER BY id", chatId, ChatHistory.REPLACED);
    List<ChatHistory.Msg> tail = ChatHistory.from(items);
    long retryId = ChatHistory.retryableReplyId(tail), editId = ChatHistory.editableUserId(tail);
    tailVersions = retryId == 0 ? null : ChatHistory.versions(ChatHistory.from(app.db.rows("SELECT id,role,status,kind FROM messages WHERE chat=? ORDER BY id", chatId)));
    if (editUserId != 0 && editUserId != editId) editUserId = 0;
    if (items.isEmpty()) {
      LinearLayout intro = ui.card(messages);
      intro.addView(avatar(bot), new LinearLayout.LayoutParams(ui.dp(56), ui.dp(56)));
      ui.gap(intro, 12);
      intro.addView(ui.heading("What are we working on?", 25));
      intro.addView(ui.text(bot.optString("description"), 15, Ui.MUTED));
      intro.addView(ui.text("Sent: this bot's instructions, memory you approved, and recent turns that fit the model's token budget. Older turns are omitted, and you are told how many.", 13, Ui.MUTED));
    }
    View focus = null;
    for (JSONObject m : items) {
      int at = messages.getChildCount();
      messageView(messages, m, bot, retryId, editId);
      if (focusMessage != 0 && m.optLong("id") == focusMessage && messages.getChildCount() > at) focus = messages.getChildAt(at);
    }
    ScrollView history = ui.scroll(messages);
    chatHost.addView(history, new LinearLayout.LayoutParams(-1, 0, 1));
    if (focusMessage != 0 && focus == null) ui.toast("That message is no longer shown in this chat");
    focusMessage = 0;
    if (focus != null) {
      View target = focus;
      Ui.markFound(ui, target);
      history.post(() -> history.scrollTo(0, Math.max(0, target.getTop() - ui.dp(12))));
    } else {
      history.post(() -> history.fullScroll(View.FOCUS_DOWN));
    }
    JSONObject pend = app.db.one("SELECT id FROM messages WHERE chat=? AND status='pending'", chatId);
    if (pend != null) {
      long pid = pend.optLong("id");
      chatHost.addView(ui.button(app.isInflight(pid) ? "■  Stop" : "Stop waiting locally", () -> {
        if (app.isInflight(pid)) app.stop(pid);
        else ui.confirm("Stop waiting?", "This does not cancel a request already accepted by the provider. A late response will be ignored.", "Stop waiting", () -> {
          app.db.update("UPDATE messages SET status='error',role='system',body='Stopped waiting locally. Remote completion is unknown.' WHERE chat=? AND status='pending'", chatId);
          prefs.edit().remove("dca_reply").remove("dca_chat").apply();
          render();
        });
      }, false));
    }
    if (!pending.isEmpty()) {
      StringBuilder sb = new StringBuilder("Attached: ");
      for (int i = 0; i < pendingMeta.size(); i++) sb.append(i == 0 ? "" : ", ").append(pendingMeta.get(i).name).append(pendingMeta.get(i).truncated ? " (shortened)" : "").append(pendingMeta.get(i).note.isEmpty() ? "" : " (" + pendingMeta.get(i).note + ")");
      chatHost.addView(ui.text(sb.toString(), 12, Ui.ACCENT));
    }
    if (attachReading > 0) chatHost.addView(ui.text("Reading " + attachReading + " file(s)…", 12, Ui.MUTED));
    if (editUserId != 0) {
      chatHost.addView(ui.text("Editing your last message. Sending replaces it and the reply after it. The old version is kept hidden on this phone, not sent anywhere.", 12, Ui.ACCENT));
      chatHost.addView(ui.chip("Cancel edit", "Cancel editing", () -> { editUserId = 0; draft = storedDraft(chatId); pending.clear(); pendingMeta.clear(); render(); }));
    }
    composer = new EditText(this);
    composer.setText(draft);
    composer.setTextSize(16);
    composer.setTextColor(Ui.FG);
    composer.setHintTextColor(Ui.MUTED);
    composer.setHint("Message your bot… (/skill-name inserts a saved workflow)");
    composer.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
    composer.setMaxLines(5);
    composer.setBackground(ui.bg(Ui.CARD, 16));
    composer.setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(12));
    chatHost.addView(composer, new LinearLayout.LayoutParams(-1, -2));
    if (focusComposer) {
      composer.requestFocus();
      composer.post(() -> {
        android.view.inputmethod.InputMethodManager imm = (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null && composer != null) imm.showSoftInput(composer, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
      });
    }
    LinearLayout actions = ui.row();
    actions.addView(ui.iconButton("📎", "Attach a file or image", this::attachMenu), new LinearLayout.LayoutParams(ui.dp(60), ui.dp(48)));
    if (Voice.dictationOn(app.kv)) actions.addView(ui.iconButton("🎤", "Dictate a message", this::dictate), new LinearLayout.LayoutParams(ui.dp(60), ui.dp(48)));
    Button send = ui.button("Send  ↑", this::send, true);
    send.setEnabled(pend == null);
    actions.addView(send, new LinearLayout.LayoutParams(0, -2, 1));
    chatHost.addView(actions);
    chatHost.addView(ui.text(footer(plan, items), 10, Ui.MUTED));
  }

  private String footer(Gateway.Plan plan, List<JSONObject> items) {
    StringBuilder f = new StringBuilder();
    if (plan.profile != null) f.append("Context window ").append(plan.profile.budgetTokens()).append(" tokens (").append(plan.profile.budgetBasis()).append("). ");
    for (int i = items.size() - 1; i >= 0; i--) {
      JSONObject meta;
      try { meta = new JSONObject(items.get(i).optString("meta", "{}")); } catch (JSONException e) { continue; }
      if (items.get(i).optString("status").equals("done") && meta.optInt("dca", 0) == 1) {
        f.append(String.join("\n", JobRoutePreview.receiptForReply(app.db, meta).lines()));
        break;
      }
      if (items.get(i).optString("status").equals("done") && meta.has("model_requested")) {
        f.append("Last reply: ").append(meta.optString("model_requested"));
        if (!meta.optString("model_reported").isEmpty() && !meta.optString("model_reported").equals(meta.optString("model_requested"))) f.append(" (server reported ").append(meta.optString("model_reported")).append(")");
        f.append(" · tokens in/out ").append(meta.has("in_tokens") ? meta.optLong("in_tokens") : "unknown").append("/").append(meta.has("out_tokens") ? meta.optLong("out_tokens") : "unknown");
        if (meta.has("latency_ms")) f.append(" · ").append(meta.optLong("latency_ms")).append(" ms");
        if (meta.has("ttft_ms")) f.append(" · first token ").append(meta.optLong("ttft_ms")).append(" ms");
        JSONArray used = meta.optJSONArray("tools");
        if (used != null && used.length() > 0) {
          f.append("\nTools used: ");
          for (int k = 0; k < used.length(); k++) {
            JSONObject u = used.optJSONObject(k);
            if (u != null) f.append(k > 0 ? ", " : "").append(u.optString("tool")).append(u.optBoolean("ok") ? "" : " (" + u.optString("note") + ")");
          }
        }
        if (!meta.optString("tool_notice").isEmpty()) f.append("\n").append(meta.optString("tool_notice"));
        if (plan.profile != null) f.append("\n").append(UsageStats.costLabel(plan.profile, meta.has("in_tokens") ? meta.optLong("in_tokens") : null, meta.has("out_tokens") ? meta.optLong("out_tokens") : null));
        f.append("\n").append(String.join("\n", JobRoutePreview.receiptForReply(app.db, meta).lines()));
        break;
      }
    }
    return f.toString();
  }

  private void messageView(LinearLayout messages, JSONObject m, JSONObject bot, long retryId, long editId) {
    boolean user = m.optString("role").equals("user");
    String status = m.optString("status");
    String raw = m.optString("body");
    long id = m.optLong("id");
    LinearLayout bubble = ui.card(messages);
    bubble.setBackground((user ? ui.bg(Ui.USER_BUBBLE, 18, Ui.ACCENT2) : ui.bg(Ui.CARD, 18)));
    limitBubbleWidth(bubble, user);
    TextView roleLine = ui.text(user ? "YOU" : status.equals("error") ? "NOTICE" : status.equals("pending") ? "WAITING" : bot.optString("name").toUpperCase(Locale.ROOT), 10, status.equals("error") ? Ui.WARN : Ui.ACCENT);
    if (!user && (status.equals("pending") || status.equals("error"))) ui.live(roleLine);
    bubble.addView(roleLine);
    boolean rendered = Markdown.renderable(m.optString("role"), status, m.optString("kind", "text"));
    if (rendered) {
      markdown.render(bubble, raw, new MarkdownView.Actions() {
        @Override
        public void copy(String text, String what) {
          copyText(text, what);
        }

        @Override
        public void openLink(String url, boolean mismatch) {
          confirmOpenLink(url, mismatch);
        }

        @Override
        public void longPress() {
          messageMenu(m);
        }
      });
    } else {
      TextView content = ui.text(raw, 16, Ui.FG);
      content.setTextIsSelectable(true);
      content.setOnLongClickListener(v -> {
        messageMenu(m);
        return true;
      });
      bubble.addView(content);
    }
    for (JSONObject a : app.db.rows("SELECT name,kind,size,truncated FROM attachments WHERE message=?", id))
      bubble.addView(ui.text("📎 " + a.optString("name") + " (" + a.optString("kind") + ", " + a.optLong("size") + " bytes" + (a.optInt("truncated") == 1 ? ", shortened" : "") + ")", 11, Ui.MUTED));
    if (status.equals("done") && !user) {
      for (JobProposals.Proposal p : JobProposals.parse(raw))
        bubble.addView(ui.button("Review proposed job: " + Ui.clip(p.title, 40), () -> jobsScreen.reviewProposal(p, botId, chatId, id), false));
    }
    boolean canCopy = status.equals("done") || status.equals("error");
    if (canCopy) {
      LinearLayout row = ui.row();
      row.addView(ui.chip("Copy", "Copy this message", () -> copyText(raw, "Message")));
      if (!user && status.equals("done") && Voice.readAloudOn(app.kv)) row.addView(ui.chip("Read aloud", "Read this reply aloud", () -> readAloud(raw)));
      if (id == retryId) row.addView(ui.chip(status.equals("error") ? "Retry" : "Regenerate", status.equals("error") ? "Retry the last message" : "Regenerate this reply", this::retryLast));
      if (id == retryId && tailVersions != null) {
        final ChatHistory.Versions v = tailVersions;
        if (v.current > 0) row.addView(ui.iconButton("‹", "Show the earlier reply", () -> switchVersion(v, v.current - 1)), new LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)));
        row.addView(ui.text(v.label(), 11, Ui.MUTED));
        if (v.current < v.count() - 1) row.addView(ui.iconButton("›", "Show the later reply", () -> switchVersion(v, v.current + 1)), new LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)));
      }
      if (id == editId && editUserId != id) row.addView(ui.chip("Edit & resend", "Edit and resend your last message", () -> startEdit(m)));
      bubble.addView(row);
    }
    try {
      JSONObject meta = new JSONObject(m.optString("meta", "{}"));
      if (status.equals("error") && meta.has("error_category")) {
        String cat = meta.optString("error_category");
        Profile fb = app.profiles.get(app.kv.num(Profiles.FALLBACK_KEY, 0));
        if ((cat.equals("UNREACHABLE") || cat.equals("TIMEOUT")) && fb != null && app.profiles.globalMode() == Policy.Mode.PC_PREFERRED)
          bubble.addView(ui.button("Retry with " + fb.name + " (cloud) — I confirm", () -> retryOnFallback(m, fb), false));
      }
    } catch (JSONException ignored) {
    }
  }

  /**
   * On a wide pane, keeps a chat bubble at a readable width (LayoutMetrics.chatBubbleMaxWidthDp): your messages
   * align to the end, bot replies to the start. Compact phone panes are unchanged.
   */
  private void limitBubbleWidth(LinearLayout bubble, boolean user) {
    int widthDp = ui.widthDp();
    int pane = split ? LayoutMetrics.detailPaneWidthDp(widthDp) : LayoutMetrics.contentWidthDp(widthDp);
    int max = LayoutMetrics.chatBubbleMaxWidthDp(pane);
    if (max <= 0 || max >= pane) return;
    LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) bubble.getLayoutParams();
    if (lp == null) return;
    lp.width = ui.dp(max);
    lp.gravity = user ? Gravity.END : Gravity.START;
    bubble.setLayoutParams(lp);
  }

  // ---------------------------------------------------------------- voice (roadmap step 10)
  /** Opens the system speech recognizer. The mic button exists only while dictation is on; the text comes back to the composer and is never sent. */
  private void dictate() {
    dictate(false);
  }

  /** The team chat's mic button: the same recognizer, and the text goes to the team message box. */
  void dictateForTeam() {
    dictate(true);
  }

  private void dictate(boolean team) {
    Intent i = VoiceIO.dictationIntent(app.kv);
    if (i == null) return;
    captureDraft();
    dictationForTeam = team;
    try {
      startActivityForResult(i, VOICE);
    } catch (ActivityNotFoundException e) {
      dictationForTeam = false;
      ui.info("No speech recognizer", "This phone has no speech recognizer app. Install or enable one in Android settings, or turn dictation off under More → Voice.");
    }
  }

  /** Puts the recognized text into the draft for editing. It does not send, confirm or call the gateway. */
  private void onDictation(int result, Intent data) {
    boolean team = dictationForTeam;
    dictationForTeam = false;
    if (result != RESULT_OK) return;
    if (team) {
      if (!teamScreen.dictated(VoiceIO.results(data))) ui.toast("Nothing was heard");
      return;
    }
    String merged = Voice.merge(draft, VoiceIO.results(data));
    if (merged.equals(draft)) {
      ui.toast("Nothing was heard");
      return;
    }
    draft = merged;
    focusComposer = true;
  }

  void readAloud(String markdown) {
    if (voice.isSpeaking()) {
      voice.stop();
      return;
    }
    if (!voice.speak(this, app.kv, markdown, msg -> ui.info("Read aloud", msg))) ui.toast("Nothing to read aloud");
  }

  /** Earlier and later replies of the last exchange (Regenerate / Edit & resend keep them); null when there is one. */
  private ChatHistory.Versions tailVersions;

  /** Shows another kept version of the last exchange. Nothing is sent, deleted or charged. */
  private void switchVersion(ChatHistory.Versions v, int target) {
    if (app.store.pending(chatId)) {
      ui.toast("Wait for the reply in progress first.");
      return;
    }
    try {
      ChatHistory.switchTo(app.db, chatId, v, target);
    } catch (RuntimeException e) {
      ui.toast("The conversation changed, so nothing was switched.");
    }
    editUserId = 0;
    render();
  }

  /** Regenerate / retry: re-ask the last user message and replace the last reply; nothing changes until the send goes ahead. */
  private void retryLast() {
    ChatHistory.Replacement r = ChatHistory.forRetry(ChatHistory.from(app.db.rows("SELECT * FROM messages WHERE chat=? ORDER BY id", chatId)));
    if (r == null) {
      ui.toast("Nothing to retry here any more.");
      render();
      return;
    }
    if (!loadStoredAttachments(r.userId)) return;
    doSend(r.text, 0, false, true, r);
  }

  private void startEdit(JSONObject userMsg) {
    captureDraft();
    // Keep the unsent text typed before the edit; the edit text itself is never stored as the draft.
    if (editUserId == 0) storeDraft(chatId, draft);
    if (!loadStoredAttachments(userMsg.optLong("id"))) return;
    editUserId = userMsg.optLong("id");
    draft = userMsg.optString("body");
    render();
  }

  /** Text files and stored images of the original message are re-attached; anything else must be attached again by the owner. */
  private boolean loadStoredAttachments(long userMsg) {
    pending.clear();
    pendingMeta.clear();
    for (JSONObject a : app.db.rows("SELECT name,mime,size,sha256,kind,body,truncated,path FROM attachments WHERE message=?", userMsg)) {
      String image = a.optString("kind").equals("image") ? ChatImages.dataUri(app.chatImages, a.optString("path")) : null;
      if (!a.optString("kind").equals("text") && image == null) {
        ui.info("Attach it again", "This message had " + a.optString("name") + ", which is not stored for reuse. Attach it again with the paperclip, then send.");
        pending.clear();
        pendingMeta.clear();
        return false;
      }
      PromptBuilder.Attachment pa = new PromptBuilder.Attachment();
      pa.name = a.optString("name");
      pa.text = image != null ? "" : a.optString("body");
      pa.truncated = a.optInt("truncated") == 1;
      if (image != null) pa.images.add(image);
      Attachments.Result r = new Attachments.Result();
      r.kind = image != null ? "image" : "text";
      r.dataUri = image != null ? image : "";
      r.name = pa.name;
      r.mime = a.optString("mime");
      r.size = a.optLong("size");
      r.sha256 = a.optString("sha256");
      r.text = pa.text;
      r.truncated = pa.truncated;
      pending.add(pa);
      pendingMeta.add(r);
    }
    return true;
  }

  void confirmOpenLink(String url, boolean mismatch) {
    String safe = Markdown.safeUrl(url);
    if (safe == null) {
      ui.info("Link not opened", "This address is not a plain http or https link.");
      return;
    }
    String msg = safe + "\n\nIt opens in your browser; VictorBots does not load it.";
    if (mismatch) msg += "\n\nWarning: the text of this link shows a different address than the one it opens.";
    confirmOutbound("Open this link?", msg, "Open", "the link address (it may carry data in its address)", "your browser", () -> {
      try {
        startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(safe)).addCategory(Intent.CATEGORY_BROWSABLE));
      } catch (ActivityNotFoundException e) {
        ui.toast("No browser found to open this link.");
      }
    });
  }

  private void retryOnFallback(JSONObject failed, Profile fb) {
    JSONObject prev = app.db.one("SELECT body FROM messages WHERE chat=? AND role='user' AND status!='replaced' ORDER BY id DESC LIMIT 1", chatId);
    if (prev == null) return;
    ui.confirm("Send this to " + Hosts.host(fb.base) + "?", "Your PC did not answer. This one request would go to the cloud provider " + fb.name + " (" + fb.model + "). Your provider may charge for it. Nothing else changes: the next message goes back to your PC.", "Send to cloud", () -> {
      draft = prev.optString("body");
      doSend(draft, fb.id, true, false);
    });
  }

  /** Per-chat provider switch: changes only this conversation, never the bot or the default. */
  private void chatProviderMenu() {
    final long c = chatId;
    List<ChatProvider.Option> opts = ChatProvider.options(app.db, app.profiles, botId);
    long cur = ChatProvider.chosen(app.db, c);
    String[] labels = new String[opts.size() + 1];
    for (int i = 0; i < opts.size(); i++) labels[i] = (opts.get(i).id == cur ? "● " : "") + opts.get(i).label;
    labels[opts.size()] = "Set up the DroidCommand link (guided)…";
    ui.choose("Provider for this chat only", labels, which -> {
      if (which == opts.size()) {
        go("More", "connect", 0);
        return;
      }
      try {
        ChatProvider.set(app.db, app.profiles, c, opts.get(which).id);
        Gateway.Plan p = app.gateway.plan(botId, ChatProvider.route(app.db, c, botId), Policy.Purpose.CHAT, false, "");
        ui.toast(which == 0 ? "This chat now inherits the bot's provider." : "This chat now uses " + opts.get(which).label + (p.decision.allowed ? "." : ". Your policy still applies: " + p.decision.reason));
        render();
      } catch (Exception e) {
        error(e);
      }
    });
  }

  private void botMenu() {
    ui.choose("Bot & conversations", new String[] {"New conversation", "Conversation history", "Search this conversation", "Provider for this chat only", "Edit bot (provider, model, policy)", "Memory for this bot", "Suggest memories from this chat", "Summarise older turns", "Export as Markdown (redacted)…", "Compare with another bot…", "Change avatar image", "Practice as this bot…", "Delete this conversation", "Delete bot"}, which -> {
      switch (which) {
        case 0: leaveConversation(); chatId = app.store.newChat(botId); editUserId = 0; draft = ""; pending.clear(); pendingMeta.clear(); render(); break;
        case 1: chooseChat(); break;
        case 2: go("More", "search", chatId); break;
        case 3: chatProviderMenu(); break;
        case 4: editBot(botId); break;
        case 5: long b = botId; leaveConversation(); botId = chatId = 0; go("More", "memory", b); break;
        case 6: suggestMemories(); break;
        case 7: summarise(); break;
        case 8: exportMarkdownMenu(); break;
        case 9: long cb = botId, cc = chatId; leaveConversation(); botId = chatId = 0; more.openCompareFromChat(cb, cc); break;
        case 10:
          imageBot = botId;
          startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE), IMAGE);
          break;
        case 11: practiceReply(); break;
        case 12: confirmDelete(false); break;
        case 13: confirmDelete(true); break;
      }
    });
  }

  private void practiceReply() {
    final long ownerBot = botId, sourceChat = chatId;
    try {
      ReplyPractice practice = new ReplyPractice(app.db, ownerBot, sourceChat);
      LinearLayout form = ui.column();
      form.setPadding(ui.dp(20), ui.dp(12), ui.dp(20), ui.dp(12));
      form.addView(ui.text("Fictional texts only. Nothing is sent or added to your chat.", 14, Ui.MUTED));
      ui.gap(form, 12);
      TextView prompt = ui.text(practice.question(), 18, Ui.FG);
      form.addView(prompt);
      ui.gap(form, 12);
      EditText reply = ui.field(form, "Write your own reply", "", true);
      reply.setHint("Type how you would text back");
      reply.setSaveEnabled(false);
      Switch learn = ui.toggle(form, "Remember this reply for this bot", false);
      form.addView(ui.text("Saved examples can go to this bot’s future providers and appear in backups. Remove private details. Manage them in Memory for this bot.", 13, Ui.MUTED));
      TextView feedback = ui.text("Practice only. Next clears your reply.", 14, Ui.ACCENT);
      form.addView(feedback);
      AlertDialog dialog = ui.form("Practice as " + app.store.bot(ownerBot).optString("name"), form, "Next", () -> {
        if (botId != ownerBot || chatId != sourceChat) throw new IllegalStateException("Open the conversation again.");
        long saved = practice.finish(app.db, app.memory, reply.getText().toString(), learn.isChecked());
        practice.next();
        prompt.setText(practice.question());
        reply.setText("");
        learn.setChecked(false);
        feedback.setText(saved == 0 ? "Skipped. Nothing saved." : "Example in bot memory. Learning is off for the next reply.");
        // Leave the next prompt and the save receipt visible on small screens.
        android.view.inputmethod.InputMethodManager keyboard =
            (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (keyboard != null) keyboard.hideSoftInputFromWindow(reply.getWindowToken(), 0);
        return false;
      }, null);
      dialog.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
      dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setText("Close");
      learn.setOnCheckedChangeListener((button, on) -> {
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setText(on ? "Save & next" : "Next");
        feedback.setText(on ? "Save only a reply you personally wrote." : "Practice only. Next clears your reply.");
      });
    } catch (Exception e) {
      error(e);
    }
  }

  private void suggestMemories() {
    Gateway.Plan p = app.gateway.plan(botId, 0, Policy.Purpose.MEMORY, false, "");
    if (!p.decision.allowed) {
      ui.info("Not sent", p.decision.reason + "\n\nYou can still save a memory yourself: long-press any message → Remember this.");
      return;
    }
    confirmOutbound("Suggest memories?", "Your messages from this chat (up to 12) will be sent to " + Diagnostics.destination(p.profile) + " using " + p.model + " to propose short facts. Nothing is saved until you accept each one.", "Send", "your messages from this chat (up to 12)", Diagnostics.destination(p.profile), () -> {
      final long b = botId, c = chatId;
      app.runAsync(() -> {
        try {
          int n = new MemoryAssistant(app.db, app.gateway, app.memory).suggest(b, c);
          runOnUiThread(() -> ui.toast(n + " suggestion(s) waiting in Memory → Suggested"));
        } catch (Exception e) {
          runOnUiThread(() -> ui.info("No suggestions", String.valueOf(e.getMessage())));
        }
      });
    });
  }

  private void summarise() {
    Gateway.Plan p = app.gateway.plan(botId, 0, Policy.Purpose.SUMMARY, false, "");
    if (!p.decision.allowed) {
      ui.info("Not sent", p.decision.reason);
      return;
    }
    confirmOutbound("Summarise this chat?", "The first messages of this conversation (up to 30) go to " + Diagnostics.destination(p.profile) + ". The result is stored as a labelled, model-generated summary that is included in later prompts as untrusted background.", "Send", "the first messages of this conversation (up to 30)", Diagnostics.destination(p.profile), () -> {
      final long b = botId, c = chatId;
      app.runAsync(() -> {
        try {
          new MemoryAssistant(app.db, app.gateway, app.memory).summarize(b, c, 30);
        } catch (Exception e) {
          runOnUiThread(() -> ui.info("No summary", String.valueOf(e.getMessage())));
        }
      });
    });
  }

  private void chooseChat() {
    List<JSONObject> chats = app.db.rows("SELECT * FROM chats WHERE bot=? ORDER BY id DESC", botId);
    String[] labels = new String[chats.size()];
    for (int i = 0; i < labels.length; i++) labels[i] = chats.get(i).optString("title");
    ui.choose("Conversations", labels, w -> {
      long next = chats.get(w).optLong("id");
      if (next != chatId) {
        leaveConversation();
        chatId = next;
        editUserId = 0;
        draft = "";
        restoreDirectDraft();
      }
      render();
    });
  }

  private void confirmDelete(boolean whole) {
    ui.confirm(whole ? "Delete this bot and its chats?" : "Delete this conversation?", "This permanently deletes the selected local data" + (whole ? ", including this bot's memory" : "") + ".", "Delete", () -> {
      List<Long> gone = new ArrayList<>();
      if (whole) {
        for (JSONObject c : app.db.rows("SELECT id FROM chats WHERE bot=?", botId)) gone.add(c.optLong("id"));
        String image = app.store.bot(botId).optString("image");
        app.db.update("DELETE FROM bots WHERE id=?", botId);
        BotAppAccess.botDeleted(app.kv, botId); // a later bot reusing this id must not inherit app/task access
        if (!image.isEmpty() && !image.contains("/")) new File(getFilesDir(), image).delete();
        botId = chatId = 0;
      } else {
        gone.add(chatId);
        app.db.update("DELETE FROM chats WHERE id=?", chatId);
        chatId = app.store.newChat(botId);
      }
      dropStoredDrafts(gone);
      OutsideContent.chatsDeleted(app.kv, gone);
      editUserId = 0;
      draft = "";
      render();
    });
  }

  private void messageMenu(JSONObject m) {
    String text = m.optString("body");
    ui.choose("Use this message", new String[] {"Copy text", "Remember this (save as memory)", "Create task draft", "Create a job draft…", "Discuss with another bot", "Save to the bot folder", "Share to…"}, w -> {
      if (w == 0) copy(text);
      else if (w == 1) {
        try {
          app.memory.add("bot", botId, "", Ui.clip(text, Memory.MAX_BODY), "owner", "active", chatId, m.optLong("id"), "message in “" + app.db.one("SELECT title t FROM chats WHERE id=?", chatId).optString("t") + "”");
          ui.toast("Saved to this bot's memory");
        } catch (IllegalArgumentException e) {
          ui.info("Not saved", e.getMessage() + " Long-press, copy, shorten, then add it in Memory.");
        }
      } else if (w == 2) {
        app.store.task(text.substring(0, Math.min(80, text.length())), text);
        ui.toast("Task draft saved");
      } else if (w == 3) jobsScreen.newJob(botId, chatId, m.optLong("id"), text);
      else if (w == 5) { final String t5 = text; guardOutbound("Save to the bot folder?", "this message", "a file in the bot folder you chose (other apps may be able to read it)", () -> saveToBotFolder(botId, BotFolders.messageName(System.currentTimeMillis(), java.util.TimeZone.getDefault()), "text/markdown", t5.getBytes(java.nio.charset.StandardCharsets.UTF_8))); }
      else if (w == 6) share("VictorBots message", text);
      else {
        List<JSONObject> bots = app.db.rows("SELECT * FROM bots WHERE id!=? ORDER BY id", botId);
        String[] names = new String[bots.size()];
        for (int i = 0; i < names.length; i++) names[i] = bots.get(i).optString("name");
        ui.choose("Choose a specialist", names, n -> {
          leaveConversation();
          botId = bots.get(n).optLong("id");
          chatId = app.store.newChat(botId);
          editUserId = 0;
          // Deliberate text: keep it, and remember it as this new conversation's unsent draft.
          draft = "Review this context and propose the next step:\n\n" + text;
          storeDraft(chatId, draft);
          render();
        });
      }
    });
  }

  private void attachMenu() {
    List<String> items = new ArrayList<>(Arrays.asList("Choose files (text, source, logs, images)…"));
    items.add("Read from a repository connector…");
    ui.choose("Attach", items.toArray(new String[0]), w -> {
      if (w == 0) {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        startActivityForResult(i, ATTACH);
      } else more.connectorAttach(botId, (name, text) -> {
        PromptBuilder.Attachment a = new PromptBuilder.Attachment();
        a.name = name;
        a.text = text;
        Attachments.Result r = new Attachments.Result();
        r.name = name;
        r.kind = "text";
        r.size = text.length();
        r.sha256 = Attachments.sha(text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        r.text = text;
        pending.add(a);
        pendingMeta.add(r);
        render();
      });
    });
  }

  private void send() {
    String input = composer.getText().toString().trim();
    if (input.isEmpty()) return;
    if (attachReading > 0) {
      ui.toast("Still reading the attached files. Send again in a moment.");
      return;
    }
    if (editUserId != 0) {
      ChatHistory.Replacement r = ChatHistory.forEdit(ChatHistory.from(app.db.rows("SELECT * FROM messages WHERE chat=? ORDER BY id", chatId)), editUserId, input);
      if (r == null) {
        editUserId = 0;
        ui.info("Cannot edit any more", "The conversation changed, so that message can no longer be replaced. Nothing was sent. Your text is still in the box; send it as a new message if you want.");
        draft = input;
        render();
        return;
      }
      doSend(input, 0, false, true, r);
      return;
    }
    doSend(input, 0, false, true);
  }

  private void doSend(String input, long profileOverride, boolean confirmedCloud, boolean askConfirm) {
    doSend(input, profileOverride, confirmedCloud, askConfirm, null);
  }

  /** @param confirmedCloud true only when this exact request was confirmed in a dialog naming the destination */
  private void doSend(String input, long requestedOverride, boolean confirmedCloud, boolean askConfirm, ChatHistory.Replacement replace) {
    // An explicit one-off override (fallback retry) wins; otherwise this chat's own pick, if any.
    final long profileOverride = requestedOverride != 0 ? requestedOverride : ChatProvider.route(app.db, chatId, botId);
    try {
      JSONObject bot = app.store.bot(botId);
      Skills.Expansion ex = Skills.expand(app.db, input, availableRequirements());
      String text = ex.text;
      Gateway.Plan plan = app.gateway.plan(botId, profileOverride, Policy.Purpose.CHAT, confirmedCloud, "");
      if (plan.profile == null) throw new IllegalStateException("No provider profile exists. Open More → Providers.");
      if (!plan.decision.allowed) {
        if (app.profiles.globalMode() == Policy.Mode.PC_PREFERRED && plan.profile.kind != Policy.Kind.PC && !confirmedCloud) {
          ui.confirm("Use " + (plan.profile.kind == Policy.Kind.CLOUD ? "a cloud provider" : "DroidCommand") + " for this one message?", "Your policy keeps work on your PC first. This message would go to " + Diagnostics.destination(plan.profile) + ". Only this request.", "Send this one", () -> doSend(input, profileOverride, true, false, replace));
          return;
        }
        throw new IllegalStateException(plan.decision.reason);
      }
      JSONObject chatRow = app.db.one("SELECT * FROM chats WHERE id=?", chatId);
      if (plan.profile.kind == Policy.Kind.DROIDCOMMAND) {
        sendViaDroidCommand(bot, chatRow, text, input, plan, replace);
        return;
      }
      if (plan.model.isEmpty()) throw new IllegalStateException("No model is set. Open the bot menu → Edit bot, or More → Providers.");
      PromptBuilder.Built built = new PromptBuilder(app.db, app.memory).withImages(app.chatImages).build(bot, chatRow, plan.profile, text, pending, "", replace == null ? null : replace.ids);
      if (!pendingImages(built).isEmpty() && !plan.profile.images()) throw new IllegalStateException("This provider profile is not set up for images. Turn on image input in the profile only if the model supports it.");
      StringBuilder msg = new StringBuilder();
      msg.append("To: ").append(Diagnostics.destination(plan.profile)).append("\nModel: ").append(plan.model).append("\nPolicy: ").append(plan.mode.label).append("\n\n");
      msg.append(built.plan.summary()).append(".\n");
      msg.append(Memory.reviewPreview(built.memory)).append("\n");
      if (built.summaryUsed) msg.append("Includes a model-generated summary of earlier turns.\n");
      if (!ex.used.isEmpty()) msg.append("Skill: ").append(ex.used.get(0).name).append(" v").append(ex.used.get(0).version).append(" (adds instructions only; grants nothing).\n");
      if (!ex.unmet.isEmpty()) msg.append("Skill needs ").append(ex.unmet).append(" which is not available now; it will run as plain text.\n");
      if (!pending.isEmpty()) msg.append(pending.size()).append(" attached file(s) sent as quoted data.\n");
      List<ToolLoop.Binding> toolBindings = ToolLoop.bindings(app.db, botId);
      if (!toolBindings.isEmpty()) {
        StringBuilder tn = new StringBuilder();
        boolean web = false, mcp = false;
        for (ToolLoop.Binding b : toolBindings) {
          boolean w = WebSearch.CONNECTOR.equals(b.connector);
          web |= w;
          boolean m = b.connector.startsWith(McpTools.PREFIX);
          mcp |= m;
          tn.append(tn.length() > 0 ? ", " : "").append(w ? "web search" : m ? "MCP server “" + b.connector.substring(McpTools.PREFIX.length()) + "”" : b.connector);
        }
        if (plan.profile.toolsEnabled()) {
          msg.append("\nThe bot may use ").append(tn).append(" (up to ").append(ToolLoop.MAX_CALLS).append(" calls). What it gets back is sent to ").append(Hosts.host(plan.profile.base)).append(".\n");
          if (mcp) msg.append("MCP tools ask you before each call unless you allowed a read-only tool without asking. Keep this screen open to answer.\n");
          if (web) {
            WebSearch.Config wc = WebSearch.load(app.kv);
            msg.append(wc.engine == WebSearch.Engine.OFF ? "Web search is switched off on this phone, so the bot cannot search.\n" : "Search words the bot writes go to " + wc.describe() + ".\n");
          }
        }
        else msg.append("\nTool use is off for this provider profile, so the bot cannot call ").append(tn).append(". Turn on tool calls in the profile to allow it.\n");
      }
      // Visible job routing preview (#139): read-only; adds destination, paid-cloud and budget lines to this dialog.
      JobRoutePreview.Preview routePreview = JobRoutePreview.preview(app.db, app.gateway, app.kv, botId, profileOverride, null);
      msg.append("\nRoute preview (nothing is sent by showing this):\n").append(String.join("\n", routePreview.lines())).append("\n");
      if (plan.profile.kind == Policy.Kind.CLOUD) {
        msg.append("\nYour provider may charge for usage.");
        CloudBudget.Status budget = CloudBudget.status(app.db, app.kv, System.currentTimeMillis());
        if (budget.blocked()) throw new IllegalStateException(CloudBudget.blockedNotice(budget));
        if (budget.level() == CloudBudget.Level.WARN) msg.append("\n\n").append(CloudBudget.warning(budget));
      }
      Runnable go = () -> {
        try {
          if (app.db.count("SELECT COUNT(*) n FROM messages WHERE chat=? AND status='pending'", chatId) > 0) return;
          boolean wasEdit = replace != null && editUserId != 0;
          if (replace != null) {
            ChatHistory.apply(app.db, chatId, replace);
            editUserId = 0;
          }
          long userMsg = app.store.message(chatId, "user", input, "done");
          for (int i = 0; i < pending.size(); i++) saveAttachment(userMsg, pendingMeta.get(i));
          app.db.update("UPDATE chats SET title=? WHERE id=? AND title='New conversation'", Ui.clip(input, 65), chatId);
          long reply = app.store.message(chatId, "system", "Waiting for " + plan.profile.name + "…", "pending");
          draft = afterSend(replace != null, wasEdit);
          pending.clear();
          pendingMeta.clear();
          app.ask(reply, botId, built.plan.turns, Policy.Purpose.CHAT, confirmedCloud, profileOverride, plan.profile.streaming(), plan);
          render();
        } catch (Exception e) {
          error(e);
        }
      };
      OutsideContent.Taint outside = OutsideContent.of(app.db, app.kv, chatId, input);
      String sendWhat = "this message, recent chat, bot instructions, approved memory and attachments";
      if (outside.active()) {
        List<ToolLoop.Binding> tb = ToolLoop.bindings(app.db, botId);
        if (!tb.isEmpty() && plan.profile.toolsEnabled()) msg.append("\nThis confirmation also covers the tool calls of this one reply.\n");
        msg.append("\n").append(OutsideContent.warning(outside, sendWhat, Diagnostics.destination(plan.profile)));
      }
      Runnable guarded = () -> {
        OutsideContent.sent(app.db, app.kv, chatId, input);
        go.run();
      };
      if (outside.active()) ui.confirmEscalated("Send to " + Hosts.host(plan.profile.base) + "?", msg.toString(), "Send", guarded);
      else if (askConfirm || plan.profile.kind == Policy.Kind.CLOUD) ui.confirm("Send to " + Hosts.host(plan.profile.base) + "?", msg.toString(), "Send", go);
      else go.run();
    } catch (Exception e) {
      error(e);
    }
  }

  private List<String> pendingImages(PromptBuilder.Built b) {
    List<String> out = new ArrayList<>();
    for (PromptBuilder.Attachment a : pending) out.addAll(a.images);
    return out;
  }

  private Set<String> availableRequirements() {
    Set<String> s = new HashSet<>(Arrays.asList("files.attach"));
    Profile pc = app.profiles.runnerProfile();
    if (pc != null && app.profiles.runnerReady(pc)) {
      s.add("pc.runner");
      s.add("pc.repo.read");
    }
    return s;
  }

  private void saveAttachment(long msg, Attachments.Result r) {
    long id = app.db.insert("INSERT INTO attachments(message,name,mime,size,sha256,kind,body,truncated) VALUES(?,?,?,?,?,?,?,?)", msg, r.name, r.mime == null ? "" : r.mime, r.size, r.sha256, r.kind, r.kind.equals("text") ? r.text : "", r.truncated ? 1 : 0);
    OutsideContent.markChat(app.db, chatId, OutsideContent.connectorName(r.name) ? OutsideContent.CONNECTOR_FILE : OutsideContent.FILES);
    if (r.kind.equals("image") && !r.dataUri.isEmpty()) {
      String uri = r.dataUri;
      app.runAsync(() -> {
        try {
          ChatImages.save(app.chatImages, app.db, id, uri); // kept privately so a follow-up can show it again
        } catch (IOException e) {
          // not kept: a later question simply does not include this image, and says so to the model
        }
      });
    }
  }

  /** DroidCommand answers only after its own consent screen; it is never used for unattended work. */
  /** Verifies DroidCommand's pinned certificate immediately before building any COMPANION_ASSIST intent. */
  private Intent verifiedDcaRequest(List<Rules.Turn> turns, String asked) throws Exception {
    DcaBridge.verify(this, prefs.getString("pin", DcaBridge.DEBUG_PIN));
    return DcaBridge.request(turns, asked);
  }

  /** Launches one queued Compare mode request through DroidCommand (never two at once). */
  void launchCompareDca(long botIdForCompare, List<Rules.Turn> turns, String asked) throws Exception {
    if (dcaBusy()) throw new IllegalStateException("A DroidCommand request is already pending. Finish it first.");
    Intent request = verifiedDcaRequest(turns, asked == null ? "" : asked);
    dcaCompareBot = botIdForCompare;
    dcaCompareAsked = asked == null ? "" : asked;
    try {
      startActivityForResult(request, DCA_COMPARE);
    } catch (Exception e) {
      dcaCompareBot = 0;
      dcaCompareAsked = "";
      throw new IllegalStateException("DroidCommand companion interface could not be opened. Install a compatible build.");
    }
  }

  private void sendViaDroidCommand(JSONObject bot, JSONObject chatRow, String text, String input, Gateway.Plan plan, ChatHistory.Replacement replace) throws Exception {
    if (dcaBusy()) throw new IllegalStateException("A DroidCommand request is already pending. Finish it or stop waiting in its conversation first.");
    final String asked = bot.optString("dca_model");
    List<Memory.Item> selectedMemory = app.memory.retrieve(botId, bot.optString("project"), text, app.memory.budgetTokens(), 3.0);
    List<Rules.Turn> turns = Rules.context(app.store.history(chatId, replace == null ? null : replace.ids), PromptVars.expand(bot.optString("instructions"), bot.optString("name"), asked) + Memory.block(selectedMemory), text);
    Intent request = verifiedDcaRequest(turns, asked);
    String modelLine = asked.isEmpty() ? "DroidCommand decides which model and where text goes." : "This bot asks DroidCommand for the model “" + dcaCache().labelOrId(asked) + "”; DroidCommand decides where text goes and may refuse.";
    OutsideContent.Taint outsideDca = OutsideContent.of(app.db, app.kv, chatId, input);
    String dcaRoute = "\n\nRoute preview (nothing is sent by showing this):\n" + String.join("\n", JobRoutePreview.preview(app.db, app.gateway, app.kv, botId, ChatProvider.route(app.db, chatId, botId), null).lines());
    String dcaMsg = "This sends the bot instructions, approved memory and recent chat (character-budgeted, up to 60,000 characters; DroidCommand reports no token counts) to DroidCommand. DroidCommand then asks you to Allow. " + modelLine + " VictorBots cannot verify that destination.\n\nPolicy: " + plan.mode.label + "\n\n" + Memory.reviewPreview(selectedMemory) + dcaRoute;
    Runnable dcaSend = () -> {
      try {
        if (app.store.pending(chatId)) return;
        OutsideContent.sent(app.db, app.kv, chatId, input);
        boolean wasEdit = replace != null && editUserId != 0;
        if (replace != null) {
          ChatHistory.apply(app.db, chatId, replace);
          editUserId = 0;
        }
        app.store.message(chatId, "user", input, "done");
        app.db.update("UPDATE chats SET title=? WHERE id=? AND title='New conversation'", Ui.clip(input, 65), chatId);
        long reply = app.store.message(chatId, "system", "Waiting for DroidCommand consent…", "pending");
        draft = afterSend(replace != null, wasEdit);
        prefs.edit().putLong("dca_reply", reply).putLong("dca_chat", chatId).putString("dca_asked", asked).commit();
        try {
          startActivityForResult(request, DCA);
        } catch (Exception e) {
          prefs.edit().remove("dca_reply").remove("dca_chat").apply();
          app.store.finish(reply, "DroidCommand companion interface could not be opened. Install a compatible build.", false);
          throw e;
        }
        render();
      } catch (Exception e) {
        error(e);
      }
    };
    if (outsideDca.active()) ui.confirmEscalated("Send to DroidCommand AI?", dcaMsg + "\n\n" + OutsideContent.warning(outsideDca, "this message, recent chat, bot instructions and approved memory", "DroidCommand AI on this phone (which decides where text goes)"), "Send", dcaSend);
    else ui.confirm("Send to DroidCommand AI?", dcaMsg, "Send", dcaSend);
  }


  // ---- Outside-content send confirmation guard (OutsideContent) ----

  /** Outside content of the open conversation, counting a shared-in draft still in the composer. */
  OutsideContent.Taint outsideTaint() {
    if (chatId == 0) return new OutsideContent.Taint();
    String shown = composer != null ? composer.getText().toString() : draft;
    return OutsideContent.of(app.db, app.kv, chatId, shown);
  }

  /** Existing confirmation, escalated with the outside-content warning (Deny default) when the chat is tainted. */
  void confirmOutbound(String title, String msg, String yes, String what, String where, Runnable go) {
    OutsideContent.Taint t = outsideTaint();
    if (t.active()) ui.confirmEscalated(title, msg + "\n\n" + OutsideContent.warning(t, what, where), yes, go);
    else ui.confirm(title, msg, yes, go);
  }

  /** Action that used to send without asking: unchanged for clean chats, asks first (Deny default) when tainted. */
  void guardOutbound(String title, String what, String where, Runnable go) {
    OutsideContent.Taint t = outsideTaint();
    if (t.active()) ui.confirmDeny(title, OutsideContent.askText(t, what, where), "Allow once", go, null);
    else go.run();
  }

  private void copy(String s) {
    copyText(s, "Text");
  }

  void copyText(String s, String what) {
    guardOutbound("Copy to the clipboard?", "this " + what.toLowerCase(Locale.ROOT) + " (other apps and keyboards may read the clipboard)", "the phone's clipboard", () -> {
      ((ClipboardManager) getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("VictorBots", s));
      ui.toast(what + " copied to clipboard");
    });
  }

  // ---------------------------------------------------------------- results
  @Override
  protected void onActivityResult(int request, int result, Intent data) {
    super.onActivityResult(request, result, data);
    try {
      if (request == DCA) {
        long reply = prefs.getLong("dca_reply", 0);
        String asked = prefs.getString("dca_asked", "");
        prefs.edit().remove("dca_reply").remove("dca_chat").remove("dca_asked").apply();
        if (reply != 0) {
          if (result == RESULT_OK) {
            try {
              DcaBridge.verify(this, prefs.getString("pin", DcaBridge.DEBUG_PIN));
              DcaModels.Assist a = DcaBridge.reply(data);
              if (a.kind == DcaModels.Kind.OK) {
                app.store.finish(reply, a.text, true, DcaModels.replyMeta(asked, a.modelUsed));
                app.gateway.logDroidCommand(botId, Policy.Purpose.CHAT, true, "");
                prefs.edit().putBoolean("dca_verified", true).apply();
              } else {
                app.store.finish(reply, a.message, false);
                app.gateway.logDroidCommand(botId, Policy.Purpose.CHAT, false, a.kind == DcaModels.Kind.UNKNOWN_MODEL ? "unknown model" : a.kind == DcaModels.Kind.POLICY ? "model choice off by policy" : "bad reply");
                if (a.kind == DcaModels.Kind.UNKNOWN_MODEL || a.kind == DcaModels.Kind.POLICY) offerDcaModelFix(a.kind);
              }
            } catch (Exception e) {
              app.store.finish(reply, e.getMessage(), false);
              app.gateway.logDroidCommand(botId, Policy.Purpose.CHAT, false, "bad reply");
            }
          } else {
            app.store.finish(reply, "DroidCommand cancelled or refused this request. Check VictorBots registration, signing pin, and consent (More → Connect DroidCommand walks through each). No action was executed by this chat.", false);
            app.gateway.logDroidCommand(botId, Policy.Purpose.CHAT, false, "cancelled");
          }
        }
      } else if (request == DCA_COMPARE) {
        long cb = dcaCompareBot;
        dcaCompareBot = 0;
        dcaCompareAsked = "";
        if (cb != 0) {
          if (result == RESULT_OK) {
            try {
              DcaBridge.verify(this, prefs.getString("pin", DcaBridge.DEBUG_PIN));
              DcaModels.Assist a = DcaBridge.reply(data);
              if (a.kind == DcaModels.Kind.OK) {
                app.gateway.logDroidCommand(cb, Policy.Purpose.CHAT, true, "");
                prefs.edit().putBoolean("dca_verified", true).apply();
                more.onCompareDcaResult(true, a.text, a.modelUsed, "");
              } else {
                app.gateway.logDroidCommand(cb, Policy.Purpose.CHAT, false, a.kind == DcaModels.Kind.UNKNOWN_MODEL ? "unknown model" : a.kind == DcaModels.Kind.POLICY ? "model choice off by policy" : "bad reply");
                more.onCompareDcaResult(false, "", "", a.message);
              }
            } catch (Exception e) {
              app.gateway.logDroidCommand(cb, Policy.Purpose.CHAT, false, "bad reply");
              more.onCompareDcaResult(false, "", "", e.getMessage());
            }
          } else {
            app.gateway.logDroidCommand(cb, Policy.Purpose.CHAT, false, "cancelled");
            more.onCompareDcaResult(false, "", "", "DroidCommand cancelled or refused this request.");
          }
        }
      } else if (request == DCA_MODELS) onDcaModels(result, data);
      else if (request == DCA_TEST) connect.onTestResult(result, data);
      else if (request == VOICE) onDictation(result, data);
      else if (request == DCA_EXEC) jobsScreen.onDcaResult(result, data);
      else if (result == RESULT_OK && data != null) {
        if (request == EXPORT && data.getData() != null) {
          Uri dest = data.getData();
          offMain("Exporting…", () -> {
            try (OutputStream out = getContentResolver().openOutputStream(dest, "wt")) {
              if (out == null) throw new IOException("Could not open export destination.");
              out.write(Backup.export(app.db).toString(2).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            }
            return true;
          }, ok -> ui.toast("Workspace exported (no keys or tokens included)"), this::error);
        } else if (request == IMAGE && data.getData() != null) {
          Uri picked = data.getData();
          long bot = imageBot;
          offMain("Saving the avatar…", () -> {
            saveAvatar(picked, bot);
            return true;
          }, ok -> ui.toast("Avatar updated"), this::error);
        } else if (request == ATTACH) handleAttach(data);
        else if (request == BOT_FOLDER && data.getData() != null) {
          BotFolderAccess.accept(this, prefs, data.getData());
          ui.toast("Bot folder chosen");
        }
        else if (request == IMPORT && data.getData() != null) {
          Uri picked = data.getData();
          offMain("Reading the backup…", () -> readBounded(picked, Backup.MAX_BYTES), more::importChosen, this::error);
        }
        else if (request == CARD && data.getData() != null) {
          Uri picked = data.getData();
          offMain("Reading the card…", () -> CardScreen.read(readBoundedBytes(picked, CharacterCard.MAX_FILE)), more::cardFile, e -> more.cardReadFailed(e.getMessage()));
        }
        else if (request == SAVE_ARTIFACT && data.getData() != null && artifactToSave != null) {
          Uri dest = data.getData();
          byte[] bytes = artifactToSave;
          artifactToSave = null;
          offMain("Saving…", () -> {
            try (OutputStream out = getContentResolver().openOutputStream(dest, "wt")) {
              if (out == null) throw new IOException("Could not open the destination.");
              out.write(bytes);
            }
            return true;
          }, ok -> ui.toast("Saved"), this::error);
        }
      }
    } catch (Exception e) {
      error(e);
    }
    render();
  }

  @Override
  public void onRequestPermissionsResult(int request, String[] permissions, int[] grant) {
    super.onRequestPermissionsResult(request, permissions, grant);
    if (request != RoutineAlerts.REQUEST) return;
    boolean ok = grant != null && grant.length > 0 && grant[0] == android.content.pm.PackageManager.PERMISSION_GRANTED;
    if (!ok) {
      ui.info("Notifications not allowed", "The routine itself is unchanged. You can allow notifications later in Android settings, or switch them off on the Routines screen.");
    }
    render();
  }

  // ---------------------------------------------------------------- per-bot folders
  /** Writes a new file into this bot's own folder, or explains why nothing was written. */
  public void saveToBotFolder(long bot, String name, String mime, byte[] data) {
    BotFolders.State s = BotFolderAccess.state(this, prefs);
    if (s != BotFolders.State.OK) {
      ui.confirm(s == BotFolders.State.REVOKED ? "Folder access was removed" : "No bot folder chosen", BotFolders.describe(s), "Open Bot folders", () -> go("More", "folders", 0));
      return;
    }
    JSONObject b;
    try {
      b = app.store.bot(bot);
    } catch (IllegalArgumentException e) {
      ui.info("Not saved", "This file has no bot to save it under. Use Save a copy… instead.");
      return;
    }
    final String botName = b.optString("name"), uid = b.optString("uid");
    app.runAsync(() -> {
      try {
        String where = BotFolderAccess.write(this, prefs, botName, uid, name, mime, data);
        runOnUiThread(() -> ui.toast("Saved to " + where));
      } catch (Exception e) {
        runOnUiThread(() -> ui.info("Not saved", String.valueOf(e.getMessage())));
      }
    });
  }

  /** Markdown of the open conversation (direct or team), redacted unless the owner chose otherwise. Reads no keys or avatar images. */
  String chatMarkdown(boolean redact) {
    JSONObject chat = app.db.one("SELECT title,kind FROM chats WHERE id=?", chatId);
    boolean team = chat != null && "team".equals(chat.optString("kind"));
    String title = chat == null ? "" : chat.optString("title");
    String name = "", symbol = "";
    List<String> members = new ArrayList<>();
    Map<Long, String> authors = new HashMap<>();
    if (team) {
      for (JSONObject b : app.db.rows("SELECT b.id,b.name FROM chat_members m JOIN bots b ON b.id=m.bot WHERE m.chat=? ORDER BY b.name", chatId)) {
        members.add(b.optString("name"));
        authors.put(b.optLong("id"), b.optString("name"));
      }
      for (JSONObject b : app.db.rows("SELECT id,name FROM bots")) authors.put(b.optLong("id"), b.optString("name"));
    } else if (botId != 0) {
      JSONObject b = app.store.bot(botId);
      name = b.optString("name");
      symbol = b.optString("avatar");
    }
    List<ChatExport.Turn> turns = ChatExport.from(app.db.rows("SELECT id,role,status,kind,body,created,author,meta FROM messages WHERE chat=? ORDER BY id", chatId));
    return ChatExport.markdown(new ChatExport.Chat(title, name, symbol, team, members), turns, authors, System.currentTimeMillis(), java.util.TimeZone.getDefault(), redact);
  }

  /** ⋮ → Export as Markdown (redacted)…: choose delivery, then redaction (redacted is the default choice). */
  void exportMarkdownMenu() {
    boolean team = botId == 0;
    String[] opts = team
        ? new String[] {"Copy Markdown", "Share Markdown as text"}
        : new String[] {"Copy Markdown", "Share Markdown as text", "Save .md to the bot folder"};
    ui.choose("Export as Markdown", opts, w -> ui.choose("Redaction", new String[] {"Redacted (recommended): hide secrets", "Not redacted: keep the text exactly as written"}, k -> {
      String md = chatMarkdown(k == 0);
      String label = k == 0 ? "Markdown (redacted)" : "Markdown (not redacted)";
      if (w == 0) copyText(md, label);
      else if (w == 1) shareMarkdown(label, md);
      else saveMarkdownToBotFolder(md, label);
    }));
  }

  void shareMarkdown(String label, String md) {
    guardOutbound("Share this " + label + "?", "this conversation as " + label, "the app you pick in the Android share sheet", () -> {
      try {
        startActivity(BotFolderAccess.shareText("VictorBots conversation (" + label + ")", md));
      } catch (android.content.ActivityNotFoundException e) {
        ui.info("Nothing to share to", "No app on this phone accepts shared text.");
      }
    });
  }

  private void saveMarkdownToBotFolder(String md, String label) {
    String title = app.db.one("SELECT title t FROM chats WHERE id=?", chatId).optString("t");
    guardOutbound("Save this conversation to the bot folder?", "this conversation as " + label, "a file in the bot folder you chose (other apps may be able to read it)", () -> saveToBotFolder(botId, ChatExport.fileName(title, System.currentTimeMillis(), java.util.TimeZone.getDefault()), "text/markdown", md.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
  }

  void share(String subject, String text) {
    guardOutbound("Share this text?", "this text", "the app you pick in the Android share sheet", () -> {
      try {
        startActivity(BotFolderAccess.shareText(subject, text));
      } catch (android.content.ActivityNotFoundException e) {
        ui.info("Nothing to share to", "No app on this phone accepts shared text.");
      }
    });
  }

  /** Shares one job artifact as a file: a fresh copy, read-only, with a one-time read grant for the app the owner picks. */
  void shareFile(String name, byte[] data) {
    guardOutbound("Share this file?", "this file", "the app you pick in the Android share sheet", () -> {
      try {
        java.io.File root = new java.io.File(getCacheDir(), ArtifactFiles.DIR);
        ArtifactFiles.prune(root, System.currentTimeMillis(), ArtifactFiles.KEEP_MS);
        String token = ArtifactFiles.newToken();
        String safe = ArtifactFiles.safeName(name);
        java.io.File dir = new java.io.File(root, token);
        if (!dir.mkdirs()) throw new java.io.IOException("Could not prepare the file.");
        try (java.io.FileOutputStream out = new java.io.FileOutputStream(new java.io.File(dir, safe))) {
          out.write(data);
        }
        Uri uri = new Uri.Builder().scheme("content").authority(ArtifactFiles.AUTHORITY).appendPath(token).appendPath(safe).build();
        Intent send = new Intent(Intent.ACTION_SEND).setType(ArtifactFiles.mimeFor(safe)).putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_SUBJECT, ArtifactShare.subject(safe)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        send.setClipData(ClipData.newRawUri(safe, uri));
        startActivity(Intent.createChooser(send, "Share file to…").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
      } catch (android.content.ActivityNotFoundException e) {
        ui.info("Nothing to share to", "No app on this phone accepts this file.");
      } catch (Exception e) {
        ui.info("Could not share the file", String.valueOf(e.getMessage()));
      }
    });
  }

  void chooseBotFolder() {
    try {
      startActivityForResult(BotFolderAccess.picker(), BOT_FOLDER);
    } catch (android.content.ActivityNotFoundException e) {
      ui.info("No folder picker", "This phone has no system folder picker, so bot folders cannot be used.");
    }
  }

  public void saveArtifactBytes(byte[] data, String name) {
    artifactToSave = data;
    startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/octet-stream").addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE, name), SAVE_ARTIFACT);
  }

  /**
   * Runs file work for a picker result on a background thread, then hands its result to the UI thread.
   * Nothing is shown if this screen has closed meanwhile; an error goes to {@code failed}.
   */
  <T> void offMain(String busy, java.util.concurrent.Callable<T> work, java.util.function.Consumer<T> done, java.util.function.Consumer<Exception> failed) {
    ui.toast(busy);
    app.runAsync(() -> {
      T result = null;
      Exception error = null;
      try {
        result = work.call();
      } catch (Exception e) {
        error = e;
      } catch (OutOfMemoryError e) {
        error = new IOException("The file is too large for this phone's memory.");
      }
      T r = result;
      Exception x = error;
      runOnUiThread(() -> {
        if (isFinishing() || isDestroyed()) return;
        if (x != null) failed.accept(x);
        else done.accept(r);
        render();
      });
    });
  }

  private String readBounded(Uri uri, int max) throws IOException {
    return new String(readBoundedBytes(uri, max), java.nio.charset.StandardCharsets.UTF_8);
  }

  /** Reads a picked document once, refusing more than {@code max} bytes. No lasting access is taken. */
  private byte[] readBoundedBytes(Uri uri, int max) throws IOException {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    try (InputStream in = getContentResolver().openInputStream(uri)) {
      if (in == null) throw new IOException("Cannot open the file.");
      byte[] b = new byte[8192];
      int n;
      while ((n = in.read(b)) != -1) {
        if (out.size() + n > max) throw new IOException("The file is larger than " + (max / 1048576) + " MB.");
        out.write(b, 0, n);
      }
    }
    return out.toByteArray();
  }

  /** One MCP tool call to allow or refuse; answered exactly once (a dismissed dialog is a refusal). */
  private void showToolPrompt(String server, String tool, String args, java.util.function.Consumer<Boolean> answer) {
    java.util.concurrent.atomic.AtomicBoolean answered = new java.util.concurrent.atomic.AtomicBoolean(false);
    java.util.function.Consumer<Boolean> once = yes -> {
      if (answered.compareAndSet(false, true)) answer.accept(yes);
    };
    McpTools.Server s = McpTools.server(app.kv, server);
    String where = s == null ? server : server + " (" + s.host() + ")";
    String msg = "The bot wants to run “" + tool + "” on the MCP server " + where + ".\n\nArguments, exactly as they will be sent:\n" + Ui.clip(args, 3000) + "\n\nWhat the tool returns goes to the bot's model provider. Nothing runs unless you tap Run once.";
    OutsideContent.Taint outsideTool = outsideTaint();
    if (outsideTool.active()) msg += "\n\n" + OutsideContent.warning(outsideTool, "the arguments above", "the MCP server " + where);
    AlertDialog d = new AlertDialog.Builder(this).setTitle("Run this tool?").setMessage(msg)
        .setNegativeButton(outsideTool.active() ? "Deny" : "Don't run", (x, w) -> once.accept(false))
        .setPositiveButton("Run once", (x, w) -> once.accept(true))
        .setOnCancelListener(x -> once.accept(false))
        .setOnDismissListener(x -> once.accept(false))
        .create();
    d.show();
    if (outsideTool.active() && d.getButton(AlertDialog.BUTTON_NEGATIVE) != null) d.getButton(AlertDialog.BUTTON_NEGATIVE).requestFocus();
  }

  /** Files picked but still being read on a background thread; sending waits until this is 0. */
  private int attachReading;

  /**
   * Reads picked files off the UI thread (up to {@link Attachments#MAX_SCAN_BYTES} each), shrinking
   * images on the way, then adds them to this chat's pending list on the UI thread.
   */
  private void handleAttach(Intent data) {
    List<Uri> uris = new ArrayList<>();
    if (data.getClipData() != null) for (int i = 0; i < data.getClipData().getItemCount(); i++) uris.add(data.getClipData().getItemAt(i).getUri());
    else if (data.getData() != null) uris.add(data.getData());
    if (uris.isEmpty()) return;
    final long forChat = chatId;
    final int room = Math.max(0, Attachments.MAX_FILES - pending.size() - attachReading);
    final List<Uri> take = new ArrayList<>(uris.subList(0, Math.min(room, uris.size())));
    final int skipped = uris.size() - take.size();
    if (take.isEmpty()) {
      ui.info("Some files were not attached", "• Only " + Attachments.MAX_FILES + " files per message.\n");
      return;
    }
    attachReading += take.size();
    ui.toast(take.size() == 1 ? "Reading the file…" : "Reading " + take.size() + " files…");
    app.runAsync(() -> {
      List<Attachments.Result> results = new ArrayList<>();
      StringBuilder refused = new StringBuilder();
      Attachments.Shrinker shrink = new ImageShrink();
      for (Uri u : take) {
        try {
          String name = displayName(u);
          Attachments.Result r;
          try (InputStream in = getContentResolver().openInputStream(u)) {
            if (in == null) throw new IOException("Cannot open the file.");
            r = Attachments.read(name, in, shrink);
          }
          if (r.kind.equals("unsupported")) refused.append("• ").append(r.name).append(": ").append(r.reason).append('\n');
          else results.add(r);
        } catch (Exception | OutOfMemoryError e) {
          refused.append("• ").append(u.getLastPathSegment()).append(": could not be read.\n");
        }
      }
      if (skipped > 0) refused.append("• Only ").append(Attachments.MAX_FILES).append(" files per message.\n");
      runOnUiThread(() -> {
        attachReading -= take.size();
        if (isFinishing() || isDestroyed()) return;
        if (chatId != forChat) {
          ui.info("Files not attached", "You left that conversation before the files were read. Attach them again there.");
          render();
          return;
        }
        for (Attachments.Result r : results) {
          PromptBuilder.Attachment a = new PromptBuilder.Attachment();
          a.name = r.name;
          a.text = r.text;
          a.truncated = r.truncated;
          if (r.kind.equals("image")) a.images.add(r.dataUri);
          pending.add(a);
          pendingMeta.add(r);
        }
        if (refused.length() > 0) ui.info("Some files were not attached", refused.toString());
        render();
      });
    });
  }

  private String displayName(Uri u) {
    try (android.database.Cursor c = getContentResolver().query(u, new String[] {android.provider.OpenableColumns.DISPLAY_NAME}, null, null, null)) {
      if (c != null && c.moveToFirst()) return Attachments.cleanName(c.getString(0));
    } catch (RuntimeException ignored) {
    }
    return "file";
  }

  private void saveAvatar(Uri uri, long id) throws Exception {
    ByteArrayOutputStream data = new ByteArrayOutputStream();
    try (InputStream in = getContentResolver().openInputStream(uri)) {
      if (in == null) throw new IOException("Cannot open image");
      byte[] b = new byte[8192];
      int n;
      while ((n = in.read(b)) != -1) {
        if (data.size() + n > 8 * 1024 * 1024) throw new IOException("Choose an image under 8 MB.");
        data.write(b, 0, n);
      }
    }
    saveAvatarBytes(data.toByteArray(), id);
  }

  /**
   * Shrinks an image to at most 512 pixels and stores it as the bot's avatar (app-private file, never exported). It is
   * decoded and re-encoded, so text chunks in the source (such as a character card) are not kept in the stored file.
   */
  void saveAvatarBytes(byte[] bytes, long id) throws Exception {
    app.store.bot(id);
    if (bytes == null || bytes.length > 8 * 1024 * 1024) throw new IOException("Choose an image under 8 MB.");
    BitmapFactory.Options options = new BitmapFactory.Options();
    options.inJustDecodeBounds = true;
    BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
    if (options.outWidth <= 0 || options.outHeight <= 0) throw new IOException("Unsupported image");
    options.inJustDecodeBounds = false;
    options.inSampleSize = 1;
    while (Math.max(options.outWidth, options.outHeight) / options.inSampleSize > 512) options.inSampleSize *= 2;
    Bitmap bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
    if (bitmap == null) throw new IOException("Could not decode image");
    String name = "avatar-" + id + ".png";
    try (OutputStream out = new FileOutputStream(new File(getFilesDir(), name))) {
      if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) throw new IOException("Could not save image");
    }
    bitmap.recycle();
    app.db.update("UPDATE bots SET image=? WHERE id=?", name, id);
    PackInstall.markModified(app.db, id);
  }
}
