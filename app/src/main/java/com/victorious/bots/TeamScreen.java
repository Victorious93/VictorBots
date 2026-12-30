package com.victorious.bots;

import android.text.InputType;
import android.view.View;
import android.widget.*;
import java.util.*;
import org.json.JSONException;
import org.json.JSONObject;

/** Team conversations: list, create, participant controls, and the round-based chat. */
final class TeamScreen {
  private final Host h;
  private final Ui ui;
  private final BotApp app;
  private final MarkdownView markdown;
  private EditText composer;
  private String draft = "";
  /** Id of the owner message being edited in the open team chat (0 = none). Sending replaces that whole round. */
  private long editUserId = 0;
  /** Team chat whose composer is (or was last) drawn; 0 = none. Used to restore a stored draft once per entry. */
  private long shownChat = 0;
  private MainActivity act() {
    return (MainActivity) h.act();
  }

  /** Opening a team chat: show its own stored unsent text (the previous team's text was saved and cleared on leaving). */
  void enter(long chatId) {
    shownChat = chatId;
    if (draft.isEmpty() && editUserId == 0) draft = act().storedDraft(chatId);
  }

  /** Leaving a team chat: store its unsent text unless an edit is in progress, then clear it from memory. */
  void leave(long chatId, MainActivity a) {
    captureDraft();
    if (editUserId == 0) a.storeDraft(chatId, draft);
    draft = "";
    editUserId = 0;
    composer = null;
    shownChat = 0;
  }

  /** On pause: keep the open team chat's unsent text. An in-progress edit is not stored. */
  void saveIfNotEditing(long chatId, MainActivity a) {
    captureDraft();
    if (editUserId == 0 && composer != null) a.storeDraft(chatId, draft);
  }

  TeamScreen(Host h) {
    this.h = h;
    this.ui = h.ui();
    this.app = h.app();
    this.markdown = new MarkdownView(ui);
  }

  void list(LinearLayout body) {
    body.addView(ui.text("TEAM CONVERSATIONS", 11, Ui.ACCENT));
    body.addView(ui.heading("Specialists, together.", 30));
    body.addView(ui.text("Bots take turns, never in parallel loops. Every round is capped by turns, tokens and time, and you can stop it. Bots talk in text: what a bot says it did is not evidence. Only a job the backend reports completed is.", 14, Ui.MUTED));
    for (JSONObject c : app.db.rows("SELECT * FROM chats WHERE kind='team' ORDER BY id DESC")) {
      LinearLayout card = ui.card(body);
      Teams.Config cfg = Teams.Config.parse(c.optString("config"));
      card.addView(ui.heading(c.optString("title"), 18));
      StringBuilder names = new StringBuilder();
      for (Mentions.Member m : Teams.members(app.db, c.optLong("id"))) names.append(names.length() == 0 ? "" : ", ").append(m.name).append(m.muted ? " (muted)" : "");
      card.addView(ui.text(names + "\nReply mode: " + cfg.mode.label, 12, Ui.MUTED));
      final long id = c.optLong("id");
      card.addView(ui.button("Open", () -> h.go("Teams", "", 0), false));
      ((Button) card.getChildAt(card.getChildCount() - 1)).setOnClickListener(v -> openChat(id));
      ui.combineRow(card, LayoutMetrics.rowSummary(c.optString("title"), names.toString(), "Reply mode: " + cfg.mode.label, "Opens the team chat"), () -> openChat(id));
    }
    body.addView(ui.button("＋  New team chat", this::create, true));
  }

  private void openChat(long id) {
    ((MainActivity) h.act()).openTeam(id);
  }

  private void create() {
    List<JSONObject> bots = app.db.rows("SELECT id,name FROM bots ORDER BY id");
    LinearLayout f = ui.column();
    f.setPadding(ui.dp(20), ui.dp(12), ui.dp(20), ui.dp(12));
    EditText title = ui.field(f, "Team name", "Release crew", false);
    f.addView(ui.text("Members (2 to 8)", 12, Ui.ACCENT));
    List<CheckBox> boxes = new ArrayList<>();
    for (JSONObject b : bots) {
      CheckBox cb = new CheckBox(h.act());
      cb.setText(b.optString("name"));
      cb.setTextColor(Ui.FG);
      f.addView(cb);
      boxes.add(cb);
    }
    Teams.Mode[] modes = Teams.Mode.values();
    String[] ml = new String[modes.length];
    for (int i = 0; i < ml.length; i++) ml[i] = modes[i].label;
    f.addView(ui.text("Reply mode", 12, Ui.ACCENT));
    Spinner mode = new Spinner(h.act());
    mode.setAdapter(new ArrayAdapter<>(h.act(), android.R.layout.simple_spinner_dropdown_item, ml));
    f.addView(mode);
    f.addView(ui.text("Chief of Staff routing and the developer→QA review use the bots you pick below (first two members are used if you leave them).", 12, Ui.MUTED));
    String[] names = new String[bots.size()];
    for (int i = 0; i < names.length; i++) names[i] = bots.get(i).optString("name");
    Spinner chief = new Spinner(h.act()), dev = new Spinner(h.act()), qa = new Spinner(h.act());
    for (Spinner s : new Spinner[] {chief, dev, qa}) s.setAdapter(new ArrayAdapter<>(h.act(), android.R.layout.simple_spinner_dropdown_item, names));
    qa.setSelection(Math.min(1, names.length - 1));
    f.addView(ui.text("Chief of Staff", 12, Ui.ACCENT));
    f.addView(chief);
    f.addView(ui.text("Developer (answers first in review mode)", 12, Ui.ACCENT));
    f.addView(dev);
    f.addView(ui.text("QA (reviews the developer's answer once)", 12, Ui.ACCENT));
    f.addView(qa);
    ui.form("New team chat", f, "Create", () -> {
      List<Long> ids = new ArrayList<>();
      for (int i = 0; i < boxes.size(); i++) if (boxes.get(i).isChecked()) ids.add(bots.get(i).optLong("id"));
      Teams.Config c = new Teams.Config();
      c.mode = modes[mode.getSelectedItemPosition()];
      c.chiefBot = bots.get(chief.getSelectedItemPosition()).optLong("id");
      c.devBot = bots.get(dev.getSelectedItemPosition()).optLong("id");
      c.qaBot = bots.get(qa.getSelectedItemPosition()).optLong("id");
      if ((c.mode == Teams.Mode.REVIEW) && c.devBot == c.qaBot) throw new IllegalArgumentException("Developer and QA must be different bots.");
      long id = Teams.create(app.db, title.getText().toString(), ids, c);
      openChat(id);
      return true;
    }, null);
  }

  /** A message to scroll to once when this team chat is drawn next (chat search); 0 = none. Never saved. */
  private long focusMessage;

  void focus(long messageId) {
    focusMessage = messageId;
  }

  void chat(LinearLayout page, long chatId) {
    JSONObject chat = app.db.one("SELECT * FROM chats WHERE id=?", chatId);
    if (chat == null) {
      ((MainActivity) h.act()).closeChats();
      return;
    }
    if (shownChat != chatId) {
      // Drawn again after the activity was recreated (rotation, process restart): the team draft is not in the
      // saved-instance bundle, so bring back this team's stored unsent text.
      enter(chatId);
    }
    Teams.Config cfg = Teams.Config.parse(chat.optString("config"));
    List<Mentions.Member> members = Teams.members(app.db, chatId);
    LinearLayout head = ui.row();
    head.addView(ui.iconButton("‹", "Back to conversations", () -> ((MainActivity) h.act()).closeChats()), new LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)));
    LinearLayout t = ui.column();
    t.setPadding(ui.dp(12), 0, ui.dp(8), 0);
    t.addView(ui.heading(chat.optString("title"), 18));
    t.addView(ui.text(cfg.mode.label + " · max " + cfg.maxTurns + " turns · " + cfg.tokenBudget + " tokens · " + cfg.timeBudgetMs / 1000 + " s", 11, Ui.ACCENT));
    String outsideLine = OutsideContent.indicator(OutsideContent.of(app.db, app.kv, chatId));
    if (!outsideLine.isEmpty()) t.addView(ui.text(outsideLine, 10, Ui.WARN));
    head.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
    head.addView(ui.iconButton("⋮", "Team conversation menu", () -> menu(chat, cfg, members)), new LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)));
    page.addView(head);
    StringBuilder who = new StringBuilder("Members: ");
    for (Mentions.Member m : members) who.append(m.name).append(m.muted ? " (muted)" : "").append("  ");
    page.addView(ui.text(who + "\nMention with @Name. " + cfg.mode.explanation, 11, Ui.MUTED));
    LinearLayout messages = ui.column();
    Map<Long, String> names = new HashMap<>();
    for (Mentions.Member m : members) names.put(m.id, m.name);
    List<Jobs.Job> chatJobs = app.jobs.forChat(chatId, 100);
    Map<Long, String> deviceNames = new HashMap<>();
    for (Profile pr : app.profiles.all()) deviceNames.put(pr.id, pr.name);
    for (Jobs.Job j : TeamJobs.waiting(chatJobs)) {
      page.addView(ui.button("Waiting: " + Ui.clip(TeamJobs.line(j, names), 140), () -> h.go("Jobs", "job", j.id), false));
      page.addView(ui.text(TeamJobs.binding(j, names, deviceNames) + " " + TeamJobs.approval(j), 10, Ui.MUTED));
    }
    final boolean running = app.roundRunning(chatId);
    List<JSONObject> items = app.db.rows("SELECT * FROM messages WHERE chat=? AND status!=? ORDER BY id", chatId, ChatHistory.REPLACED);
    // Only the last owner message can be edited or re-run, and not while a round is running or anything is pending.
    final long roundUser = running ? 0 : ChatHistory.teamRoundUserId(ChatHistory.from(items));
    if (editUserId != 0 && editUserId != roundUser) editUserId = 0;
    View focus = null;
    for (JSONObject m : items) {
      boolean user = m.optString("role").equals("user");
      boolean notice = m.optString("kind").equals("notice");
      String status = m.optString("status");
      String raw = m.optString("body");
      LinearLayout b = ui.card(messages);
      if (focusMessage != 0 && m.optLong("id") == focusMessage) focus = b;
      b.setBackground((user ? ui.bg(Ui.USER_BUBBLE, 18, Ui.ACCENT2) : ui.bg(Ui.CARD, 18)));
      long author = m.optLong("author");
      String label = user ? "YOU" : notice ? "NOTICE" : (names.containsKey(author) ? names.get(author).toUpperCase(Locale.ROOT) : "BOT");
      if (status.equals("pending")) label += " · WORKING";
      b.addView(ui.text(label, 10, notice ? Ui.WARN : Ui.ACCENT));
      if (Markdown.renderable(m.optString("role"), status, m.optString("kind"))) {
        markdown.render(b, raw, new MarkdownView.Actions() {
          @Override
          public void copy(String text, String what) {
            ((MainActivity) h.act()).copyText(text, what);
          }

          @Override
          public void openLink(String url, boolean mismatch) {
            ((MainActivity) h.act()).confirmOpenLink(url, mismatch);
          }

          @Override
          public void longPress() {
            teamMessageMenu(m);
          }
        });
      } else {
        TextView body = ui.text(raw, 15, notice ? Ui.MUTED : Ui.FG);
        body.setTextIsSelectable(true);
        body.setOnLongClickListener(v -> {
          teamMessageMenu(m);
          return true;
        });
        b.addView(body);
      }
      try {
        JSONObject meta = new JSONObject(m.optString("meta", "{}"));
        if (meta.has("tokens")) b.addView(ui.text("tokens " + meta.optLong("tokens") + (meta.optBoolean("tokens_estimated") ? " (estimate)" : " (reported)") + " · " + meta.optString("model_requested") + (meta.optLong("latency_ms") > 0 ? " · " + meta.optLong("latency_ms") + " ms" : ""), 10, Ui.MUTED));
      } catch (JSONException ignored) {
      }
      if (!user && !notice && status.equals("done"))
        for (JobProposals.Proposal p : JobProposals.parse(raw))
          b.addView(ui.button("Review proposed job: " + Ui.clip(p.title, 40), () -> ((MainActivity) h.act()).reviewProposal(p, author, chatId, m.optLong("id")), false));
      for (Jobs.Job j : TeamJobs.fromMessage(chatJobs, m.optLong("id"))) {
        TextView line = ui.text(TeamJobs.line(j, names) + " " + TeamJobs.action(j), 11, j.state == Jobs.State.UNKNOWN || j.state == Jobs.State.FAILED ? Ui.WARN : Ui.MUTED);
        line.setOnClickListener(v -> h.go("Jobs", "job", j.id));
        b.addView(line);
      }
      if (!status.equals("pending")) {
        LinearLayout row = ui.row();
        row.addView(ui.chip("Copy", "Copy this message", () -> ((MainActivity) h.act()).copyText(raw, "Message")));
        if (user && m.optLong("id") == roundUser) {
          row.addView(ui.chip("Run round again", "Ask the team again and replace this round's replies", () -> runAgain(chatId)));
          if (editUserId != roundUser) row.addView(ui.chip("Edit & resend", "Edit your last message and resend it", () -> startEdit(chatId, m)));
        }
        if (!user && !notice && status.equals("done") && Voice.readAloudOn(app.kv)) row.addView(ui.chip("Read aloud", "Read this reply aloud", () -> ((MainActivity) h.act()).readAloud(raw)));
        b.addView(row);
      }
    }
    ScrollView sv = ui.scroll(messages);
    page.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));
    if (focusMessage != 0 && focus == null) ui.toast("That message is no longer shown in this chat");
    focusMessage = 0;
    if (focus != null) {
      View target = focus;
      Ui.markFound(ui, target);
      sv.post(() -> sv.scrollTo(0, Math.max(0, target.getTop() - ui.dp(12))));
    } else {
      sv.post(() -> sv.fullScroll(View.FOCUS_DOWN));
    }
    JSONObject round = app.db.one("SELECT * FROM rounds WHERE chat=? ORDER BY id DESC LIMIT 1", chatId);
    if (running) page.addView(ui.button("■  Stop this round", () -> {
      app.stopRound(chatId);
      offerJobStop(chatId);
    }, false));
    else if (!TeamJobs.waiting(app.jobs.forChat(chatId, 100)).isEmpty())
      page.addView(ui.button("■  Stop this chat's jobs", () -> offerJobStop(chatId), false));
    else if (round != null) page.addView(ui.text("Last round: " + round.optString("state") + (round.optString("reason").isEmpty() ? "" : " — " + round.optString("reason")) + " · " + round.optLong("turns") + " turns · " + round.optLong("tokens") + " tokens" + (round.optInt("tokens_estimated") == 1 ? " (partly estimated)" : " (reported)"), 11, Ui.MUTED));
    if (editUserId != 0) {
      page.addView(ui.text("Editing your last message. Sending replaces it and every reply after it in that round. The old version is kept hidden on this phone, not sent anywhere.", 12, Ui.ACCENT));
      page.addView(ui.chip("Cancel edit", "Cancel editing", () -> { editUserId = 0; draft = act().storedDraft(chatId); h.refresh(); }));
    }
    composer = new EditText(h.act());
    composer.setText(draft);
    composer.setTextColor(Ui.FG);
    composer.setHintTextColor(Ui.MUTED);
    composer.setHint("Message the team… (@Name to address a bot)");
    composer.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
    composer.setMaxLines(4);
    composer.setBackground(ui.bg(Ui.CARD, 16));
    composer.setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(12));
    page.addView(composer, new LinearLayout.LayoutParams(-1, -2));
    Button send = ui.button("Send  ↑", () -> {
      String text = composer.getText().toString().trim();
      if (text.isEmpty()) return;
      if (editUserId != 0) {
        ChatHistory.Replacement r = ChatHistory.forTeamEdit(ChatHistory.from(visibleRows(chatId)), editUserId, text);
        editUserId = 0;
        if (r == null) {
          ui.toast("The conversation changed, so nothing was replaced. Your text is still in the box.");
          h.refresh();
          return;
        }
        draft = act().storedDraft(chatId); // the edit was sent: bring back the unsent text from before the edit
        startGuarded(chatId, r.text, r);
        h.refresh();
        return;
      }
      startGuarded(chatId, text, null);
      h.refresh();
    }, true);
    send.setEnabled(!running);
    LinearLayout actions = ui.row();
    if (Voice.dictationOn(app.kv)) actions.addView(ui.iconButton("🎤", "Dictate a message", () -> ((MainActivity) h.act()).dictateForTeam()), new LinearLayout.LayoutParams(ui.dp(60), -2));
    actions.addView(send, new LinearLayout.LayoutParams(0, -2, 1));
    page.addView(actions);
    page.addView(ui.text("Each bot answers under its own provider and policy. A bot on DroidCommand cannot take part (it needs your tap each time).", 10, Ui.MUTED));
  }

  private List<JSONObject> visibleRows(long chatId) {
    return app.db.rows("SELECT * FROM messages WHERE chat=? AND status!=? ORDER BY id", chatId, ChatHistory.REPLACED);
  }

  /** Runs the last round again from the same owner message. The replaced messages stay on the phone, hidden. */
  private void runAgain(long chatId) {
    ChatHistory.Replacement r = ChatHistory.forTeamRetry(ChatHistory.from(visibleRows(chatId)));
    if (r == null || app.roundRunning(chatId)) {
      ui.toast("Nothing to run again here any more.");
      h.refresh();
      return;
    }
    startGuarded(chatId, r.text, r);
  }

  /**
   * Starts a team round. Team sends have no send confirmation, so when this team chat holds outside content the
   * owner is asked first (Deny is the default) before anything goes to the team bots' providers.
   */
  private void startGuarded(long chatId, String text, ChatHistory.Replacement r) {
    OutsideContent.Taint t = OutsideContent.of(app.db, app.kv, chatId);
    Runnable go = () -> {
      if (r == null) {
        draft = "";
        act().storeDraft(chatId, ""); // sent: forget this team's stored draft
      }
      app.startRound(chatId, text, r);
      h.refresh();
    };
    if (!t.active()) {
      go.run();
      return;
    }
    ui.confirmDeny("Send to the team?", OutsideContent.askText(t, "this message and the recent team chat", "each answering team bot's provider (cloud, PC or DroidCommand as configured)"), "Send", go,
        () -> {
          if (r == null) draft = text; // denied: keep the typed text in the box
          h.refresh();
        });
  }

  private void startEdit(long chatId, JSONObject userMsg) {
    if (app.roundRunning(chatId)) return;
    captureDraft();
    // Keep the unsent text typed before the edit; the edit text itself is never stored as the draft.
    if (editUserId == 0) act().storeDraft(chatId, draft);
    editUserId = userMsg.optLong("id");
    draft = userMsg.optString("body");
    h.refresh();
  }

  void captureDraft() {
    if (composer != null) draft = composer.getText().toString();
  }

  /** Adds dictated text to the team message box draft. Never sends. Returns false when nothing usable was heard. */
  boolean dictated(List<String> results) {
    String merged = Voice.merge(draft, results);
    if (merged.equals(draft)) return false;
    draft = merged;
    return true;
  }

  /** Copy or share only: team rounds have no single bot, so memory, jobs and bot folders stay off this menu. */
  private void teamMessageMenu(JSONObject m) {
    String text = m.optString("body");
    MainActivity act = (MainActivity) h.act();
    ui.choose("Use this message", new String[] {"Copy text", "Share to…"}, w -> {
      if (w == 0) act.copyText(text, "Message");
      else act.share("VictorBots message", text);
    });
  }

  private void menu(JSONObject chat, Teams.Config cfg, List<Mentions.Member> members) {

    long id = chat.optLong("id");
    ui.choose("Team chat", new String[] {"Reply mode and limits…", "Mute / unmute a member…", "Add a member…", "Remove a member…", "Delete this chat", "Search this chat", "Export as Markdown (redacted)…"}, w -> {
      switch (w) {
        case 0: limits(id, cfg); break;
        case 1: {
          String[] n = new String[members.size()];
          for (int i = 0; i < n.length; i++) n[i] = members.get(i).name + (members.get(i).muted ? " (muted → unmute)" : " (→ mute)");
          ui.choose("Mute / unmute", n, k -> { Teams.setMuted(app.db, id, members.get(k).id, !members.get(k).muted); h.refresh(); });
          break;
        }
        case 2: {
          List<JSONObject> others = app.db.rows("SELECT id,name FROM bots WHERE id NOT IN (SELECT bot FROM chat_members WHERE chat=?)", id);
          String[] n = new String[others.size()];
          for (int i = 0; i < n.length; i++) n[i] = others.get(i).optString("name");
          ui.choose("Add", n, k -> { try { Teams.addMember(app.db, id, others.get(k).optLong("id")); h.refresh(); } catch (IllegalArgumentException e) { ui.info("Not added", e.getMessage()); } });
          break;
        }
        case 3: {
          String[] n = new String[members.size()];
          for (int i = 0; i < n.length; i++) n[i] = members.get(i).name;
          ui.choose("Remove", n, k -> { try { Teams.removeMember(app.db, id, members.get(k).id); h.refresh(); } catch (IllegalArgumentException e) { ui.info("Not removed", e.getMessage()); } });
          break;
        }
        case 6: ((MainActivity) h.act()).exportMarkdownMenu(); break;
        case 5: h.go("More", "search", id); break;
        default:
          ui.confirm("Delete this team chat?", "Messages in it are deleted. The bots, their own conversations and memory are not.", "Delete", () -> {
            app.stopRound(id);
            app.db.update("DELETE FROM chats WHERE id=?", id);
            ((MainActivity) h.act()).closeChats(); // leaving stores the composer text first...
            act().dropStoredDrafts(java.util.Collections.singletonList(id)); // ...so the deleted chat's draft is dropped after
            OutsideContent.chatsDeleted(app.kv, java.util.Collections.singletonList(id));
          });
      }
    });
  }

  private void limits(long id, Teams.Config cfg) {
    LinearLayout f = ui.column();
    f.setPadding(ui.dp(20), ui.dp(12), ui.dp(20), ui.dp(12));
    Teams.Mode[] modes = Teams.Mode.values();
    String[] ml = new String[modes.length];
    for (int i = 0; i < ml.length; i++) ml[i] = modes[i].label;
    Spinner mode = new Spinner(h.act());
    mode.setAdapter(new ArrayAdapter<>(h.act(), android.R.layout.simple_spinner_dropdown_item, ml));
    mode.setSelection(cfg.mode.ordinal());
    f.addView(mode);
    EditText turns = ui.field(f, "Max bot turns per round (1-8)", "" + cfg.maxTurns, false), hops = ui.field(f, "Max bot-to-bot hand-offs (0-4)", "" + cfg.maxHops, false), tokens = ui.field(f, "Token budget per round", "" + cfg.tokenBudget, false), secs = ui.field(f, "Time budget per round (seconds)", "" + cfg.timeBudgetMs / 1000, false);
    ui.form("Reply mode and limits", f, "Save", () -> {
      try {
        Teams.Config c = Teams.Config.parse(cfg.json().toString());
        c.mode = modes[mode.getSelectedItemPosition()];
        c.maxTurns = Integer.parseInt(turns.getText().toString().trim());
        c.maxHops = Integer.parseInt(hops.getText().toString().trim());
        c.tokenBudget = Long.parseLong(tokens.getText().toString().trim());
        c.timeBudgetMs = Long.parseLong(secs.getText().toString().trim()) * 1000;
        Teams.saveConfig(app.db, id, Teams.Config.parse(c.json().toString()));
      } catch (NumberFormatException e) {
        throw new IllegalArgumentException("Limits must be whole numbers.");
      }
      h.refresh();
      return true;
    }, null);
  }

  /** After Stop, offers to cancel the chat's sent jobs. Asks first, because cancelling reaches the PC runner. */
  private void offerJobStop(long chatId) {
    TeamJobs.StopPlan plan = TeamJobs.stopPlan(app.jobs.forChat(chatId, 100));
    if (plan.isEmpty()) return;
    if (plan.askPc.isEmpty() && plan.cancelHere.isEmpty()) {
      ui.info("Jobs keep running", plan.summary());
      return;
    }
    ui.confirm("Also stop this chat's jobs?", plan.summary(), "Stop jobs", () -> {
      for (Jobs.Job j : plan.cancelHere) app.jobs.cancelAwaitingApproval(j.id, "Cancelled by owner with Stop in the team chat.");
      for (Jobs.Job j : plan.askPc) act().requestJobCancel(j);
      h.refresh();
    });
  }
}
