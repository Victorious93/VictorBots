package com.victorious.bots;

import android.content.Intent;
import android.text.InputType;
import android.view.View;
import android.widget.*;
import java.util.*;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** The "More" tab: providers, memory, skills, routines, packs, connectors, tasks, backup, DroidCommand link. */
final class MoreScreens {
  interface Attach {
    void accept(String name, String text);
  }

  private final Host h;
  private final Ui ui;
  private final BotApp app;
  private final ProvidersScreen providers;
  private final PackScreens packs;
  private final ConnectScreen connect;
  private final CardScreen cards;
  private final SearchScreen search;
  private final CompareScreen compare;
  private final CapabilityBrowserScreen capabilities;
  private final SelfCheckScreen selfCheck;
  private String memTab = "active", memSearch = "";
  private long pcRunsFor;
  private java.util.List<org.json.JSONObject> pcRuns;

  MoreScreens(Host h) {
    this.h = h;
    this.ui = h.ui();
    this.app = h.app();
    this.providers = new ProvidersScreen(h);
    this.packs = new PackScreens(h);
    this.connect = new ConnectScreen(h);
    this.cards = new CardScreen(h);
    this.search = new SearchScreen(h);
    this.compare = new CompareScreen(h);
    this.capabilities = new CapabilityBrowserScreen(h);
    this.selfCheck = new SelfCheckScreen(h);
  }

  void render(LinearLayout body, String sub, long id) {
    switch (sub) {
      case "providers": back(body); providers.render(body); return;
      case "usage": back(body); providers.renderUsage(body); return;
      case "memory": back(body); memory(body, id); return;
      case "skills": back(body); skills(body); return;
      case "routines":
        back(body);
        if (id != 0) routineSummary(body, id);
        else routines(body);
        return;
      case "web": back(body); webSearch(body); return;
      case "mcp": back(body); mcpServers(body); return;
      case "connectors": back(body); connectors(body); return;
      case "tasks": back(body); tasks(body); return;
      case "backup": back(body); backup(body); return;
      case "dca": back(body); dcaLink(body); return;
      case "connect": back(body); connect.render(body); return;
      case "cards": back(body); cards.render(body); return;
      case "search": back(body); search.render(body, id); return;
      case "compare": back(body); compare.render(body); return;
      case "tiers": back(body); tiers(body); return;
      case "capabilities": back(body); capabilities.render(body); return;
      case "selfcheck": back(body); selfCheck.render(body); return;
      case "botaccess": back(body); botAccess(body, id); return;
      case "folders": back(body); folders(body); return;
      case "voice": back(body); voice(body); return;
      case "packs": back(body); packs.render(body); return;
      default: menu(body);
    }
  }

  void cardFile(CardScreen.Read read) {
    cards.onFile(read);
    h.go("More", "cards", 0);
  }

  void cardReadFailed(String why) {
    cards.onReadFailed(why);
    h.go("More", "cards", 0);
  }

  void openCompareFromChat(long botId, long chatId) {
    compare.seed(botId, chatId);
    h.go("More", "compare", 0);
  }

  void onCompareDcaResult(boolean ok, String text, String modelUsed, String errorMsg) {
    compare.onDcaResult(ok, text, modelUsed, errorMsg);
  }

  private void back(LinearLayout body) {
    Button backButton = ui.button("‹ More", () -> h.go("More", "", 0), false);
    backButton.setContentDescription("Back to More");
    body.addView(backButton);
  }

  private void menu(LinearLayout body) {
    body.addView(ui.text("WORKSPACE", 11, Ui.ACCENT));
    body.addView(ui.heading("Everything else.", 30));
    String[][] items = {
        {"connect", "Connect DroidCommand (guided setup)", "Step by step: installed, certificate, pairing in DroidCommand, and a test reply, with a fix for each."},
        {"providers", "Providers, policy & connection tests", "Profiles for cloud and PC models, who may receive text, per-request diagnostics."},
        {"usage", "Usage & requests", "Every request with destination, model and measured tokens/latency."},
        {"memory", "Memory", "What each bot remembers. Review, edit, forget, search."},
        {"skills", "Skills", "Reusable task instructions (they never grant permissions)."},
        {"routines", "Routines", "Opt-in scheduled work on the PC or the phone, with templates and optional completion notices."},
        {"web", "Web search", "Let chosen bots search the web while you chat. Off until you pick a free engine."},
        {"mcp", "MCP servers on this phone", "Tools from MCP servers you add (for example one in Termux). Bots ask you before each call."},
        {"connectors", "Connectors", "Read-only repository access through your PC runner."},
        {"tasks", "Task drafts", "Notes to yourself. Status here is manual."},
        {"backup", "Backup & restore", "Versioned export; restore with preview and conflict handling."},
        {"folders", "Bot folders", "One folder you choose; each bot saves files and chat exports only in its own subfolder."},
        {"voice", "Voice", "Dictation into the message box and read-aloud of a reply. Both off until you turn them on."},
        {"search", "Search chats", "Find words in every bot and team chat, and jump to the message."},
        {"compare", "Compare bots", "Send one prompt to 2–3 bots side by side with per-bot receipts, budget and policy checks."},
        {"cards", "Import a character card", "Character Card V1, V2 or V3 from a .json or .png file, or pasted. You review every field before the bot is created."},
        {"packs", "Bot packs", "Install bots from the official store or a public GitHub repository, after you review the source and instructions."},
        {"dca", "DroidCommand link", "Pairing, pinned certificate, text chat vs execution."},
        {"selfcheck", "Self-check", "Read-only status of this install: version, signer, DroidCommand, Keystore, schema, providers and bots. Nothing is sent."},
        {"capabilities", "Capability browser", "Read-only list of what VictorBots can and cannot ask for right now: DroidCommand capabilities, tier and per-bot switches, PC runner, providers and MCP servers."},
        {"tiers", "Capability tiers", "Non-root, Shizuku and root: what DroidCommand reports, your switches and the audit log. VictorBots never runs privileged actions."},
    };
    for (String[] it : items) {
      LinearLayout c = ui.card(body);
      c.addView(ui.heading(it[1], 17));
      c.addView(ui.text(it[2], 12, Ui.MUTED));
      c.addView(ui.button("Open", () -> h.go("More", it[0], 0), false));
      final String target = it[0];
      ui.combineRow(c, LayoutMetrics.rowSummary(it[1], it[2], "Opens this section"), () -> h.go("More", target, 0));
    }
    body.addView(ui.text("VictorBots 0.2.0 · development build signed with a public development key. See MANUAL.md for setup, security and troubleshooting.", 11, Ui.MUTED));
  }

  // ------------------------------------------------------------------ voice
  private void voice(LinearLayout body) {
    body.addView(ui.text("VOICE", 11, Ui.ACCENT));
    body.addView(ui.heading("Speak and listen.", 28));
    body.addView(ui.text("Off by default. VictorBots has no microphone permission and never records you. There is no wake word and nothing listens in the background.", 13, Ui.MUTED));
    voiceCard(body, "Dictation", Voice.dictationOn(app.kv), Voice.DISCLOSURE_DICTATION, "Turn on dictation", "Turn off dictation", on -> Voice.setDictation(app.kv, on));
    voiceCard(body, "Read aloud", Voice.readAloudOn(app.kv), Voice.DISCLOSURE_READ_ALOUD, "Turn on read aloud", "Turn off read aloud", on -> Voice.setReadAloud(app.kv, on));
  }

  private void voiceCard(LinearLayout body, String title, boolean on, String disclosure, String onLabel, String offLabel, java.util.function.Consumer<Boolean> set) {
    LinearLayout c = ui.card(body);
    c.addView(ui.heading(title + (on ? " — on" : " — off"), 17));
    c.addView(ui.text(disclosure, 12, Ui.MUTED));
    if (on) c.addView(ui.button(offLabel, () -> { set.accept(false); h.refresh(); }, false));
    else c.addView(ui.button(onLabel + "…", () -> ui.confirm(onLabel + "?", disclosure, "Turn on", () -> { set.accept(true); h.refresh(); }), false));
  }

  // ------------------------------------------------------------------ memory
  private void memory(LinearLayout body, long botId) {
    body.addView(ui.text("MEMORY", 11, Ui.ACCENT));
    body.addView(ui.heading("What bots remember.", 28));
    body.addView(ui.text("Only memories you approved are used, and only for the bot they belong to. Project memory is shared among bots with the same project name, and only while you switch sharing on. Nothing is uploaded to create memory unless you ask, and then your policy applies.", 13, Ui.MUTED));
    List<JSONObject> bots = app.db.rows("SELECT id,name,project FROM bots ORDER BY id");
    if (botId == 0 && !bots.isEmpty()) botId = bots.get(0).optLong("id");
    final long bid = botId;
    String[] names = new String[bots.size()];
    String project = "";
    for (int i = 0; i < names.length; i++) {
      names[i] = bots.get(i).optString("name");
      if (bots.get(i).optLong("id") == bid) project = bots.get(i).optString("project");
    }
    final String proj = project;
    body.addView(ui.button("Bot: " + (bots.isEmpty() ? "-" : app.store.bot(bid).optString("name")) + "  (change)", () -> ui.choose("Whose memory?", names, w -> h.go("More", "memory", bots.get(w).optLong("id"))), false));
    Switch share = ui.toggle(body, "Share project memory between bots with the same project name" + (proj.isEmpty() ? " (this bot has no project)" : " (“" + proj + "”)"), app.memory.sharingOn());
    share.setOnCheckedChangeListener((b, on) -> app.kv.put(Memory.SHARE_KEY, on ? "1" : "0"));
    body.addView(ui.text("Budget per request: " + app.memory.budgetTokens() + " tokens", 12, Ui.MUTED));
    LinearLayout tabs = ui.row();
    for (String t : new String[] {"active", "suggested"}) {
      Button b = ui.button(t.equals("active") ? "Saved" : "Suggested (" + app.memory.list(bid, proj, "suggested", "").size() + ")", () -> { memTab = t; h.refresh(); }, memTab.equals(t));
      LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, 1);
      p.setMargins(ui.dp(3), 0, ui.dp(3), 0);
      tabs.addView(b, p);
    }
    body.addView(tabs);
    EditText search = ui.field(body, "Search memory", memSearch, false);
    body.addView(ui.button("Search", () -> { memSearch = search.getText().toString(); h.refresh(); }, false));
    body.addView(ui.button("＋  Remember something", () -> addMemory(bid, proj), true));
    for (Memory.Item m : app.memory.list(bid, proj, memTab, memSearch)) {
      LinearLayout c = ui.card(body);
      c.addView(ui.text((m.scope.equals("project") ? "PROJECT · " + m.project : "THIS BOT") + (m.pinned ? " · pinned" : ""), 10, Ui.ACCENT));
      c.addView(ui.text(m.body, 15, Ui.FG));
      c.addView(ui.text(m.provenance(), 11, Ui.MUTED));
      if (m.status.equals("suggested")) {
        c.addView(ui.button("Accept", () -> { app.memory.setStatus(m.id, "active"); h.refresh(); }, true));
        c.addView(ui.button("Dismiss", () -> { app.memory.setStatus(m.id, "dismissed"); h.refresh(); }, false));
      } else {
        c.addView(ui.button("Edit", () -> editMemory(m), false));
        c.addView(ui.button(m.pinned ? "Unpin" : "Pin", () -> { app.memory.pin(m.id, !m.pinned); h.refresh(); }, false));
      }
      c.addView(ui.button("Forget", () -> ui.confirm("Forget this?", "It is deleted from this phone and from search.", "Forget", () -> { app.memory.forget(m.id); h.refresh(); }), false));
    }
  }

  private void addMemory(long bot, String project) {
    LinearLayout f = ui.column();
    f.setPadding(ui.dp(20), ui.dp(12), ui.dp(20), ui.dp(12));
    EditText text = ui.field(f, "A short fact or preference (max " + Memory.MAX_BODY + " characters)", "", true);
    CheckBox proj = new CheckBox(h.act());
    proj.setText("Project memory (visible to bots in project “" + project + "” when sharing is on)");
    proj.setTextColor(Ui.FG);
    proj.setEnabled(!project.isEmpty());
    f.addView(proj);
    ui.form("Remember", f, "Save", () -> {
      boolean p = proj.isChecked() && !project.isEmpty();
      app.memory.add(p ? "project" : "bot", bot, p ? project : "", text.getText().toString(), "owner", "active", 0, 0, "");
      h.refresh();
      return true;
    }, null);
  }

  private void editMemory(Memory.Item m) {
    LinearLayout f = ui.column();
    f.setPadding(ui.dp(20), ui.dp(12), ui.dp(20), ui.dp(12));
    EditText text = ui.field(f, "Memory", m.body, true);
    ui.form("Edit memory", f, "Save", () -> { app.memory.edit(m.id, text.getText().toString()); h.refresh(); return true; }, null);
  }

  // ------------------------------------------------------------------ skills
  private void skills(LinearLayout body) {
    body.addView(ui.text("SKILLS", 11, Ui.ACCENT));
    body.addView(ui.heading("Reusable instructions.", 28));
    body.addView(ui.text("Type /name in a message to add a skill's instructions. A skill is only text. It lists what it needs, but never grants a permission, never starts a job and never changes policy.", 13, Ui.MUTED));
    for (Skills.Skill s : Skills.all(app.db)) {
      LinearLayout c = ui.card(body);
      c.addView(ui.text((s.builtin ? "BUNDLED" : "YOURS") + " · v" + s.version + (s.requires.isEmpty() ? "" : " · needs " + s.requires), 10, Ui.ACCENT));
      c.addView(ui.heading("/" + s.name, 17));
      c.addView(ui.text(s.description, 13, Ui.MUTED));
      c.addView(ui.button("View", () -> ui.info("/" + s.name + " v" + s.version, s.body + (s.requires.isEmpty() ? "" : "\n\nDeclared needs (informational): " + s.requires)), false));
      if (!s.builtin) {
        c.addView(ui.button("Edit", () -> editSkill(s), false));
        c.addView(ui.button("Delete", () -> ui.confirm("Delete skill?", "/" + s.name, "Delete", () -> { Skills.delete(app.db, s.id); h.refresh(); }), false));
      } else c.addView(ui.button("Duplicate to edit", () -> editSkill(copyOf(s)), false));
    }
    body.addView(ui.button("＋  New skill", () -> editSkill(null), true));
  }

  private Skills.Skill copyOf(Skills.Skill s) {
    Skills.Skill c = new Skills.Skill();
    c.name = s.name + "-copy";
    c.description = s.description;
    c.body = s.body;
    c.requires = new ArrayList<>(s.requires);
    return c;
  }

  private void editSkill(Skills.Skill s) {
    LinearLayout f = ui.column();
    f.setPadding(ui.dp(20), ui.dp(12), ui.dp(20), ui.dp(12));
    EditText name = ui.field(f, "Name (lowercase, digits, hyphens)", s == null ? "" : s.name, false), desc = ui.field(f, "Description", s == null ? "" : s.description, false), text = ui.field(f, "Instructions", s == null ? "" : s.body, true);
    String[] reqs = Skills.KNOWN_REQUIREMENTS.toArray(new String[0]);
    Arrays.sort(reqs);
    List<CheckBox> boxes = new ArrayList<>();
    f.addView(ui.text("Needs (informational only; ticking one grants nothing)", 12, Ui.ACCENT));
    for (String r : reqs) {
      CheckBox cb = new CheckBox(h.act());
      cb.setText(r);
      cb.setTextColor(Ui.FG);
      cb.setChecked(s != null && s.requires.contains(r));
      f.addView(cb);
      boxes.add(cb);
    }
    ui.form(s == null || s.id == 0 ? "New skill" : "Edit skill", f, "Save", () -> {
      List<String> req = new ArrayList<>();
      for (int i = 0; i < reqs.length; i++) if (boxes.get(i).isChecked()) req.add(reqs[i]);
      Skills.save(app.db, s == null ? 0 : s.id, name.getText().toString().trim(), desc.getText().toString().trim(), text.getText().toString(), req);
      h.refresh();
      return true;
    }, null);
  }

  // ------------------------------------------------------------------ routines
  private void routines(LinearLayout body) {
    body.addView(ui.text("ROUTINES", 11, Ui.ACCENT));
    body.addView(ui.heading("Scheduled work, opt in.", 28));
    body.addView(ui.text("PC routines run on your PC runner's clock, even when the phone is off or offline; results show here when the phone next connects. Phone routines run only when Android wakes the app (about every 15 minutes at best, later in Doze): never exact. A run counts as succeeded only after its work finished. Routines follow the same inference policy as chat, so under PC-first policies they never use a cloud provider. Ready-made templates create a routine that stays off until you switch it on. Optional completion notices say whether the run was on this phone or your PC; they do not include the model's reply.", 13, Ui.MUTED));
    Switch notify = ui.toggle(body, "Notify me when a run finishes", RoutineNotice.wanted(app.kv));
    notify.setOnCheckedChangeListener((v, checked) -> {
      RoutineNotice.setWanted(app.kv, checked);
      if (checked && RoutineAlerts.shouldRequestPermission(h.act())) RoutineAlerts.requestPermission(h.act());
    });
    body.addView(ui.text("On Android 13 or later, turning this on asks for notification permission. Notices for phone routines are posted when the scheduled job finishes. Notices for PC routines are posted when this phone next fetches that routine's history, for example by opening its summary; the phone does not poll the PC just for notifications.", 11, Ui.MUTED));
    for (JSONObject r : app.db.rows("SELECT * FROM routines ORDER BY id")) {
      LinearLayout c = ui.card(body);
      boolean pc = r.optString("target").equals("PC");
      c.addView(ui.text((pc ? "RUNS ON YOUR PC" : "RUNS ON THIS PHONE") + " · " + (r.optInt("enabled") == 1 ? "ON" : "OFF"), 10, r.optInt("enabled") == 1 ? Ui.ACCENT : Ui.MUTED));
      c.addView(ui.heading(r.optString("name"), 17));
      c.addView(ui.text(Routines.describe(r.optString("schedule"), r.optString("tz")) + " · overlap: " + r.optString("overlap") + " · if missed: " + r.optString("missed") + (r.has("next_run") && !pc ? "\nNext (approximate): " + new Date(r.optLong("next_run")) : ""), 12, Ui.MUTED));
      c.addView(ui.text(pc ? "If the PC is offline at the scheduled time, the run is missed (or run once later, per your setting). The phone being offline changes nothing." : "If the phone is off or Android defers the job, the run is missed or run once later, per your setting.", 11, Ui.MUTED));
      c.addView(ui.button(r.optInt("enabled") == 1 ? "Switch off" : "Switch on", () -> toggleRoutine(r), false));
      c.addView(ui.button("Summary", () -> h.go("More", "routines", r.optLong("id")), false));
      c.addView(ui.button("Run history", () -> history(r), false));
      c.addView(ui.button("Delete", () -> ui.confirm("Delete routine?", pc ? "It is also removed from the PC runner." : "", "Delete", () -> deleteRoutine(r)), false));
    }
    body.addView(ui.button("Use a template", this::newFromTemplate, true));
    body.addView(ui.button("＋  New routine", this::newRoutine, false));
  }

  private void maybeOfferNotify(Runnable then) {
    if (RoutineNotice.decided(app.kv)) {
      if (RoutineNotice.wanted(app.kv) && RoutineAlerts.shouldRequestPermission(h.act())) RoutineAlerts.requestPermission(h.act());
      then.run();
      return;
    }
    new android.app.AlertDialog.Builder(h.act())
        .setTitle("Notify you when a run finishes?")
        .setMessage("VictorBots can show a notification with the outcome and whether it ran on this phone or your PC. The model's reply is not included. On Android 13 or later you will be asked for notification permission. You can change this later on the Routines screen.")
        .setPositiveButton("Notify me", (d, w) -> {
          RoutineNotice.setWanted(app.kv, true);
          RoutineAlerts.requestPermission(h.act());
          then.run();
        })
        .setNegativeButton("Not now", (d, w) -> {
          RoutineNotice.setWanted(app.kv, false);
          then.run();
        })
        .show();
  }

  private void toggleRoutine(JSONObject r) {
    boolean on = r.optInt("enabled") != 1;
    if (on) maybeOfferNotify(() -> applyToggle(r));
    else applyToggle(r);
  }

  private void applyToggle(JSONObject r) {
    boolean on = r.optInt("enabled") != 1;
    long id = r.optLong("id");
    if (r.optString("target").equals("PC")) {
      app.runAsync(() -> {
        try {
          Profile pc = app.profiles.get(r.optLong("profile"));
          RunnerClient c = RunnerClient.forProfile(pc, app.secrets);
          app.db.update("UPDATE routines SET enabled=? WHERE id=?", on ? 1 : 0, id);
          JSONObject def = Routines.pcDefinition(app.db.one("SELECT * FROM routines WHERE id=?", id));
          c.putRoutine(r.optString("uid"), def);
          app.db.update("UPDATE routines SET remote_id=? WHERE id=?", r.optString("uid"), id);
        } catch (Exception e) {
          app.db.update("UPDATE routines SET enabled=? WHERE id=?", on ? 0 : 1, id);
          h.act().runOnUiThread(() -> ui.info("The runner did not accept this", String.valueOf(e.getMessage()) + "\nThe routine keeps its previous state."));
        }
      });
    } else {
      Routines.setEnabled(app.db, id, on);
      RoutineService.reschedule(h.act());
      h.refresh();
    }
  }

  private void deleteRoutine(JSONObject r) {
    long id = r.optLong("id");
    if (r.optString("target").equals("PC") && !r.optString("remote_id").isEmpty()) {
      app.runAsync(() -> {
        try {
          Profile pc = app.profiles.get(r.optLong("profile"));
          RunnerClient.forProfile(pc, app.secrets).deleteRoutine(r.optString("uid"));
          app.db.update("DELETE FROM routines WHERE id=?", id);
          h.act().runOnUiThread(() -> h.go("More", "routines", 0));
        } catch (Exception e) {
          h.act().runOnUiThread(() -> ui.info("Not deleted", "The PC runner could not be reached, so its copy would keep running. Try again when it is reachable. " + e.getMessage()));
        }
      });
    } else {
      app.db.update("DELETE FROM routines WHERE id=?", id);
      RoutineService.reschedule(h.act());
      h.go("More", "routines", 0);
    }
  }

  private void history(JSONObject r) {
    String target = r.optString("target");
    StringBuilder b = new StringBuilder();
    if (target.equals("PHONE")) {
      for (JSONObject x : app.db.rows("SELECT * FROM routine_runs WHERE routine=? ORDER BY scheduled DESC LIMIT 30", r.optLong("id")))
        b.append(RoutineNotice.historyLine(target, x.optLong("scheduled"), x.optString("status"), x.optString("error"))).append('\n');
      ui.info("Phone run history", b.length() == 0 ? "No runs yet." : b.toString());
    } else {
      app.runAsync(() -> {
        try {
          List<JSONObject> runs = fetchPcRuns(r);
          for (JSONObject x : runs)
            b.append(RoutineNotice.historyLine(target, x.optLong("scheduled"), x.optString("status"), x.optString("error"))).append('\n');
          h.act().runOnUiThread(() -> ui.info("PC run history (reported by the runner)", b.length() == 0 ? "No runs recorded." : b.toString()));
        } catch (Exception e) {
          h.act().runOnUiThread(() -> ui.info("Runner unreachable", "Cannot show the PC's history now. " + e.getMessage()));
        }
      });
    }
  }

  private List<JSONObject> fetchPcRuns(JSONObject r) throws Exception {
    Profile pc = app.profiles.get(r.optLong("profile"));
    JSONObject o = RunnerClient.forProfile(pc, app.secrets).routineRuns(r.optString("uid"));
    List<JSONObject> runs = RoutineNotice.fromRunner(o.optJSONArray("runs"));
    pcRunsFor = r.optLong("id");
    pcRuns = runs;
    if (RoutineNotice.wanted(app.kv)) {
      for (Routines.Finished f : RoutineNotice.freshCompletions(r.optString("uid"), r.optString("name"), "PC", runs, app.kv)) {
        RoutineAlerts.post(h.act(), f, app.kv);
      }
    }
    return runs;
  }

  private void routineSummary(LinearLayout body, long id) {
    JSONObject r = app.db.one("SELECT * FROM routines WHERE id=?", id);
    if (r == null) {
      body.addView(ui.text("This routine no longer exists.", 13, Ui.WARN));
      body.addView(ui.button("Back to routines", () -> h.go("More", "routines", 0), false));
      return;
    }
    boolean pc = r.optString("target").equals("PC");
    List<JSONObject> runs = pc
        ? (pcRunsFor == id && pcRuns != null ? pcRuns : java.util.Collections.emptyList())
        : app.db.rows("SELECT * FROM routine_runs WHERE routine=? ORDER BY scheduled DESC LIMIT 50", id);
    RoutineNotice.Summary s = RoutineNotice.of(r, runs);
    body.addView(ui.text("ROUTINE", 11, Ui.ACCENT));
    body.addView(ui.text((s.onPhone ? "RUNS ON THIS PHONE" : "RUNS ON YOUR PC") + " · " + (s.enabled ? "ON" : "OFF"), 10, s.enabled ? Ui.ACCENT : Ui.MUTED));
    body.addView(ui.heading(s.name, 26));
    body.addView(ui.text(s.scheduleText + " · overlap: " + s.overlap + " · if missed: " + s.missed, 13, Ui.MUTED));
    if (s.nextRun != null) body.addView(ui.text("Next (approximate): " + new Date(s.nextRun), 12, Ui.MUTED));
    LinearLayout last = ui.card(body);
    last.addView(ui.text("LAST RUN", 11, Ui.ACCENT));
    if (s.lastStatus == null) {
      last.addView(ui.text(pc && (pcRunsFor != id) ? "Open Refresh to load history from the PC runner. The phone does not keep a local copy of PC runs." : "No runs recorded yet.", 13, Ui.MUTED));
    } else {
      last.addView(ui.heading(RoutineNotice.statusLabel(s.lastStatus), 17));
      last.addView(ui.text((s.lastScheduled == null ? "" : new Date(s.lastScheduled) + "\n") + s.lastRanOn, 13, Ui.FG));
      if (s.lastError != null && !s.lastError.isEmpty()) last.addView(ui.text(s.lastError, 12, Ui.WARN));
    }
    LinearLayout counts = ui.card(body);
    counts.addView(ui.text("RUNS", 11, Ui.ACCENT));
    counts.addView(ui.text("Succeeded " + s.succeeded + " · Failed " + s.failed + " · Missed " + s.missedCount + " · Skipped " + s.skipped + " · Unknown " + s.unknown + (s.started > 0 ? " · In progress " + s.started : "") + (pc && pcRunsFor != id ? "\nCounts appear after a refresh from the PC runner." : ""), 13, Ui.MUTED));
    if (!runs.isEmpty()) {
      body.addView(ui.text("RECENT", 11, Ui.ACCENT));
      int n = 0;
      for (JSONObject x : runs) {
        if (n++ == 10) break;
        body.addView(ui.text(RoutineNotice.historyLine(s.target, x.optLong("scheduled"), x.optString("status"), x.optString("error")), 12, Ui.MUTED));
      }
    }
    body.addView(ui.button(s.enabled ? "Switch off" : "Switch on", () -> toggleRoutine(r), false));
    if (pc) body.addView(ui.button("Refresh from the PC runner", () -> app.runAsync(() -> {
      try {
        fetchPcRuns(r);
        h.act().runOnUiThread(h::refresh);
      } catch (Exception e) {
        h.act().runOnUiThread(() -> ui.info("Runner unreachable", "Cannot refresh this PC routine now. " + e.getMessage()));
      }
    }), true));
    body.addView(ui.button("Run history", () -> history(r), false));
    body.addView(ui.button("Delete", () -> ui.confirm("Delete routine?", pc ? "It is also removed from the PC runner." : "", "Delete", () -> deleteRoutine(r)), false));
    if (pc && pcRunsFor != id) {
      app.runAsync(() -> {
        try {
          fetchPcRuns(r);
          h.act().runOnUiThread(h::refresh);
        } catch (Exception e) {
          h.act().runOnUiThread(() -> ui.info("Runner unreachable", "The summary is shown without PC history. " + e.getMessage()));
        }
      });
    }
  }

  private void newFromTemplate() {
    List<JSONObject> bots = app.db.rows("SELECT id,name FROM bots ORDER BY id");
    if (bots.isEmpty()) {
      ui.info("No bots yet", "Create a bot first, then apply a template.");
      return;
    }
    List<RoutineTemplates.Template> ts = RoutineTemplates.all();
    String[] labels = new String[ts.size()];
    for (int i = 0; i < ts.size(); i++) labels[i] = ts.get(i).title + " — " + ts.get(i).blurb;
    ui.choose("Use a template", labels, which -> templateForm(ts.get(which), bots));
  }

  private void templateForm(RoutineTemplates.Template t, List<JSONObject> bots) {
    String[] bn = new String[bots.size()];
    for (int i = 0; i < bn.length; i++) bn[i] = bots.get(i).optString("name");
    LinearLayout f = ui.column();
    f.setPadding(ui.dp(20), ui.dp(12), ui.dp(20), ui.dp(12));
    f.addView(ui.text(t.blurb + " The routine is created switched off and uses the same inexact phone scheduler as any other phone routine (about every 15 minutes at best, never exact).", 13, Ui.MUTED));
    EditText name = ui.field(f, "Name", t.title, false);
    Spinner bot = new Spinner(h.act());
    bot.setAdapter(new ArrayAdapter<>(h.act(), android.R.layout.simple_spinner_dropdown_item, bn));
    f.addView(ui.text("Bot", 12, Ui.ACCENT));
    f.addView(bot);
    EditText instruction = ui.field(f, "What the bot should do", t.instruction, true);
    EditText tz = ui.field(f, "Time zone", TimeZone.getDefault().getID(), false);
    ui.form("New routine from “" + t.title + "” (created switched off)", f, "Create", () -> {
      RoutineTemplates.apply(app.db, t.id, name.getText().toString(), bots.get(bot.getSelectedItemPosition()).optLong("id"), tz.getText().toString().trim(), instruction.getText().toString());
      h.refresh();
      return true;
    }, null);
  }

  private void newRoutine() {
    List<JSONObject> bots = app.db.rows("SELECT id,name FROM bots ORDER BY id");
    String[] bn = new String[bots.size()];
    for (int i = 0; i < bn.length; i++) bn[i] = bots.get(i).optString("name");
    LinearLayout f = ui.column();
    f.setPadding(ui.dp(20), ui.dp(12), ui.dp(20), ui.dp(12));
    EditText name = ui.field(f, "Name", "", false);
    Spinner bot = new Spinner(h.act()), target = new Spinner(h.act()), type = new Spinner(h.act());
    bot.setAdapter(new ArrayAdapter<>(h.act(), android.R.layout.simple_spinner_dropdown_item, bn));
    target.setAdapter(new ArrayAdapter<>(h.act(), android.R.layout.simple_spinner_dropdown_item, new String[] {"Runs on this phone (a bot answers an instruction)", "Runs on my PC (a runner tool, even when the phone is offline)"}));
    type.setAdapter(new ArrayAdapter<>(h.act(), android.R.layout.simple_spinner_dropdown_item, new String[] {"Daily", "Weekly", "Every N minutes"}));
    f.addView(ui.text("Bot", 12, Ui.ACCENT));
    f.addView(bot);
    f.addView(ui.text("Where it runs", 12, Ui.ACCENT));
    f.addView(target);
    EditText instruction = ui.field(f, "Phone routine: what should the bot do?", "", true);
    EditText ws = ui.field(f, "PC routine: workspace id", "main", false), tool = ui.field(f, "PC routine: tool (e.g. cmd.unit-tests or repo.search)", "", false);
    f.addView(ui.text("Schedule", 12, Ui.ACCENT));
    f.addView(type);
    EditText time = ui.field(f, "Time HH:MM (daily/weekly)", "09:00", false), days = ui.field(f, "Weekdays for weekly, 0=Mon … 6=Sun, comma separated", "0,1,2,3,4", false), mins = ui.field(f, "Minutes (interval; phone minimum 15)", "60", false), tz = ui.field(f, "Time zone", TimeZone.getDefault().getID(), false);
    String[] ov = {"skip", "queue"}, ms = {"skip", "run_once"};
    Switch overlap = ui.toggle(f, "If the previous run is still going, skip the new one", true);
    Switch missed = ui.toggle(f, "If a run was missed, skip it (off = run it once when possible)", true);
    ui.form("New routine (created switched off)", f, "Create", () -> {
      try {
        String typ = new String[] {"daily", "weekly", "interval"}[type.getSelectedItemPosition()];
        JSONObject sch = new JSONObject().put("type", typ);
        if (typ.equals("interval")) sch.put("minutes", Integer.parseInt(mins.getText().toString().trim()));
        else sch.put("time", time.getText().toString().trim());
        if (typ.equals("weekly")) {
          JSONArray d = new JSONArray();
          for (String s : days.getText().toString().split(",")) if (!s.trim().isEmpty()) d.put(Integer.parseInt(s.trim()));
          sch.put("days", d);
        }
        boolean pc = target.getSelectedItemPosition() == 1;
        Profile pcp = app.profiles.runnerProfile();
        if (pc && pcp == null) throw new IllegalArgumentException("Add your PC under Providers first.");
        if (pc && pcp.runner() == null) throw new IllegalArgumentException(VictorLinux.NO_RUNNER + ". “" + pcp.name + "” has no runner URL; add one under Providers.");
        String args = pc ? new JSONObject().put("workspace", ws.getText().toString().trim()).put("tool_args", new JSONObject()).toString() : "{}";
        Routines.create(app.db, name.getText().toString(), bots.get(bot.getSelectedItemPosition()).optLong("id"), pc ? "PC" : "PHONE", pc ? pcp.id : 0, instruction.getText().toString(), pc ? tool.getText().toString().trim() : "", args, tz.getText().toString().trim(), sch.toString(), ov[overlap.isChecked() ? 0 : 1], ms[missed.isChecked() ? 0 : 1]);
      } catch (NumberFormatException e) {
        throw new IllegalArgumentException("Minutes and weekdays must be numbers.");
      } catch (JSONException e) {
        throw new IllegalArgumentException("Bad schedule.");
      }
      h.refresh();
      return true;
    }, null);
  }

  // ------------------------------------------------------------------ web search
  private void webSearch(LinearLayout body) {
    body.addView(ui.text("WEB SEARCH", 11, Ui.ACCENT));
    body.addView(ui.heading("Search while you chat.", 28));
    body.addView(ui.text("A bot you switch on may search the web during chats you start, on a provider profile with tool calls on. Only the search words the bot writes go to the engine, never your chat. The results are sent to the bot's model provider as quoted data, and each search is listed under the reply. Your policy decides each search: PC only allows only a SearXNG on your own network. Both engines here are free.", 13, Ui.MUTED));
    WebSearch.Config cfg = WebSearch.load(app.kv);
    LinearLayout e = ui.card(body);
    e.addView(ui.heading("Engine: " + cfg.describe(), 17));
    e.addView(ui.button("Use Tavily (free, no account)", () -> ui.confirm("Use Tavily?", "Search words go to api.tavily.com. Without a key Tavily answers for free with a rate limit and no account. You can add your own free key (1,000 searches a month, no card) for a higher limit.", "Use Tavily", () -> { WebSearch.save(app.kv, WebSearch.Engine.TAVILY, "", ""); h.refresh(); }), cfg.engine != WebSearch.Engine.TAVILY));
    e.addView(ui.button("Use my SearXNG…", () -> searxForm(cfg), false));
    if (cfg.engine != WebSearch.Engine.OFF) e.addView(ui.button("Turn web search off", () -> { WebSearch.save(app.kv, WebSearch.Engine.OFF, "", ""); h.refresh(); }, false));
    if (cfg.engine == WebSearch.Engine.TAVILY) {
      boolean has = app.secrets.usable(WebSearch.SECRET_ID, WebSearch.TAVILY_BINDING);
      LinearLayout k = ui.card(body);
      k.addView(ui.heading(has ? "Tavily key: yours" : "Tavily key: none (keyless mode)", 17));
      k.addView(ui.text("Optional. Stored encrypted on this phone, bound to api.tavily.com, and never exported.", 12, Ui.MUTED));
      k.addView(ui.button(has ? "Replace my key…" : "Add my free Tavily key…", this::tavilyKeyForm, false));
      if (has) k.addView(ui.button("Remove my key", () -> ui.confirm("Remove key?", "Searches go back to keyless mode.", "Remove", () -> { app.secrets.remove(WebSearch.SECRET_ID); h.refresh(); }), false));
    }
    if (cfg.engine != WebSearch.Engine.OFF) e.addView(ui.button("Try a search…", () -> trySearch(cfg), false));
    LinearLayout b = ui.card(body);
    b.addView(ui.heading("Bots that may search", 17));
    List<JSONObject> bots = app.db.rows("SELECT id,name FROM bots ORDER BY id");
    if (bots.isEmpty()) b.addView(ui.text("No bots yet.", 12, Ui.MUTED));
    for (JSONObject bot : bots) {
      long id = bot.optLong("id");
      Switch sw = ui.toggle(b, bot.optString("name"), WebSearch.enabledFor(app.db, id));
      sw.setOnCheckedChangeListener((v, on) -> WebSearch.setEnabled(app.db, id, on));
    }
    if (cfg.engine == WebSearch.Engine.OFF) b.addView(ui.text("Pick an engine above first; until then no bot can search.", 12, Ui.WARN));
  }

  private void searxForm(WebSearch.Config cfg) {
    LinearLayout f = ui.column();
    f.setPadding(ui.dp(20), ui.dp(12), ui.dp(20), ui.dp(12));
    f.addView(ui.text("Your own SearXNG instance with the JSON format turned on (search.formats includes json in settings.yml). On your home network it counts as your PC for policy; on a public address it counts as cloud.", 12, Ui.MUTED));
    EditText url = ui.field(f, "Address (https://…)", cfg.searx, false);
    EditText pin = ui.field(f, "Certificate SHA-256 pin (only for a self-signed certificate)", cfg.pin, false);
    ui.form("Your SearXNG", f, "Save", () -> {
      WebSearch.save(app.kv, WebSearch.Engine.SEARXNG, url.getText().toString(), pin.getText().toString());
      h.refresh();
      return true;
    }, null);
  }

  private void tavilyKeyForm() {
    LinearLayout f = ui.column();
    f.setPadding(ui.dp(20), ui.dp(12), ui.dp(20), ui.dp(12));
    f.addView(ui.text("Create a free key at tavily.com (1,000 searches a month, no card). It is used only for api.tavily.com.", 12, Ui.MUTED));
    EditText key = ui.field(f, "Tavily API key", "", false);
    key.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
    ui.form("Tavily key", f, "Save", () -> {
      String k = key.getText().toString().trim();
      if (k.isEmpty() || k.length() > 200 || !k.matches("[A-Za-z0-9_\\-]+")) throw new IllegalArgumentException("That does not look like a Tavily key.");
      app.secrets.save(WebSearch.SECRET_ID, WebSearch.TAVILY_BINDING, k);
      h.refresh();
      return true;
    }, null);
  }

  private void trySearch(WebSearch.Config cfg) {
    LinearLayout f = ui.column();
    f.setPadding(ui.dp(20), ui.dp(12), ui.dp(20), ui.dp(12));
    f.addView(ui.text("These words go to " + cfg.describe() + ".", 12, Ui.MUTED));
    EditText q = ui.field(f, "Search for", "", false);
    ui.form("Try a search", f, "Search", () -> {
      String text = q.getText().toString();
      WebSearch ws = app.webSearch();
      if (ws == null) throw new IllegalStateException("Web search is off.");
      app.runAsync(() -> {
        JSONObject r;
        try {
          r = ws.call(new JSONObject().put("query", text), app.profiles.globalMode(), true);
        } catch (JSONException x) {
          return;
        }
        JSONObject res = r;
        h.act().runOnUiThread(() -> ui.info(res.optBoolean("is_error") ? "Not searched" : "Results", res.optString("text")));
      });
      return true;
    }, null);
  }

  // ------------------------------------------------------------------ MCP servers on the phone
  private void mcpServers(LinearLayout body) {
    body.addView(ui.text("MCP SERVERS", 11, Ui.ACCENT));
    body.addView(ui.heading("Tools on this phone.", 28));
    body.addView(ui.text("Add an MCP server that speaks Streamable HTTP or the older HTTP+SSE transport (VictorBots tries the newer one first): one running on this phone (for example in Termux, at http://127.0.0.1), on your home network, or online over https. Then choose, per bot, which of its tools the bot may use. Every call asks you first and shows the exact arguments; only tools the server marks read-only can be set to run without asking. Calls happen only in chats you start, on a profile with tool calls on, and your policy decides each server. What a tool returns goes to the bot's model provider. A server can use a bearer token, or an OAuth sign-in: tap Sign in and finish it in your browser (VictorBots never sees your password).", 13, Ui.MUTED));
    body.addView(ui.button("＋  Add an MCP server…", () -> mcpForm(null), true));
    List<JSONObject> bots = app.db.rows("SELECT id,name FROM bots ORDER BY id");
    for (McpTools.Server s : McpTools.servers(app.kv)) {
      LinearLayout c = ui.card(body);
      c.addView(ui.heading(s.id, 17));
      String signIn = McpAuth.status(app.kv, app.secrets, s, System.currentTimeMillis());
      c.addView(ui.text(s.url + (s.kind() == Policy.Kind.PC ? " · counts as your PC" : " · counts as cloud") + (!signIn.isEmpty() ? " · " + signIn : app.secrets.has(s.secretId()) ? " · token stored" : "") + (s.pin.isEmpty() ? "" : " · pinned"), 12, Ui.MUTED));
      for (JSONObject bot : bots) {
        McpTools.Grant g = McpTools.grant(app.db, bot.optLong("id"), s);
        if (!g.tools.isEmpty()) c.addView(ui.text(bot.optString("name") + ": " + String.join(", ", g.tools) + (g.noAsk.isEmpty() ? " (asks each time)" : " · without asking: " + String.join(", ", g.noAsk)), 12, Ui.ACCENT));
      }
      c.addView(ui.button("Choose tools for a bot…", () -> mcpPickBot(s), false));
      c.addView(ui.button(McpAuth.signedIn(app.kv, s) ? "Sign in again" : "Sign in (OAuth)…", () -> mcpSignIn(s), false));
      if (McpAuth.signedIn(app.kv, s))
        c.addView(ui.button("Sign out", () -> ui.confirm("Sign out of “" + s.id + "”?", "Its tokens are deleted from this phone. Bots can't use it until you sign in again.", "Sign out", () -> { McpAuth.signOut(app.kv, app.secrets, s); h.refresh(); }), false));
      c.addView(ui.button("Edit server…", () -> mcpForm(s), false));
      c.addView(ui.button("Remove", () -> ui.confirm("Remove “" + s.id + "”?", "Its token is deleted and no bot can use it any more.", "Remove", () -> { McpTools.remove(app.kv, app.db, app.secrets, s.id); h.refresh(); }), false));
    }
  }

  /** Finds the server's sign-in page (in the background) and opens it in the browser; MainActivity takes the answer. */
  private void mcpSignIn(McpTools.Server s) {
    ui.toast("Finding the sign-in page for " + s.host() + "…");
    app.runAsync(() -> {
      try {
        String url = McpAuth.begin(app.kv, app.secrets, s, McpAuth.LIVE, McpTools.LIVE, McpAuth.policy(app.profiles.globalMode(), true), System.currentTimeMillis());
        h.act().runOnUiThread(() -> {
          try {
            h.act().startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url)).addCategory(android.content.Intent.CATEGORY_BROWSABLE));
            ui.toast("Finish the sign-in in your browser; it comes back here.");
          } catch (android.content.ActivityNotFoundException e) {
            ui.info("No browser", "This phone has no browser to open the sign-in page.");
          }
        });
      } catch (Exception e) {
        h.act().runOnUiThread(() -> ui.info("Could not start the sign-in", String.valueOf(e.getMessage())));
      }
    });
  }

  /** Called by MainActivity with the browser's answer. */
  void mcpSignInReturned(String uri) {
    app.runAsync(() -> {
      String title, text;
      try {
        String id = McpAuth.finish(app.kv, app.secrets, uri, McpAuth.LIVE, McpAuth.policy(app.profiles.globalMode(), true), System.currentTimeMillis());
        title = "Signed in";
        text = "“" + id + "” is signed in. Choose its tools for a bot to use them.";
      } catch (Exception e) {
        title = "Sign-in not finished";
        text = String.valueOf(e.getMessage());
      }
      String t = title, x = text;
      h.act().runOnUiThread(() -> {
        h.go("More", "mcp", 0);
        ui.info(t, x);
      });
    });
  }

  private void mcpForm(McpTools.Server old) {
    LinearLayout f = ui.column();
    f.setPadding(ui.dp(20), ui.dp(12), ui.dp(20), ui.dp(12));
    EditText name = ui.field(f, "Short name (a-z, 0-9, -)", old == null ? "" : old.id, false);
    name.setEnabled(old == null);
    EditText url = ui.field(f, "Address of the MCP endpoint (https://…/mcp, or http://127.0.0.1:PORT/mcp on this phone)", old == null ? "" : old.url, false);
    EditText pin = ui.field(f, "Certificate SHA-256 pin (only for a self-signed certificate)", old == null ? "" : old.pin, false);
    EditText token = ui.field(f, old != null && app.secrets.has(old.secretId()) ? "Bearer token (leave empty to keep the stored one)" : "Bearer token (optional)", "", false);
    token.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
    ui.form(old == null ? "Add an MCP server" : "Edit “" + old.id + "”", f, "Save", () -> {
      String oldBinding = old == null ? "" : old.binding();
      McpTools.Server s = McpTools.save(app.kv, old == null ? name.getText().toString() : old.id, url.getText().toString(), pin.getText().toString());
      String t = token.getText().toString().trim();
      if (!t.isEmpty()) {
        if (t.length() > 4000 || t.matches(".*[\\s\\p{Cntrl}].*")) throw new IllegalArgumentException("The token has spaces or control characters.");
        app.secrets.save(s.secretId(), s.binding(), t);
      } else if (old != null && !oldBinding.equals(s.binding())) app.secrets.remove(s.secretId()); // never send an old token to a new address
      h.refresh();
      return true;
    }, null);
  }

  private void mcpPickBot(McpTools.Server s) {
    List<JSONObject> bots = app.db.rows("SELECT id,name FROM bots ORDER BY id");
    if (bots.isEmpty()) {
      ui.info("No bots", "Create a bot first.");
      return;
    }
    String[] names = new String[bots.size()];
    for (int i = 0; i < names.length; i++) names[i] = bots.get(i).optString("name");
    ui.choose("Which bot?", names, w -> {
      long bot = bots.get(w).optLong("id");
      Policy.Decision d = Policy.decide(app.profiles.globalMode(), s.kind(), Policy.Purpose.CHAT, true);
      if (!d.allowed) {
        ui.info("Not allowed by your policy", d.reason);
        return;
      }
      ui.toast("Asking " + s.host() + " for its tools…");
      app.runAsync(() -> {
        try {
          String token = McpAuth.token(app.kv, app.secrets, s, McpAuth.LIVE, McpAuth.policy(app.profiles.globalMode(), true), System.currentTimeMillis());
          List<JSONObject> tools;
          try (McpTools.Client client = new McpTools.Client(s, token, McpTools.LIVE, McpTools.LIVE_SSE)) {
            tools = client.tools();
          }
          h.act().runOnUiThread(() -> mcpPickTools(s, bot, names[w], tools));
        } catch (Exception e) {
          h.act().runOnUiThread(() -> ui.info("Could not list the tools", String.valueOf(e.getMessage())));
        }
      });
    });
  }

  private void mcpPickTools(McpTools.Server s, long bot, String botName, List<JSONObject> tools) {
    if (tools.isEmpty()) {
      ui.info("No usable tools", "The server listed no tools with a usable name (letters, digits, _ and -, at most 36 characters).");
      return;
    }
    McpTools.Grant g = McpTools.grant(app.db, bot, s);
    String[] labels = new String[tools.size()];
    boolean[] on = new boolean[tools.size()];
    Set<String> readOnly = new HashSet<>();
    for (int i = 0; i < labels.length; i++) {
      JSONObject t = tools.get(i);
      String n = t.optString("name");
      JSONObject ann = t.optJSONObject("annotations");
      boolean ro = ann != null && ann.optBoolean("readOnlyHint", false);
      if (ro) readOnly.add(n);
      labels[i] = n + (ro ? "  (server says read-only)" : "  (may change things)") + " — " + Ui.clip(t.optString("description"), 120);
      on[i] = g.tools.contains(n);
    }
    new android.app.AlertDialog.Builder(h.act()).setTitle("Tools “" + botName + "” may use").setMultiChoiceItems(labels, on, (d, i, checked) -> on[i] = checked).setNegativeButton("Cancel", null).setPositiveButton("Next", (d, x) -> {
      List<String> chosen = new ArrayList<>();
      for (int i = 0; i < on.length; i++) if (on[i]) chosen.add(tools.get(i).optString("name"));
      List<String> quietable = new ArrayList<>();
      for (String n : chosen) if (readOnly.contains(n)) quietable.add(n);
      if (quietable.isEmpty()) {
        McpTools.setGrant(app.db, bot, s, chosen, new ArrayList<String>(), readOnly);
        h.refresh();
        return;
      }
      boolean[] quiet = new boolean[quietable.size()];
      for (int i = 0; i < quiet.length; i++) quiet[i] = g.noAsk.contains(quietable.get(i));
      new android.app.AlertDialog.Builder(h.act()).setTitle("Run these without asking?").setMultiChoiceItems(quietable.toArray(new String[0]), quiet, (d2, i, checked) -> quiet[i] = checked)
          .setPositiveButton("Save", (d2, y) -> {
            List<String> nq = new ArrayList<>();
            for (int i = 0; i < quiet.length; i++) if (quiet[i]) nq.add(quietable.get(i));
            McpTools.setGrant(app.db, bot, s, chosen, nq, readOnly);
            h.refresh();
          }).setNegativeButton("Ask every time", (d2, y) -> {
            McpTools.setGrant(app.db, bot, s, chosen, new ArrayList<String>(), readOnly);
            h.refresh();
          }).show();
    }).show();
  }

  // ------------------------------------------------------------------ connectors
  private void connectors(LinearLayout body) {
    body.addView(ui.text("CONNECTORS", 11, Ui.ACCENT));
    body.addView(ui.heading("Read-only repository access.", 26));
    body.addView(ui.text("A connector is an MCP server your PC runner is configured to expose, limited by the runner to read-only tools. You enable it per bot and can revoke it any time. VictorBots does not install or run MCP servers; the runner owner configures them. Attached results are quoted as untrusted data.", 13, Ui.MUTED));
    Profile pc = app.profiles.runnerProfile();
    if (pc == null) {
      body.addView(ui.text("Add your PC under Providers first.", 13, Ui.WARN));
      return;
    }
    if (pc.runner() == null) {
      body.addView(ui.text(VictorLinux.NO_RUNNER + ". “" + pc.name + "” has no runner URL; add one under Providers to use connectors.", 13, Ui.WARN));
      return;
    }
    body.addView(ui.button("Load connectors from the runner", () -> app.runAsync(() -> {
      try {
        JSONObject o = RunnerClient.forProfile(pc, app.secrets).connectors();
        JSONArray a = o.getJSONArray("connectors");
        h.act().runOnUiThread(() -> offer(a, pc));
      } catch (Exception e) {
        h.act().runOnUiThread(() -> ui.info("Runner unreachable", String.valueOf(e.getMessage())));
      }
    }), true));
    for (JSONObject r : app.db.rows("SELECT bc.*,b.name bname FROM bot_connectors bc JOIN bots b ON b.id=bc.bot WHERE bc.connector NOT LIKE 'phone-%'")) {
      LinearLayout c = ui.card(body);
      c.addView(ui.heading(r.optString("bname") + " → " + r.optString("connector"), 16));
      c.addView(ui.text("Tools allowed: " + r.optString("tools"), 12, Ui.MUTED));
      boolean auto = r.optInt("auto") == 1 && !r.optString("workspace").isEmpty();
      c.addView(ui.text(auto ? "The bot may call these tools itself in workspace “" + r.optString("workspace") + "”. Read-only; each call is listed under its reply." : "Owner-driven only: the bot cannot call these tools; you attach a read from the chat.", 12, auto ? Ui.ACCENT : Ui.MUTED));
      c.addView(ui.button(auto ? "Change or stop model use" : "Let the bot call these tools", () -> modelUse(r.optLong("bot"), r.optString("connector")), false));
      c.addView(ui.button("Revoke", () -> { app.db.update("DELETE FROM bot_connectors WHERE bot=? AND connector=?", r.optLong("bot"), r.optString("connector")); h.refresh(); }, false));
    }
  }

  /** Asks for the workspace the bot's own tool calls run in. Empty = switch model use off. */
  private void modelUse(long bot, String connector) {
    LinearLayout f = ui.column();
    f.setPadding(ui.dp(20), ui.dp(12), ui.dp(20), ui.dp(12));
    f.addView(ui.text("Lets this bot's model request the connector's read-only tools while you chat, only for chats you start and only on a provider profile with tool calls switched on. The runner still enforces its read-only list, and the results are sent to the model's provider, so a cloud provider would see them. Leave the workspace empty to keep reads owner-driven.", 12, Ui.MUTED));
    JSONObject cur = app.db.one("SELECT workspace FROM bot_connectors WHERE bot=? AND connector=?", bot, connector);
    EditText ws = ui.field(f, "Workspace id on the runner", cur == null ? "" : cur.optString("workspace"), false);
    ui.form("Model use of “" + connector + "”", f, "Save", () -> {
      String w = ws.getText().toString().trim();
      if (!w.isEmpty() && !w.matches("[A-Za-z0-9_-]{1,32}")) throw new IllegalArgumentException("Workspace ids use letters, digits, - and _ (max 32).");
      app.db.update("UPDATE bot_connectors SET workspace=?,auto=? WHERE bot=? AND connector=?", w, w.isEmpty() ? 0 : 1, bot, connector);
      h.refresh();
      return true;
    }, null);
  }

  private void offer(JSONArray conns, Profile pc) {
    try {
      String[] names = new String[conns.length()];
      for (int i = 0; i < names.length; i++) names[i] = conns.getJSONObject(i).getString("id") + " — " + conns.getJSONObject(i).getJSONArray("tools");
      if (names.length == 0) {
        ui.info("None configured", "The runner exposes no connectors. See MANUAL.md → Connectors.");
        return;
      }
      ui.choose("Connector", names, w -> {
        try {
          JSONObject conn = conns.getJSONObject(w);
          List<JSONObject> bots = app.db.rows("SELECT id,name FROM bots ORDER BY id");
          String[] bn = new String[bots.size()];
          for (int i = 0; i < bn.length; i++) bn[i] = bots.get(i).optString("name");
          ui.choose("Enable for which bot?", bn, k -> {
            long bot = bots.get(k).optLong("id");
            if (conn.optString("id").startsWith("phone-")) {
              ui.info("Name reserved", "Names starting with “phone-” are reserved for this phone's own tools (web search, MCP servers). Rename the connector on the runner.");
              return;
            }
            app.db.update("INSERT OR REPLACE INTO bot_connectors(bot,connector,profile,tools) VALUES(?,?,?,?)", bot, conn.optString("id"), pc.id, conn.optJSONArray("tools").toString());
            modelUse(bot, conn.optString("id"));
          });
        } catch (JSONException e) {
          h.error(e);
        }
      });
    } catch (JSONException e) {
      h.error(e);
    }
  }

  /** Owner-driven read: pick a tool and arguments; the result becomes a quoted attachment for this message. */
  void connectorAttach(long botId, Attach done) {
    List<JSONObject> rows = app.db.rows("SELECT * FROM bot_connectors WHERE bot=? AND connector NOT LIKE 'phone-%'", botId);
    if (rows.isEmpty()) {
      ui.info("No connector enabled", "Enable a read-only connector for this bot under More → Connectors.");
      return;
    }
    JSONObject c = rows.get(0);
    JSONArray tools;
    try { tools = new JSONArray(c.optString("tools")); } catch (JSONException e) { return; }
    String[] tn = new String[tools.length()];
    for (int i = 0; i < tn.length; i++) tn[i] = tools.optString(i);
    ui.choose("Tool on " + c.optString("connector"), tn, w -> {
      LinearLayout f = ui.column();
      f.setPadding(ui.dp(20), ui.dp(12), ui.dp(20), ui.dp(12));
      EditText path = ui.field(f, "Path (absolute path inside the runner's workspace)", "", false), ws = ui.field(f, "Workspace id", "main", false), extra = ui.field(f, "Search pattern (search_files only)", "", false);
      ui.form("Read through the connector", f, "Read", () -> {
        Profile pc = app.profiles.get(c.optLong("profile"));
        JSONObject args = new JSONObject();
        try {
          args.put("path", path.getText().toString().trim());
          if (!extra.getText().toString().isEmpty()) args.put("pattern", extra.getText().toString());
        } catch (JSONException e) {
          return false;
        }
        String tool = tn[w], wsid = ws.getText().toString().trim(), cid = c.optString("connector");
        app.runAsync(() -> {
          try {
            JSONObject res = RunnerClient.forProfile(pc, app.secrets).connectorCall(cid, tool, args, wsid);
            String text = res.optString("text");
            h.act().runOnUiThread(() -> done.accept(cid + ":" + tool + " " + args.optString("path"), Ui.clip(text, Attachments.MAX_SOURCE_CHARS)));
          } catch (Exception e) {
            h.act().runOnUiThread(() -> ui.info("Not read", String.valueOf(e.getMessage())));
          }
        });
        return true;
      }, null);
    });
  }

  // ------------------------------------------------------------------ tasks
  private void tasks(LinearLayout body) {
    body.addView(ui.text("KEEP WORK VISIBLE", 11, Ui.ACCENT));
    body.addView(ui.heading("Your next moves.", 28));
    body.addView(ui.text("Task drafts are notes for you. Status changes here are manual and are not evidence that anything ran. Use Jobs for real execution.", 13, Ui.MUTED));
    body.addView(ui.button("＋  New task", () -> {
      LinearLayout f = ui.column();
      f.setPadding(ui.dp(20), ui.dp(12), ui.dp(20), ui.dp(12));
      EditText title = ui.field(f, "Title", "", false), details = ui.field(f, "Instructions", "", true);
      ui.form("New task draft", f, "Save", () -> { Rules.length(title.getText().toString(), 80, "Title"); Rules.length(details.getText().toString(), 12000, "Instructions"); app.store.task(title.getText().toString(), details.getText().toString()); h.refresh(); return true; }, null);
    }, true));
    for (JSONObject t : app.db.rows("SELECT * FROM tasks ORDER BY id DESC")) {
      LinearLayout c = ui.card(body);
      c.addView(ui.text(t.optString("status").toUpperCase(Locale.ROOT) + " (manual)", 10, Ui.ACCENT));
      c.addView(ui.heading(t.optString("title"), 17));
      TextView d = ui.text(t.optString("body"), 13, Ui.MUTED);
      d.setMaxLines(5);
      c.addView(d);
      c.addView(ui.button("Make this a job draft…", () -> ((MainActivity) h.act()).newJobFromTask(t.optString("title"), t.optString("body")), false));
      c.addView(ui.button("Change status", () -> ui.choose("Manual status", new String[] {"Draft", "In progress (manual)", "Done (manual)", "Cancelled (manual)"}, w -> { app.db.update("UPDATE tasks SET status=? WHERE id=?", new String[] {"Draft", "In progress (manual)", "Done (manual)", "Cancelled (manual)"}[w], t.optLong("id")); h.refresh(); }), false));
      c.addView(ui.button("Delete", () -> { app.db.update("DELETE FROM tasks WHERE id=?", t.optLong("id")); h.refresh(); }, false));
    }
  }

  // ------------------------------------------------------------------ bot folders
  private void folders(LinearLayout body) {
    android.content.SharedPreferences prefs = h.act().getSharedPreferences("settings", 0);
    BotFolders.State st = BotFolderAccess.state(h.act(), prefs);
    body.addView(ui.text("BOT FOLDERS", 11, Ui.ACCENT));
    body.addView(ui.heading("Where bots save files.", 28));
    body.addView(ui.text("Choose one folder, for example Documents/VictorBots. Each bot gets its own subfolder named after it, and \"Save to the bot folder\" and conversation exports write new files only there. VictorBots never reads, changes or deletes files in it, and asks for no storage permission beyond this one folder. The location stays on this phone and is never part of a backup.", 13, Ui.MUTED));
    LinearLayout c = ui.card(body);
    c.addView(ui.heading(st == BotFolders.State.OK ? "Folder: " + BotFolderAccess.label(prefs) : st == BotFolders.State.REVOKED ? "Access removed" : "No folder chosen", 17));
    c.addView(ui.text(BotFolders.describe(st), 12, st == BotFolders.State.REVOKED ? Ui.WARN : Ui.FG));
    c.addView(ui.button(st == BotFolders.State.NONE ? "Choose folder…" : "Choose a different folder…", () -> ((MainActivity) h.act()).chooseBotFolder(), true));
    if (st != BotFolders.State.NONE)
      c.addView(ui.button("Forget this folder", () -> ui.confirm("Forget the bot folder?", "VictorBots gives back its access to this folder. Files already saved there stay where they are.", "Forget", () -> {
        BotFolderAccess.forget(h.act(), prefs);
        h.refresh();
      }), false));
    if (st == BotFolders.State.OK) {
      List<JSONObject> bots = app.db.rows("SELECT name,uid FROM bots ORDER BY id");
      if (!bots.isEmpty()) {
        LinearLayout list = ui.card(body);
        list.addView(ui.heading("Subfolders", 17));
        StringBuilder b = new StringBuilder();
        for (JSONObject r : bots) b.append(r.optString("name")).append(" → ").append(BotFolders.folderName(r.optString("name"), r.optString("uid"))).append('\n');
        list.addView(ui.text(b.toString().trim() + "\n\nA subfolder is created the first time that bot saves something.", 12, Ui.MUTED));
      }
    }
  }

  // ------------------------------------------------------------------ backup
  private String pendingImport;

  private void backup(LinearLayout body) {
    body.addView(ui.text("BACKUP", 11, Ui.ACCENT));
    body.addView(ui.heading("Export and restore.", 28));
    body.addView(ui.text("Exports are plain JSON you choose where to save. They never contain API keys or tokens, avatar images, job logs, or your policy. Restore shows a preview first, keeps what you already have by default, and refuses malformed or oversized files. Imported routines arrive switched off.", 13, Ui.MUTED));
    body.addView(ui.button("Export workspace (version " + Backup.VERSION + ")", () -> h.startForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/json").addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE, "Victorious-Framework-VictorBots.json"), MainActivity.EXPORT), false));
    body.addView(ui.button("Restore from a backup file…", () -> h.startForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("application/json").addCategory(Intent.CATEGORY_OPENABLE), MainActivity.IMPORT), true));
    if (pendingImport != null) {
      Backup.Preview pv = Backup.preview(app.db, pendingImport);
      LinearLayout c = ui.card(body);
      c.addView(ui.heading("Restore preview", 18));
      c.addView(ui.text(pv.text(), 12, pv.ok() ? Ui.FG : Ui.BAD));
      if (pv.ok()) {
        c.addView(ui.button("Restore, keeping my versions on conflict", () -> doImport(Backup.OnConflict.SKIP), true));
        c.addView(ui.button("Restore, adding conflicting items as copies", () -> doImport(Backup.OnConflict.KEEP_BOTH), false));
      }
      c.addView(ui.button("Discard", () -> { pendingImport = null; h.refresh(); }, false));
    }
  }

  void importChosen(String text) {
    pendingImport = text;
    h.go("More", "backup", 0);
  }

  private void doImport(Backup.OnConflict oc) {
    String text = pendingImport;
    pendingImport = null;
    Backup.Preview r = Backup.apply(app.db, text, oc);
    ui.info(r.ok() ? "Restored" : "Nothing was changed", r.text());
    h.refresh();
  }

  // ------------------------------------------------------------------ capability tiers
  private void tiers(LinearLayout body) {
    long now = System.currentTimeMillis();
    Tiers.Report rep = Tiers.load(app.kv);
    body.addView(ui.text("CAPABILITY TIERS", 11, Ui.ACCENT));
    body.addView(ui.heading("What can run, and who runs it.", 28));
    LinearLayout why = ui.card(body);
    why.addView(ui.text("VictorBots never runs anything privileged. It has no Shizuku code, no root code and no shell. Privileged actions, if you ever use them, run in DroidCommand AI, which shows its own Allow screen for every action. VictorBots only proposes, shows you the tier an action needs, and keeps an audit log. Two independent approvals, no standing grants.", 13, Ui.MUTED));
    for (Policy.Tier t : Policy.Tier.values()) {
      LinearLayout c = ui.card(body);
      Tiers.Status st = rep.of(t, now);
      c.addView(ui.text("TIER " + t.ordinal() + " · " + t.label.toUpperCase(Locale.ROOT), 10, Ui.ACCENT));
      c.addView(ui.heading(st.label, 20));
      if (t == Policy.Tier.NON_ROOT) {
        c.addView(ui.text("Always on. Everything VictorBots does needs no privileges. DroidCommand's read-only capabilities (for example listing apps) are sent only after you tap Allow in DroidCommand.", 12, Ui.MUTED));
      } else if (t == Policy.Tier.BROWSER) {
        c.addView(ui.text(st == Tiers.Status.AVAILABLE
            ? "DroidCommand reported " + rep.browserCapabilities.size() + " of " + BrowserExec.ALL.size() + " Victorious Browser capabilities on the last check. Discovering capabilities never turns this switch on."
            : st == Tiers.Status.UNKNOWN
                ? "The last capability check is old or unclear. Ask DroidCommand again."
                : "DroidCommand has not reported Victorious Browser capabilities yet. Ask DroidCommand below (read-only).", 12, Ui.MUTED));
        Switch sw = ui.toggle(c, "Allow VictorBots to send Victorious Browser actions to DroidCommand (off by default)", Policy.tierSwitchOn(app.kv, t));
        sw.setOnCheckedChangeListener((b, on) -> Policy.setTierSwitch(app.kv, t, on));
        c.addView(ui.text("Read and navigate actions still ask for Allow in DroidCommand. Click, type, and submit also pause for Approve/Reject inside Victorious Browser and are never auto-confirmed. Page text from browser.page.read is marked as untrusted outside content.", 11, Ui.WARN));
      } else if (t == Policy.Tier.ISLAND) {
        c.addView(ui.text(st == Tiers.Status.AVAILABLE
            ? "DroidCommand listed VictorLaunch Island app control on the last check. Discovering capabilities never turns this switch on."
            : st == Tiers.Status.UNKNOWN
                ? "The last capability check is old or unclear. Ask DroidCommand again."
                : "DroidCommand has not listed VictorLaunch Island app control yet. Ask DroidCommand below (read-only).", 12, Ui.MUTED));
        Switch sw = ui.toggle(c, "Allow VictorBots to send VictorLaunch Island app requests to DroidCommand (off by default)", Policy.tierSwitchOn(app.kv, t));
        sw.setOnCheckedChangeListener((b, on) -> Policy.setTierSwitch(app.kv, t, on));
        c.addView(ui.text("Only apps inside VictorLaunch's Island work profile: list them, freeze, unfreeze, hide or unhide one, or set one runtime permission. DroidCommand asks for Allow, and VictorLaunch asks again for every change. Your personal apps are never reached this way.", 11, Ui.WARN));
      } else {
        c.addView(ui.text(st == Tiers.Status.AVAILABLE ? "DroidCommand reports this tier as available." : st == Tiers.Status.UNKNOWN ? "The last report is old or unclear. Ask DroidCommand again." : "DroidCommand does not report this tier as available, so actions needing it show as unavailable and nothing is sent.", 12, Ui.MUTED));
        Switch sw = ui.toggle(c, "Let VictorBots consider actions that need " + t.label + " (off by default)", Policy.tierSwitchOn(app.kv, t));
        sw.setOnCheckedChangeListener((b, on) -> Policy.setTierSwitch(app.kv, t, on));
        c.addView(ui.text(t == Policy.Tier.SHIZUKU
            ? "When this is on, VictorBots sends only read-only checks (device state, and app info or recent crashes for one app you name) and APK installs you approve, and only while DroidCommand reports this tier as available. DroidCommand still asks for Allow. Every other Shizuku action stays unsent."
            : "Even when this is on, this version of VictorBots does not send privileged actions. The switch only records your choice for the future.", 11, Ui.WARN));
      }
    }
    LinearLayout ask = ui.card(body);
    ask.addView(ui.text(rep.checkedAt == 0 ? "Not asked yet. Shizuku and root show as unavailable until DroidCommand reports them." : "Last asked " + new Date(rep.checkedAt) + ". " + rep.source, 12, Ui.MUTED));
    ask.addView(ui.text("Asking is read-only: it sends no action. A DroidCommand build without tier reporting leaves both optional tiers unavailable.", 11, Ui.MUTED));
    ask.addView(ui.button("Ask DroidCommand which tiers it reports", () -> askTiers(), false));
    LinearLayout perBot = ui.card(body);
    perBot.addView(ui.text("PER-BOT APP & TASK ACCESS", 10, Ui.ACCENT));
    perBot.addView(ui.text("Each bot also has its own switches for which apps it may use and which tasks inside each app. They are all off by default and can only narrow what the switches above allow.", 12, Ui.MUTED));
    perBot.addView(ui.button("App & task access for one bot", () -> h.go("More", "botaccess", 0), false));
    perBot.addView(ui.button("Capability browser (read-only)", () -> h.go("More", "capabilities", 0), false));
    body.addView(ui.text("AUDIT LOG", 11, Ui.ACCENT));
    body.addView(ui.text("Every decision about sending an action to DroidCommand, newest first. It keeps the last " + AuditLog.MAX_ENTRIES + " entries on this phone, stores a short hash instead of arguments, and is not part of backups. Only a receipt marked executed counts as success.", 12, Ui.MUTED));
    List<AuditLog.Entry> entries = app.audit.list();
    if (entries.isEmpty()) body.addView(ui.text("Nothing yet.", 13, Ui.MUTED));
    for (int i = 0; i < Math.min(30, entries.size()); i++) {
      AuditLog.Entry e = entries.get(i);
      LinearLayout c = ui.card(body);
      c.addView(ui.text(e.label(), 13, e.isSuccess() ? Ui.ACCENT : Ui.WARN));
      c.addView(ui.text(e.capability + " · tier " + e.tier + (e.argsHash.isEmpty() ? "" : " · args #" + e.argsHash) + "\n" + new Date(e.time) + (e.note.isEmpty() ? "" : "\n" + e.note), 11, Ui.MUTED));
    }
  }

  // ------------------------------------------------------------------ per-bot app & task access
  private void botAccess(LinearLayout body, long botId) {
    body.addView(ui.text("APP & TASK ACCESS", 11, Ui.ACCENT));
    List<JSONObject> bots = app.db.rows("SELECT id,name FROM bots ORDER BY name COLLATE NOCASE, id");
    JSONObject bot = botId > 0 ? app.db.one("SELECT id,name FROM bots WHERE id=?", botId) : null;
    if (bot == null) {
      body.addView(ui.heading("Choose a bot.", 28));
      body.addView(ui.text("Pick a bot to choose which apps it may use and which tasks inside each app. Every app and every task is off for every bot until you turn it on.", 13, Ui.MUTED));
      if (bots.isEmpty()) body.addView(ui.text("No bots yet.", 13, Ui.MUTED));
      for (JSONObject b : bots) {
        long id = b.optLong("id");
        body.addView(ui.button(b.optString("name"), () -> h.go("More", "botaccess", id), false));
      }
      return;
    }
    String botName = bot.optString("name");
    body.addView(ui.heading(botName, 28));
    if (bots.size() > 1) body.addView(ui.button("Choose another bot", () -> h.go("More", "botaccess", 0), false));
    LinearLayout why = ui.card(body);
    why.addView(ui.text("Every app and every task is OFF by default for every bot. These switches only narrow access: the global switch under More → Capability tiers must also be on, DroidCommand still asks you to Allow every request, and click, type and submit still pause for Approve/Reject inside Victorious Browser. Discovering capabilities, importing a backup, character card or pack, and starter bots never turn anything on here.", 13, Ui.MUTED));
    final long id = botId;
    for (BotAppAccess.App a : BotAppAccess.appsFor(app.kv)) {
      LinearLayout c = ui.card(body);
      c.addView(ui.text("APP · " + a.label.toUpperCase(Locale.ROOT), 10, Ui.ACCENT));
      c.addView(ui.heading(a.label, 20));
      if (BotAppAccess.BROWSER.equals(a.id)) {
        if (!Policy.tierSwitchOn(app.kv, Policy.Tier.BROWSER))
          c.addView(ui.text("The global Victorious Browser switch under More → Capability tiers is OFF. Both that switch and this bot's switches must be ON before this bot can use Victorious Browser.", 12, Ui.WARN));
      } else if ("island".equals(a.id)) {
        if (!Policy.tierSwitchOn(app.kv, Policy.Tier.ISLAND))
          c.addView(ui.text("The global VictorLaunch Island switch under More → Capability tiers is OFF. Both that switch and this bot's switches must be ON before this bot can ask for Island app changes.", 12, Ui.WARN));
      } else {
        c.addView(ui.text("Listed from what DroidCommand reported. This version of VictorBots sends only Victorious Browser actions, VictorLaunch Island app requests and DroidCommand's read-only app list, so these tasks stay unsent even when switched on here.", 12, Ui.WARN));
      }
      boolean appOn = BotAppAccess.isAppAllowed(app.kv, id, a.id);
      Switch appSw = ui.toggle(c, "Allow this bot to use " + a.label + " (off by default)", appOn);
      appSw.setOnCheckedChangeListener((b, on) -> {
        BotAppAccess.setAppAllowed(app.kv, id, a.id, on);
        h.refresh();
      });
      if (!appOn) c.addView(ui.text(a.label + " is off for " + botName + ", so all of its tasks are blocked for this bot. Turn the app on to change its tasks.", 12, Ui.MUTED));
      boolean mutationsHeader = false, readHeader = false;
      for (String cap : a.capabilities) {
        if (BotAppAccess.BROWSER.equals(a.id)) {
          if (!BrowserExec.isMutation(cap) && !readHeader) {
            c.addView(ui.text("READ & NAVIGATE", 10, Ui.ACCENT));
            readHeader = true;
          } else if (BrowserExec.isMutation(cap) && !mutationsHeader) {
            c.addView(ui.text("INTERACTIVE (needs Approve in Victorious Browser)", 10, Ui.ACCENT2));
            mutationsHeader = true;
          }
        }
        Switch ts = ui.toggle(c, BotAppAccess.taskLabel(cap), BotAppAccess.taskSwitchOn(app.kv, id, cap));
        ts.setEnabled(appOn);
        ts.setOnCheckedChangeListener((b, on) -> BotAppAccess.setTaskAllowed(app.kv, id, cap, on));
      }
      if (a.capabilities.isEmpty()) c.addView(ui.text("No tasks listed for this app.", 12, Ui.MUTED));
      final String appId = a.id;
      final String appLabel = a.label;
      TextView scope = ui.text(BotAppAccess.accountScopeSummary(app.kv, id, appId), 12, Ui.FG);
      scope.setContentDescription(appLabel + " " + BotAppAccess.accountScopeSummary(app.kv, id, appId));
      c.addView(scope);
      Button accounts = ui.button("Allowed accounts…", () -> editAllowedAccounts(id, botName, appId, appLabel), false);
      accounts.setContentDescription("Allowed accounts for " + botName + " in " + appLabel);
      c.addView(accounts);
    }
  }

  /**
   * Owner editor for one bot's allowed accounts / profiles in one app. Blank clears the list, which means no
   * account restriction beyond the app and task switches. Saving never turns an app or task switch on.
   */
  private void editAllowedAccounts(long botId, String botName, String appId, String appLabel) {
    LinearLayout f = ui.column();
    f.setPadding(ui.dp(20), ui.dp(12), ui.dp(20), ui.dp(12));
    f.addView(ui.text("Limit " + botName + " to specific accounts, profiles or SIM slots in " + appLabel
        + ". Leave this empty to allow any account (the app and task switches still apply). When the list is not empty, a request from this bot for "
        + appLabel + " is sent only if it names one of these ids in account_id, profile_id, account, profile or sim_slot. Ids are matched ignoring upper and lower case.", 12, Ui.MUTED));
    EditText in = ui.field(f, "Allowed accounts or profiles (separate with commas or new lines)",
        String.join(", ", BotAppAccess.allowedAccounts(app.kv, botId, appId)), true);
    in.setContentDescription("Allowed accounts or profiles for " + botName + " in " + appLabel);
    final android.app.AlertDialog[] dlg = new android.app.AlertDialog[1];
    f.addView(ui.button("Clear allowed accounts", () -> {
      BotAppAccess.setAllowedAccounts(app.kv, botId, appId, "");
      ui.toast("Allowed accounts cleared for " + appLabel + ". Any account is allowed again; the app and task switches still apply.");
      if (dlg[0] != null) dlg[0].dismiss();
      h.refresh();
    }, false));
    dlg[0] = ui.form("Allowed accounts · " + appLabel, f, "Save", () -> {
      String err = BotAppAccess.setAllowedAccounts(app.kv, botId, appId, in.getText().toString());
      if (err != null) {
        ui.info("Not saved", err);
        return false;
      }
      h.refresh();
      return true;
    }, null);
  }

  private void askTiers() {
    try {
      android.content.SharedPreferences sp = h.act().getSharedPreferences("settings", 0);
      DcaBridge.verify(h.act(), sp.getString("pin", DcaBridge.DEBUG_PIN));
      sp.edit().remove("dca_exec_job").remove("dca_exec_check").putBoolean("dca_exec_discover", true).commit();
      app.gate.discover(new DcaExecSender(h), Ids.uid());
    } catch (Exception e) {
      h.act().getSharedPreferences("settings", 0).edit().remove("dca_exec_discover").commit();
      h.error(e);
    }
  }

  // ------------------------------------------------------------------ DroidCommand
  private void dcaLink(LinearLayout body) {
    android.content.SharedPreferences prefs = h.act().getSharedPreferences("settings", 0);
    body.addView(ui.text("DROIDCOMMAND AI", 11, Ui.ACCENT));
    body.addView(ui.heading("Same-device link.", 28));
    LinearLayout status = ui.card(body);
    try {
      DcaBridge.verify(h.act(), prefs.getString("pin", DcaBridge.DEBUG_PIN));
      status.addView(ui.text("Installed · signing certificate matches the pin", 14, Ui.ACCENT));
    } catch (android.content.pm.PackageManager.NameNotFoundException e) {
      status.addView(ui.text("Not installed on this device", 14, Ui.WARN));
    } catch (Exception e) {
      status.addView(ui.text("Certificate not trusted · requests blocked", 14, Ui.WARN));
    }
    status.addView(ui.text("Text chat (COMPANION_ASSIST): " + (prefs.getBoolean("dca_verified", false) ? "a reply was received before" : "not verified yet") + ". A matching certificate alone does not prove registration.\nExecution (COMPANION_EXEC): separate contract, needs a DroidCommand build that includes it. Discovery/receipt/Allow all happen in DroidCommand; VictorBots has no approve button of its own.", 12, Ui.MUTED));
    status.addView(ui.button("Guided setup: Connect DroidCommand", () -> h.go("More", "connect", 0), true));
    status.addView(ui.button("Capability tiers and audit log", () -> h.go("More", "tiers", 0), false));
    status.addView(ui.button("Show installed fingerprint", () -> { try { ui.info("DroidCommand SHA-256", DcaBridge.fingerprint(h.act())); } catch (Exception e) { h.error(e); } }, false));
    LinearLayout comms = ui.card(body);
    comms.addView(ui.text("Messaging (COMPANION_COMMS)", 14, Ui.ACCENT));
    comms.addView(ui.text("The unattended contract for texting tools. VictorBots only asks and shows the answer: allowing this app, every grant and every approval happen in DroidCommand. This check sends nothing to anyone; it asks DroidCommand what it can do right now.", 12, Ui.MUTED));
    String trustedPin = prefs.getString("pin", DcaBridge.DEBUG_PIN);
    List<Button> commsButtons = new ArrayList<>();
    commsButtons.add(ui.button("Check messaging connection", () ->
        commsTask("Messaging connection", trustedPin, commsButtons, client -> CommsCodec.describe(client.discover())), false));
    commsButtons.add(ui.button("List conversations shared with the assistant", () ->
        commsTask("Shared conversations", trustedPin, commsButtons, client -> {
          Map<String, String> args = new LinkedHashMap<>();
          args.put("limit", "10");
          return CommsCodec.describeConversations(LIST_FOLLOW_UP.ask(client, "communications.list_conversations", args, "Owner check from the DroidCommand screen"));
        }), false));
    commsButtons.add(ui.button("Draft a reply from saved history", () ->
        commsReplyTask(trustedPin, commsButtons, client -> {
          Map<String, String> args = new LinkedHashMap<>();
          args.put("limit", "100");
          return PICK_FOLLOW_UP.ask(client, "communications.list_conversations", args, "Owner choosing a saved conversation");
        }, reply -> chooseConversation(reply, trustedPin, commsButtons)), true));
    commsButtons.add(ui.button("Browse shared conversation folders", () ->
        commsReplyTask(trustedPin, commsButtons, client -> {
          Map<String, String> args = new LinkedHashMap<>();
          args.put("limit", "100");
          return FOLDER_CONVERSATIONS.ask(client, "communications.list_conversations", args, "Owner choosing a conversation for folder browsing");
        }, reply -> chooseFolderConversation(reply, trustedPin, commsButtons)), false));
    for (Button b : commsButtons) {
      b.setEnabled(!CommsClient.busy());
      comms.addView(b);
    }
    LinearLayout form = ui.card(body);
    EditText pin = ui.field(form, "Trusted DroidCommand certificate SHA-256", prefs.getString("pin", DcaBridge.DEBUG_PIN), true);
    form.addView(ui.button("Save pin", () -> { try { prefs.edit().putString("pin", Rules.pin(pin.getText().toString())).putBoolean("dca_verified", false).apply(); ui.toast("Pin saved"); h.refresh(); } catch (Exception e) { h.error(e); } }, true));
  }

  private static final CommsFollowUp PICK_FOLLOW_UP = new CommsFollowUp();
  private static final CommsFollowUp DRAFT_FOLLOW_UP = new CommsFollowUp();

  private static final CommsFollowUp FOLDER_CONVERSATIONS = new CommsFollowUp();
  private static final CommsFollowUp FOLDER_ROOTS = new CommsFollowUp();
  private static final CommsFollowUp FOLDER_CHILDREN = new CommsFollowUp();

  private void chooseFolderConversation(CommsCodec.Reply reply, String pin, List<Button> buttons) {
    List<CommsCodec.ConversationChoice> choices = CommsCodec.conversationChoices(reply);
    if (choices == null || choices.isEmpty()) {
      ui.info("Shared folders", choices == null ? CommsCodec.describe(reply) : "No shared conversation is available.");
      return;
    }
    String[] labels = new String[choices.size()];
    for (int i = 0; i < labels.length; i++) labels[i] = choices.get(i).label();
    new android.app.AlertDialog.Builder(h.act()).setTitle("Choose conversation for folder browsing")
        .setItems(labels, (dialog, index) -> chooseFolderActor(choices.get(index), pin, buttons))
        .setNegativeButton("Cancel", null).show();
  }

  /** Use the stored immutable bot UID, never a display name or a typed actor ID. */
  private void chooseFolderActor(CommsCodec.ConversationChoice conversation, String pin, List<Button> buttons) {
    List<JSONObject> bots = app.db.rows("SELECT id,name,uid FROM bots ORDER BY id");
    List<String> ids = new ArrayList<>();
    List<String> labels = new ArrayList<>();
    ids.add(null);
    labels.add("Owner (no bot identity)");
    Set<String> seen = new HashSet<>();
    for (JSONObject bot : bots) {
      String uid = bot.optString("uid");
      if (!uid.matches("[A-Za-z0-9_-]{1,80}") || !seen.add(uid)) continue;
      ids.add(uid);
      labels.add(Redact.snippet(bot.optString("name"), 80) + " · " + uid);
    }
    new android.app.AlertDialog.Builder(h.act())
        .setTitle("Browse as owner or selected bot")
        .setItems(labels.toArray(new String[0]), (d, i) -> requestFolderListing(conversation, null, ids.get(i), pin, buttons))
        .setNegativeButton("Cancel", null).show();
  }

  /** Metadata only. A request never opens a file, grants permissions, or sends an attachment. */
  private void requestFolderListing(CommsCodec.ConversationChoice conversation, String folder, String botId, String pin, List<Button> buttons) {
    if (botId != null && app.db.count("SELECT COUNT(*) n FROM bots WHERE uid=?", botId) != 1) {
      ui.info("Shared folders", "The selected bot no longer has a unique local identity. Choose again.");
      return;
    }
    Map<String, String> args = new LinkedHashMap<>();
    args.put("conversation", conversation.id);
    args.put("limit", "20");
    if (folder != null) args.put("folder_ref", folder);
    CommsFollowUp followUp = folder == null ? FOLDER_ROOTS : FOLDER_CHILDREN;
    commsReplyTask(pin, buttons, client -> followUp.ask(client, "communications.list_shared_files", args, botId,
        "Owner reviewing shared folder metadata"), reply -> {
      CommsCodec.SharedListing listing = CommsCodec.sharedListing(reply, conversation.id, folder);
      if (listing == null) {
        boolean waiting = reply.parsed && reply.ok && reply.transport.isEmpty() &&
            ("pending_approval".equals(reply.state) || "running".equals(reply.state));
        String detail = "not_granted".equals(reply.code)
            ? "Grant Browse shared files to VictorBots in DroidCommand, enable BROWSE on the selected conversation folder, and approve the request."
            : reply.parsed && reply.ok && "completed".equals(reply.state)
                ? "The folder result did not match this conversation or was malformed. No metadata is displayed."
                : CommsCodec.describe(reply);
        android.app.AlertDialog.Builder dialog = new android.app.AlertDialog.Builder(h.act())
            .setTitle("Shared folder request").setMessage(detail).setNegativeButton("Close", null);
        if (waiting) dialog.setPositiveButton("Check after approval", (d, w) -> requestFolderListing(conversation, folder, botId, pin, buttons));
        dialog.show();
        return;
      }
      String[] labels = new String[listing.entries.size()];
      for (int i = 0; i < labels.length; i++) labels[i] = listing.entries.get(i).label();
      String title = (folder == null ? "Approved folders" : "Shared files") + " · " + conversation.title +
          (listing.truncated ? " (partial)" : "");
      android.app.AlertDialog.Builder browser = new android.app.AlertDialog.Builder(h.act())
          .setTitle(title).setNegativeButton("Close", null);
      if (listing.entries.isEmpty()) {
        browser.setMessage("No visible entries." + (listing.truncated ? "\nThe result is partial." : ""));
      } else {
        browser.setItems(labels, (d, i) -> {
          CommsCodec.SharedEntry entry = listing.entries.get(i);
          if (entry.directory) {
            requestFolderListing(conversation, entry.ref, botId, pin, buttons);
          } else {
            android.app.AlertDialog.Builder detail = new android.app.AlertDialog.Builder(h.act())
                .setTitle(entry.name)
                .setMessage(entry.label() + "\nActor: " + (botId == null ? "Owner" : botId) +
                    "\nMetadata only. No file was opened or sent.")
                .setPositiveButton("Back to folder", (dialog, which) -> requestFolderListing(conversation, folder, botId, pin, buttons))
                .setNegativeButton("Close", null);
            if (CommsCodec.canReviewMedia(entry) && ("sms".equalsIgnoreCase(conversation.provider) || "mms".equalsIgnoreCase(conversation.provider))) {
              detail.setNeutralButton("Prepare MMS draft", (dialog, which) -> confirmMediaReview(conversation, entry, botId, pin, buttons));
            }
            detail.show();
          }
        });
      }
      if (folder != null) {
        browser.setNeutralButton("Parent", (d, w) -> requestFolderListing(conversation, CommsCodec.parentFolder(folder), botId, pin, buttons));
      }
      browser.show();
    });
  }

  private void confirmMediaReview(CommsCodec.ConversationChoice conversation, CommsCodec.SharedEntry entry, String botId, String pin, List<Button> buttons) {
    LinearLayout panel = new LinearLayout(h.act());
    panel.setOrientation(LinearLayout.VERTICAL);
    panel.addView(ui.text("Conversation: " + conversation.title + "\nArchive ID: " + conversation.id +
        "\nActor: " + (botId == null ? "Owner" : botId) + "\nAttachment: " + entry.label() +
        "\nDroidCommand must approve the exact file and recipient. VictorSMS will require separate review and SIM confirmation. This does not send a message.", 13, Ui.FG));
    EditText caption = ui.field(panel, "Optional MMS caption", "", false);
    caption.setFilters(new android.text.InputFilter[] {new android.text.InputFilter.LengthFilter(1600)});
    android.app.AlertDialog dialog = new android.app.AlertDialog.Builder(h.act()).setTitle("Prepare reviewed MMS")
        .setView(panel).setNegativeButton("Cancel", null).setPositiveButton("Request review draft", null).create();
    dialog.show();
    dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
      try {
        MediaReviewRequest request = new MediaReviewRequest(conversation.id, entry, caption.getText().toString(), botId);
        dialog.dismiss();
        stepMediaReview(request, botId, pin, buttons);
      } catch (IllegalArgumentException ex) {
        caption.setError(ex.getMessage());
      }
    });
  }

  private void stepMediaReview(MediaReviewRequest request, String botId, String pin, List<Button> buttons) {
    if (botId != null && app.db.count("SELECT COUNT(*) n FROM bots WHERE uid=?", botId) != 1) {
      ui.info("MMS review", "The selected bot no longer has a unique local identity. Check VictorSMS before making another request.");
      return;
    }
    commsReplyTask(pin, buttons, request::step, reply -> {
      String draftId = CommsCodec.mediaReviewDraftId(reply);
      if (draftId != null) {
        ui.info("Ready for owner review", "VictorSMS received a review draft. Open VictorSMS to preview the exact attachment, verify recipient and SIM, and decide whether to submit.\nDraft: " + draftId + "\nDelivery is not confirmed.");
        return;
      }
      String detail = CommsCodec.describe(reply);
      if (reply.parsed && reply.ok && "completed".equals(reply.state)) {
        detail = "The broker returned a completed handoff without a new awaiting-owner receipt. Check VictorSMS for the actual draft state. Do not repeat the request.";
      }
      if (request.receiptOnly()) detail += "\nOnly the receipt may be checked; the media request will not be repeated.";
      if (request.requestId() != null) detail += "\nRequest: " + request.requestId();
      android.app.AlertDialog.Builder result = new android.app.AlertDialog.Builder(h.act())
          .setTitle("MMS review request").setMessage(detail).setNegativeButton("Close", null);
      if (request.canCheck()) result.setPositiveButton(request.receiptOnly() ? "Check receipt only" : "Continue after approval",
          (dialog, which) -> stepMediaReview(request, botId, pin, buttons));
      result.show();
    });
  }

  private void chooseConversation(CommsCodec.Reply reply, String pin, List<Button> buttons) {
    List<CommsCodec.ConversationChoice> choices = CommsCodec.conversationChoices(reply);
    if (choices == null || choices.isEmpty()) {
      ui.info("Shared conversations", choices == null ? CommsCodec.describe(reply) : "No shared conversations. Enable assistant access for a saved conversation in VictorSMS.");
      return;
    }
    String[] labels = new String[choices.size()];
    for (int i = 0; i < labels.length; i++) labels[i] = choices.get(i).label();
    new android.app.AlertDialog.Builder(h.act())
        .setTitle("Choose conversation (" + choices.size() + " shown)")
        .setItems(labels, (dialog, index) -> {
          CommsCodec.ConversationChoice selected = choices.get(index);
          android.app.AlertDialog.Builder options = new android.app.AlertDialog.Builder(h.act())
              .setTitle("Draft for " + selected.title)
              .setMessage("Provider: " + selected.provider + "\nConversation: " + selected.id +
                  "\nGenerate draft uses DroidCommand’s configured AI and authorized conversation history. The configured AI may receive conversation context. Nothing is sent.")
              .setNegativeButton("Cancel", null)
              .setPositiveButton("Generate draft", (confirm, which) ->
                  commsReplyTask(pin, buttons, client -> {
                    Map<String, String> args = new LinkedHashMap<>();
                    args.put("conversation", selected.id);
                    args.put("max_messages", "1");
                    return DRAFT_FOLLOW_UP.ask(client, "communications.generate_reply", args, "Owner requested a review-only draft");
                  }, result -> showReviewDraft(selected, result, pin, buttons)));
          if (TextReviewRequest.supportsProvider(selected.provider)) {
            options.setNeutralButton("Write without AI", (confirm, which) ->
                showDraftEditor(selected, "", true, pin, buttons));
          }
          options.show();
        })
        .setNegativeButton("Cancel", null)
        .show();
  }

  private void showReviewDraft(CommsCodec.ConversationChoice selected, CommsCodec.Reply reply, String pin, List<Button> buttons) {
    String text = CommsCodec.reviewDraftText(reply);
    if (text == null) {
      ui.info("No copyable draft", CommsCodec.describe(reply) + "\nNo complete review-only message is available. Check DroidCommand for any approval or missing information, then select the same conversation again.");
      return;
    }
    showDraftEditor(selected, text, false, pin, buttons);
  }

  private void showDraftEditor(CommsCodec.ConversationChoice selected, String text, boolean ownerAuthored,
      String pin, List<Button> buttons) {
    EditText edit = new EditText(h.act());
    edit.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
    edit.setText(text);
    edit.setMinLines(3);
    LinearLayout panel = new LinearLayout(h.act());
    panel.setOrientation(LinearLayout.VERTICAL);
    panel.addView(ui.text(ownerAuthored
        ? "Write a message for this conversation. No AI is called. VictorSMS must verify the recipient and show the draft for your review. Nothing is sent here."
        : "Review the recipient and edit the draft. Copying does not send, update the archive, or confirm delivery. Open the correct account and conversation yourself.", 13, Ui.FG));
    panel.addView(edit);
    boolean textNow = "textnow".equalsIgnoreCase(selected.provider);
    boolean victorSms = TextReviewRequest.supportsProvider(selected.provider);
    android.app.AlertDialog.Builder builder = new android.app.AlertDialog.Builder(h.act())
        .setTitle(selected.title + " · " + selected.provider)
        .setView(panel)
        .setNegativeButton("Close", null)
        .setPositiveButton(ownerAuthored ? "Review in VictorSMS" : "Copy draft", null);
    if (!ownerAuthored && textNow) builder.setNeutralButton("Copy & open TextNow", null);
    if (!ownerAuthored && victorSms) builder.setNeutralButton("Review in VictorSMS", null);
    android.app.AlertDialog dialog = builder.create();
    dialog.show();
    if (ownerAuthored) {
      dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> handOffTextForReview(selected, edit, dialog, pin, buttons));
    } else {
      dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> copyReviewedDraft(edit, dialog, false));
      if (textNow) dialog.getButton(android.app.AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> copyReviewedDraft(edit, dialog, true));
      if (victorSms) dialog.getButton(android.app.AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> handOffTextForReview(selected, edit, dialog, pin, buttons));
    }
  }

  private void handOffTextForReview(CommsCodec.ConversationChoice selected, EditText edit,
      android.app.AlertDialog editor, String pin, List<Button> buttons) {
    final TextReviewRequest request;
    try {
      request = new TextReviewRequest(selected.id, selected.provider, edit.getText().toString());
    } catch (IllegalArgumentException ex) {
      edit.setError(ex.getMessage());
      return;
    }
    new android.app.AlertDialog.Builder(h.act()).setTitle("Prepare draft for VictorSMS")
        .setMessage("Conversation: " + selected.title + "\nArchive ID: " + selected.id +
            "\nThe exact text shown goes to the VictorSMS review queue through DroidCommand. Open VictorSMS to verify the recipient and decide whether to send. Nothing is sent here.")
        .setNegativeButton("Cancel", null)
        .setPositiveButton("Queue for review", (confirmation, which) -> {
          if (CommsClient.busy()) {
            ui.toast(CommsClient.BUSY);
            return;
          }
          editor.dismiss();
          commsReplyTask(pin, buttons, request::submit, reply -> {
            String draftId = request.confirmedDraftId(reply);
            if (draftId != null) {
              android.app.AlertDialog receipt = new android.app.AlertDialog.Builder(h.act())
                  .setTitle("Ready for owner review")
                  .setMessage("Open VictorSMS to verify the recipient and review the text. Nothing was sent.\nDraft: " + draftId)
                  .setNegativeButton("Close", null)
                  .setPositiveButton("Check review status", null)
                  .create();
              receipt.show();
              Button check = receipt.getButton(android.app.AlertDialog.BUTTON_POSITIVE);
              check.setOnClickListener(v -> {
                List<Button> locked = new java.util.ArrayList<>(buttons);
                locked.add(check);
                commsTask("VictorSMS review status", pin, locked, request::checkReviewStatus);
              });
            } else {
              String status = (!reply.parsed || reply.ok && !reply.incompatible())
                  ? "DroidCommand did not confirm a new draft awaiting review."
                  : CommsCodec.describe(reply);
              ui.info("VictorSMS draft not confirmed", status + "\nCheck VictorSMS before making another request. This app did not retry or send a message.");
            }
          });
        }).show();
  }

  /** Explicit owner action only: copy a draft and optionally open the TextNow launcher without any recipient or message extras. */
  private void copyReviewedDraft(EditText edit, android.app.AlertDialog dialog, boolean openTextNow) {
      String body = edit.getText().toString();
      if (body.trim().isEmpty() || body.length() > 1600) {
        edit.setError("Enter a draft of 1–1600 characters.");
        return;
      }
      try {
        android.content.ClipData clip = android.content.ClipData.newPlainText("VictorBots draft", body);
        if (android.os.Build.VERSION.SDK_INT >= 24) {
          android.os.PersistableBundle extras = new android.os.PersistableBundle();
          extras.putBoolean("android.content.extra.IS_SENSITIVE", true);
          clip.getDescription().setExtras(extras);
        }
        android.content.ClipboardManager clipboard = (android.content.ClipboardManager) h.act().getSystemService(android.content.Context.CLIPBOARD_SERVICE);
        if (clipboard == null) throw new IllegalStateException("Clipboard unavailable");
        clipboard.setPrimaryClip(clip);
        ui.toast("Draft copied, not sent. Verify the destination before pasting.");
        dialog.dismiss();
        if (openTextNow) {
          try {
            Intent launch = h.act().getPackageManager().getLaunchIntentForPackage("com.enflick.android.TextNow");
            if (launch == null) {
              ui.toast("TextNow is unavailable. The draft is still copied.");
            } else {
              h.act().startActivity(launch);
            }
          } catch (RuntimeException e) {
            ui.toast("Could not open TextNow. The draft is still copied.");
          }
        }
      } catch (RuntimeException e) {
        edit.setError("Could not copy the draft.");
      }
  }

  interface CommsReplyWork {
    CommsCodec.Reply run(CommsClient client);
  }

  /** Same trusted transport and single-request gate as the existing diagnostics. Only the owner starts requests. */
  private void commsReplyTask(String pin, List<Button> buttons, CommsReplyWork work, java.util.function.Consumer<CommsCodec.Reply> done) {
    if (CommsClient.busy()) {
      ui.toast(CommsClient.BUSY);
      return;
    }
    final android.app.Activity act = h.act();
    for (Button b : buttons) b.setEnabled(false);
    ui.toast("Asking DroidCommand-AI…");
    new Thread(() -> {
      CommsCodec.Reply answer;
      try {
        answer = work.run(new CommsClient(new MessengerComms(act, pin)));
      } catch (Exception e) {
        answer = CommsCodec.noReply("Request outcome unavailable; nothing will be retried automatically.");
      }
      final CommsCodec.Reply result = answer;
      act.runOnUiThread(() -> {
        for (Button b : buttons) b.setEnabled(true);
        if (act.isFinishing() || act.isDestroyed() || buttons.isEmpty() || !buttons.get(0).isAttachedToWindow()) return;
        done.accept(result);
      });
    }, "vb-comms-draft-ui").start();
  }

  /** Re-sends the same request id after an approval, or asks for a receipt while running (comms review F11). */
  private static final CommsFollowUp LIST_FOLLOW_UP = new CommsFollowUp();

  interface CommsWork {
    String run(CommsClient client);
  }

  /**
   * One messaging request off the main thread (comms review F7/F8). Refused while another is outstanding; the buttons are
   * disabled meanwhile; the answer is shown only if the screen that asked is still alive; any unexpected error is reported in
   * words instead of killing the app.
   */
  private void commsTask(String title, String trustedPin, List<Button> buttons, CommsWork work) {
    if (CommsClient.busy()) {
      ui.toast(CommsClient.BUSY);
      return;
    }
    final android.app.Activity act = h.act();
    for (Button b : buttons) b.setEnabled(false);
    ui.toast("Asking droidcommand-AI. This can take up to 40 seconds.");
    new Thread(() -> {
      String text;
      try {
        text = work.run(new CommsClient(new MessengerComms(act, trustedPin)));
      } catch (Throwable t) {
        text = "The messaging request stopped with an error (" + t.getClass().getSimpleName() + "). If it was sent it may have run; it was not repeated.";
      }
      final String shown = text;
      act.runOnUiThread(() -> {
        for (Button b : buttons) b.setEnabled(true);
        if (act.isFinishing() || act.isDestroyed()) return;
        try {
          ui.info(title, shown);
        } catch (RuntimeException ignored) {
          // the window went away between the check and the dialog
        }
      });
    }, "vb-comms-ui").start();
  }
}
