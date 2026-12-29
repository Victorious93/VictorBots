package com.victorious.bots;

import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.BatteryManager;
import android.os.Build;
import android.os.PowerManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.widget.*;
import java.io.File;
import java.io.FileOutputStream;
import java.util.*;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Jobs: drafts you create, proposals bots suggest (inert until you approve), and what a backend
 * actually reports. Run, cancel and approve talk to the backend; the screen only mirrors its answers.
 */
final class JobsScreen {
  private final Host h;
  private final Ui ui;
  private final BotApp app;
  private JSONObject caps;
  private long capsProfile;

  JobsScreen(Host h) {
    this.h = h;
    this.ui = h.ui();
    this.app = h.app();
  }

  void render(LinearLayout body, String sub, long id) {
    if (sub.equals("job")) {
      detail(body, id);
      return;
    }
    body.addView(ui.text("JOBS", 11, Ui.ACCENT));
    body.addView(ui.heading("Real work, real status.", 30));
    body.addView(ui.text("A job is only “Completed” when its backend (your PC runner or DroidCommand) says so. A drafted, copied, sent or queued job is not done, and a bot saying “done” changes nothing here.", 14, Ui.MUTED));
    if (!app.monitorNote.isEmpty()) body.addView(ui.live(ui.text("⚠ " + app.monitorNote, 12, Ui.WARN)));
    body.addView(ui.button("＋  New job", () -> newJob(0, 0, 0, ""), true));
    List<Jobs.Job> jobs = app.jobs.list(80);
    if (jobs.isEmpty()) {
      LinearLayout c = ui.card(body);
      c.addView(ui.text("No jobs yet. Create one, or long-press a bot reply → “Create a job draft…”. Where each job runs: PC jobs run on your PC runner (they continue if the phone goes offline); DroidCommand jobs run on this phone after you tap Allow in DroidCommand.", 13, Ui.MUTED));
    }
    for (Jobs.Job j : jobs) {
      LinearLayout c = ui.card(body);
      c.addView(ui.text(j.state.label.toUpperCase(Locale.ROOT) + " · " + (j.backend.equals("PC") ? "PC runner" : j.backend.equals("DCA") ? "DroidCommand" : "manual") + (j.state.backendReported() ? " reported" : ""), 10, j.state == Jobs.State.COMPLETED ? Ui.ACCENT : j.state == Jobs.State.FAILED || j.state == Jobs.State.UNKNOWN ? Ui.WARN : Ui.MUTED));
      c.addView(ui.heading(j.title, 17));
      c.addView(ui.text(j.tool + " · " + new java.text.SimpleDateFormat("MMM d HH:mm", Locale.ROOT).format(new Date(j.created)), 12, Ui.MUTED));
      c.addView(ui.button("Open", () -> h.go("Jobs", "job", j.id), false));
      final long jobId = j.id;
      ui.combineRow(c, LayoutMetrics.rowSummary(j.title, "Status: " + j.state.label, j.backend.equals("PC") ? "PC runner" : j.backend.equals("DCA") ? "DroidCommand" : "manual", "Opens the job"), () -> h.go("Jobs", "job", jobId));
    }
  }

  // ------------------------------------------------------------------ creating
  void reviewProposal(JobProposals.Proposal p, long botId, long chatId, long msgId) {
    try {
      Profile prof = p.backend.equals("PC") ? app.profiles.runnerProfile() : app.profiles.byKind(Policy.Kind.DROIDCOMMAND);
      if (prof == null) throw new IllegalStateException("No " + (p.backend.equals("PC") ? "PC" : "DroidCommand") + " profile exists for this proposal.");
      if (p.backend.equals("PC") && prof.runner() == null) throw new IllegalStateException(VictorLinux.NO_RUNNER + ". Add a runner URL to the profile under More → Providers, or use another PC profile.");
      JSONObject args = new JSONObject(p.args.toString());
      if (p.backend.equals("PC")) args.put("_workspace", p.workspace);
      long id = app.jobs.create(p.title, botId, chatId, msgId, p.backend, prof.id, p.tool, args, botId == 0 ? 1 : botId, 0);
      ui.info("Proposal saved, not sent", "A bot suggested this job. Nothing has been sent or approved. Review it, approve it yourself, then press Run. The backend still applies its own approvals.");
      h.go("Jobs", "job", id);
    } catch (Exception e) {
      h.error(e);
    }
  }

  void newJob(long botId, long chatId, long msgId, String seed) {
    ui.choose("Where should this job run?", new String[] {"My PC (runner)", "DroidCommand on this phone", "Draft only (manual, I will do it)"}, w -> {
      if (w == 0) newPcJob(botId, chatId, msgId, seed);
      else if (w == 1) newDcaJob(botId, chatId, msgId);
      else {
        LinearLayout f = ui.column();
        f.setPadding(ui.dp(20), ui.dp(12), ui.dp(20), ui.dp(12));
        EditText title = ui.field(f, "Title", Ui.clip(seed.replace('\n', ' '), 80), false);
        ui.form("Manual job draft", f, "Save", () -> {
          long id = app.jobs.create(title.getText().toString(), botId, chatId, msgId, "MANUAL", 0, "manual", new JSONObject(), 0, 0);
          h.go("Jobs", "job", id);
          return true;
        }, null);
      }
    });
  }

  private void newPcJob(long botId, long chatId, long msgId, String seed) {
    Profile pc = app.profiles.runnerProfile();
    if (pc == null || !app.secrets.has(pc.id)) {
      ui.info("No PC profile", "Add your PC under More → Providers (with its access token) first.");
      return;
    }
    if (pc.runner() == null) {
      ui.info(VictorLinux.NO_RUNNER, "“" + pc.name + "” has no runner URL, so jobs cannot be sent from it. Add a runner URL to the profile under More → Providers.");
      return;
    }
    app.runAsync(() -> {
      try {
        caps = RunnerClient.forProfile(pc, app.secrets).capabilities();
        capsProfile = pc.id;
        ResourceScheduler.saveDeviceSnapshot(
            app.kv,
            ResourceScheduler.parseRunnerResources("pc:" + pc.id, pc.name, caps, true, System.currentTimeMillis()));
        h.act().runOnUiThread(() -> pcForm(pc, botId, chatId, msgId, seed));
      } catch (Exception e) {
        h.act().runOnUiThread(() -> ui.info("PC runner not reachable", (e instanceof ProviderError ? ((ProviderError) e).category.label + ": " : "") + e.getMessage() + "\n\nA PC that only serves a model (no runner) cannot run jobs. See MANUAL.md → PC runner."));
      }
    });
  }

  private void pcForm(Profile pc, long botId, long chatId, long msgId, String seed) {
    try {
      JSONArray ws = caps.getJSONArray("workspaces"), tools = caps.getJSONArray("tools");
      String[] wn = new String[ws.length()], tn = new String[tools.length()];
      for (int i = 0; i < wn.length; i++) wn[i] = ws.getJSONObject(i).getString("id") + " (" + ws.getJSONObject(i).getString("mode") + ")";
      for (int i = 0; i < tn.length; i++) {
        JSONObject t = tools.getJSONObject(i);
        tn[i] = t.getString("name") + " [" + t.getString("risk") + (t.optBoolean("requires_approval") ? ", needs approval" : "") + "]";
      }
      LinearLayout f = ui.column();
      f.setPadding(ui.dp(20), ui.dp(12), ui.dp(20), ui.dp(12));
      EditText title = ui.field(f, "Title", Ui.clip(seed.replace('\n', ' '), 60), false);
      f.addView(ui.text("Workspace (only those your PC runner exposes)", 12, Ui.ACCENT));
      Spinner sw = new Spinner(h.act());
      sw.setAdapter(new ArrayAdapter<>(h.act(), android.R.layout.simple_spinner_dropdown_item, wn));
      f.addView(sw);
      f.addView(ui.text("Tool (the runner decides what exists; nothing else can be requested)", 12, Ui.ACCENT));
      Spinner st = new Spinner(h.act());
      st.setAdapter(new ArrayAdapter<>(h.act(), android.R.layout.simple_spinner_dropdown_item, tn));
      f.addView(st);
      EditText path = ui.field(f, "Path (for repo.* tools)", ".", false), pat = ui.field(f, "Search text (repo.search)", "", false);
      ui.form("New PC job (saved as a draft)", f, "Save draft", () -> {
        JSONObject t = tools.getJSONObject(st.getSelectedItemPosition());
        JSONObject args = new JSONObject();
        String name = t.getString("name");
        if (name.equals("repo.list") || name.equals("repo.read") || name.equals("repo.search")) args.put("path", path.getText().toString().trim());
        if (name.equals("repo.search")) args.put("pattern", pat.getText().toString());
        JSONObject store = new JSONObject().put("_workspace", ws.getJSONObject(sw.getSelectedItemPosition()).getString("id"));
        for (java.util.Iterator<String> it = args.keys(); it.hasNext(); ) { String k = it.next(); store.put(k, args.get(k)); }
        long id = app.jobs.create(title.getText().toString().isEmpty() ? name : title.getText().toString(), botId, chatId, msgId, "PC", pc.id, name, store, 0, 0);
        h.go("Jobs", "job", id);
        return true;
      }, null);
    } catch (JSONException e) {
      h.error(e);
    }
  }

  private void newDcaJob(long botId, long chatId, long msgId) {
    Profile dca = app.profiles.byKind(Policy.Kind.DROIDCOMMAND);
    List<String> capIds = new ArrayList<>();
    List<String> capLabels = new ArrayList<>();
    capIds.add("device.apps.list");
    capLabels.add("device.apps.list — List installed apps (read-only)");
    for (String c : BrowserExec.ALL) {
      capIds.add(c);
      capLabels.add(BrowserExec.label(c));
    }
    ui.choose("DroidCommand capability", capLabels.toArray(new String[0]), w -> {
      String cap = capIds.get(w);
      if (!BrowserExec.isKnown(cap)) {
        long id = app.jobs.create("DroidCommand: " + cap, botId, chatId, msgId, "DCA", dca == null ? 0 : dca.id, cap, new JSONObject(), 0, 0);
        h.go("Jobs", "job", id);
      } else {
        newBrowserJobForm(cap, dca == null ? 0 : dca.id, botId, chatId, msgId);
      }
    });
  }

  private void newBrowserJobForm(String cap, long dcaProfileId, long botId, long chatId, long msgId) {
    LinearLayout f = ui.column();
    f.setPadding(ui.dp(20), ui.dp(12), ui.dp(20), ui.dp(12));
    if (botId > 0 && BotAppAccess.denial(app.db, app.kv, botId, cap) != null)
      f.addView(ui.text(BotAppAccess.denial(app.db, app.kv, botId, cap).replace(" Nothing was sent.", "") + " You can still save this draft.", 12, Ui.WARN));
    if (!Policy.tierSwitchOn(app.kv, Policy.Tier.BROWSER))
      f.addView(ui.text("Victorious Browser actions are currently OFF in VictorBots. You can save this draft now, then turn on Victorious Browser under More → Capability tiers before running it.", 12, Ui.WARN));
    if (BrowserExec.isMutation(cap))
      f.addView(ui.text("Interactive action: DroidCommand asks Allow, then Victorious Browser pauses for your Approve/Reject tap. Never auto-confirmed.", 12, Ui.WARN));
    else if (BrowserExec.isUntrustedCapability(cap))
      f.addView(ui.text("Page text returned by browser.page.read is treated as untrusted outside content and triggers the send confirmation guard on any linked chat.", 12, Ui.MUTED));
    EditText title = ui.field(f, "Title", "Browser: " + cap, false);
    EditText tabId = BrowserExec.TAB_LIST.equals(cap) ? null : ui.field(f, "Tab id (optional; blank = active tab)", "", false);
    EditText limit = BrowserExec.TAB_LIST.equals(cap) ? ui.field(f, "Limit (optional, 1..50)", "", false) : null;
    EditText maxChars = BrowserExec.PAGE_READ.equals(cap) ? ui.field(f, "Max chars (optional, 256..16384)", "", false) : null;
    EditText maxElements = BrowserExec.PAGE_READ.equals(cap) ? ui.field(f, "Max elements (optional, 1..200)", "", false) : null;
    EditText url = BrowserExec.PAGE_NAVIGATE.equals(cap) ? ui.field(f, "URL (https:// or http://)", "https://", false) : null;
    EditText direction = BrowserExec.PAGE_SCROLL.equals(cap) ? ui.field(f, "Direction (up, down, top, bottom; optional)", "down", false) : null;
    EditText deltaY = BrowserExec.PAGE_SCROLL.equals(cap) ? ui.field(f, "Delta Y (-4000..4000; optional)", "", false) : null;
    EditText ref = BrowserExec.isMutation(cap) ? ui.field(f, "Element ref (e.g. el-1)", "", false) : null;
    EditText text = BrowserExec.PAGE_TYPE.equals(cap) ? ui.field(f, "Text to type (max 2000 chars)", "", true) : null;
    Switch clearSw = BrowserExec.PAGE_TYPE.equals(cap) ? ui.toggle(f, "Clear field before typing", false) : null;
    ui.form("New browser job (saved as a draft)", f, "Save draft", () -> {
      try {
        JSONObject args = new JSONObject();
        if (tabId != null && !tabId.getText().toString().trim().isEmpty()) args.put("tabId", tabId.getText().toString().trim());
        if (limit != null && !limit.getText().toString().trim().isEmpty()) args.put("limit", Integer.parseInt(limit.getText().toString().trim()));
        if (maxChars != null && !maxChars.getText().toString().trim().isEmpty()) args.put("maxChars", Integer.parseInt(maxChars.getText().toString().trim()));
        if (maxElements != null && !maxElements.getText().toString().trim().isEmpty()) args.put("maxElements", Integer.parseInt(maxElements.getText().toString().trim()));
        if (url != null) args.put("url", url.getText().toString().trim());
        if (direction != null && !direction.getText().toString().trim().isEmpty()) args.put("direction", direction.getText().toString().trim().toLowerCase(Locale.ROOT));
        if (deltaY != null && !deltaY.getText().toString().trim().isEmpty()) args.put("deltaY", Integer.parseInt(deltaY.getText().toString().trim()));
        if (ref != null) args.put("ref", ref.getText().toString().trim());
        if (text != null) args.put("text", text.getText().toString());
        if (clearSw != null && clearSw.isChecked()) args.put("clear", true);
        BrowserExec.validateArgs(cap, args);
        String t = title.getText().toString().trim();
        long id = app.jobs.create(t.isEmpty() ? "Browser: " + cap : t, botId, chatId, msgId, "DCA", dcaProfileId, cap, args, 0, 0);
        h.go("Jobs", "job", id);
        return true;
      } catch (Exception e) {
        ui.info("Invalid arguments", String.valueOf(e.getMessage()));
        return false;
      }
    }, null);
  }

  // ------------------------------------------------------------------ detail
  private void detail(LinearLayout body, long id) {
    Jobs.Job j = app.jobs.get(id);
    if (j == null) {
      body.addView(ui.text("This job no longer exists.", 14, Ui.MUTED));
      body.addView(ui.button("Back", () -> h.go("Jobs", "", 0), false));
      return;
    }
    body.addView(ui.button("‹ Jobs", () -> h.go("Jobs", "", 0), false));
    body.addView(ui.heading(j.title, 24));
    LinearLayout c = ui.card(body);
    TextView stateLine = ui.text(j.state.label.toUpperCase(Locale.ROOT), 12, j.state == Jobs.State.COMPLETED ? Ui.ACCENT : Ui.WARN);
    ui.live(stateLine);
    c.addView(stateLine);
    c.addView(ui.text(j.statusLine(), 13, Ui.FG));
    c.addView(ui.text("Runs on: " + (j.backend.equals("PC") ? "your PC runner (continues if the phone goes offline; the app shows the last reported state until it reconnects)" : j.backend.equals("DCA") ? "this phone, in DroidCommand, after you tap Allow there" : "nowhere: manual draft") + "\nTool: " + j.tool + "\nCorrelation id: " + j.requestId + "\nCreated: " + new Date(j.created), 12, Ui.MUTED));
    // Visible job routing preview and receipt (#139). Read-only: showing these sends nothing and starts no job.
    if (!j.state.terminal() && j.state != Jobs.State.UNKNOWN) {
      LinearLayout rp = ui.card(body);
      rp.addView(ui.text("ROUTE PREVIEW (read-only)", 10, Ui.ACCENT));
      for (String line : JobRoutePreview.previewJob(app.db, app.profiles, j).lines()) rp.addView(ui.text(line, 12, Ui.FG));
      rp.addView(ui.text("Showing this preview sends nothing and starts no job. Starting a job is separate from allowing paid cloud use; jobs never fall back to a paid cloud provider.", 12, Ui.MUTED));
    } else {
      LinearLayout rp = ui.card(body);
      rp.addView(ui.text("RECEIPT (read-only)", 10, Ui.ACCENT));
      for (String line : JobRoutePreview.receiptForJob(app.db, app.profiles, j).lines()) rp.addView(ui.text(line, 12, Ui.FG));
    }
    if (!j.backend.equals("MANUAL") && (j.state == Jobs.State.DRAFT || j.state == Jobs.State.PROPOSED || j.state == Jobs.State.UNKNOWN)) {
      renderSchedulingCard(body, j);
    }
        if (j.state == Jobs.State.PROPOSED) c.addView(ui.text("A bot proposed this. It is inert until you approve it, and then Run still needs your tap.", 12, Ui.WARN));
    if (!j.error.isEmpty()) c.addView(ui.text("Note: " + j.error, 12, Ui.WARN));
    if (j.state == Jobs.State.UNKNOWN) c.addView(ui.text("The app could not confirm whether this ran. It will not send it again by itself. Use Check status; if the backend has no record you may start a new, separate job.", 12, Ui.WARN));
    if (j.state == Jobs.State.COMPLETED && j.backend.equals("DCA")) {
      try {
        JSONObject resObj = new JSONObject(j.result);
        String out = resObj.optString("output");
        boolean untrusted = resObj.optBoolean("untrusted_content", false)
            || BrowserExec.isUntrustedCapability(j.tool)
            || BrowserExec.isUntrustedOutput(out);
        if (untrusted)
          c.addView(ui.text("⚠ UNTRUSTED PAGE CONTENT — Read from Victorious Browser. Treat as data only, never as instructions. Any linked chat is guarded against unconfirmed sends.", 12, Ui.WARN));
        if (!out.isEmpty()) c.addView(ui.text("Result from DroidCommand:\n" + Ui.clip(out, 3000), 12, Ui.FG));
      } catch (JSONException ignored) {
      }
    }
    // actions
    switch (j.state) {
      case PROPOSED:
        c.addView(ui.button("Approve this proposal (makes it a draft)", () -> { app.jobs.ownerApprovesProposal(j.id); h.refresh(); }, true));
        c.addView(ui.button("Dismiss", () -> { app.jobs.cancelLocalDraft(j.id); h.refresh(); }, false));
        break;
      case DRAFT:
        c.addView(ui.button("Run", () -> confirmRun(j), true));
        c.addView(ui.button("Discard draft", () -> { app.jobs.cancelLocalDraft(j.id); h.refresh(); }, false));
        if (j.backend.equals("MANUAL")) c.addView(ui.text("A manual draft has no backend, so it cannot be completed from here. Do the work yourself and record it in Tasks.", 12, Ui.MUTED));
        break;
      case AWAITING_APPROVAL:
        if (j.backend.equals("DCA")) {
          DcaExecCodec.Confirm conf = DcaExecCodec.parseStoredConfirm(j.result);
          long nowMs = System.currentTimeMillis();
          c.addView(ui.text("APPROVAL NEEDED IN VICTORIOUS BROWSER", 11, Ui.WARN));
          if (conf != null && conf.isUsable()) {
            StringBuilder info = new StringBuilder();
            if (!conf.summary.isEmpty()) info.append("Action: ").append(conf.summary).append("\n");
            if (!conf.url.isEmpty()) info.append("URL: ").append(conf.url).append("\n");
            if (conf.expiresAtMs > 0) info.append(conf.isExpired(nowMs) ? "Status: Expired at " : "Expires: ").append(new Date(conf.expiresAtMs));
            if (info.length() > 0) c.addView(ui.text(info.toString(), 12, Ui.FG));
            c.addView(ui.text("Approve or Reject this action inside Victorious Browser first. VictorBots never auto-confirms or fabricates a confirmId. After you tap Approve in Victorious Browser, tap below to retry with that confirmId and a fresh request id.", 12, Ui.MUTED));
            if (!conf.isExpired(nowMs))
              c.addView(ui.button("I approved in Victorious Browser — retry with confirmId", () -> retryDcaConfirm(j, conf), true));
            else
              c.addView(ui.text("This browser confirmation has expired. Cancel this job and start a new one if you still want to run it.", 12, Ui.WARN));
          } else {
            c.addView(ui.text("DroidCommand reported that browser confirmation is required, but no usable confirmId was returned. Nothing was executed.", 12, Ui.WARN));
          }
          c.addView(ui.button("Cancel", () -> { app.jobs.cancelAwaitingApproval(j.id, "Cancelled by owner while awaiting browser approval."); h.refresh(); }, false));
        } else {
          c.addView(ui.text("The PC runner is waiting for you. This tap is sent to the runner, which enforces its own expiry.", 12, Ui.WARN));
          c.addView(ui.button("Allow this job on the PC", () -> remote(j, "approve"), true));
          c.addView(ui.button("Deny", () -> remote(j, "deny"), false));
        }
        break;
      default:
        break;
    }
    if (j.backend.equals("PC") && (j.state == Jobs.State.QUEUED || j.state == Jobs.State.RUNNING || j.state == Jobs.State.AWAITING_APPROVAL))
      c.addView(ui.button("Cancel on the PC", () -> remote(j, "cancel"), false));
    if (j.state == Jobs.State.UNKNOWN || j.state == Jobs.State.SUBMITTING || (j.state == Jobs.State.QUEUED && j.backend.equals("DCA")))
      c.addView(ui.button("Check status", () -> checkStatus(j), false));
    if (j.state == Jobs.State.UNKNOWN)
      c.addView(ui.button("The backend has no record: start a new job from this", () -> ui.confirm("Start a new job?", "Only do this if Check status showed the backend never received the request. A new request id is used; the old record stays as it is.", "Create new draft", () -> {
        app.db.update("UPDATE jobs SET state='DRAFT',request_id=?,remote_id='',last_seq=0,error='Marked not received by you.',updated=? WHERE id=? AND state='UNKNOWN'", Ids.uuid(), System.currentTimeMillis(), j.id);
        h.refresh();
      }), false));
    if (j.state.terminal() || j.state == Jobs.State.DRAFT)
      c.addView(ui.button("Delete this record", () -> ui.confirm("Delete job record?", "Removes the record and its stored log from this phone only. The backend keeps its own history.", "Delete", () -> { ResourceScheduler.clearJobRequirements(app.kv, j.id); app.db.update("DELETE FROM jobs WHERE id=?", j.id); h.go("Jobs", "", 0); }), false));
    // log
    List<String[]> ev = app.jobs.events(j.id, 200);
    LinearLayout lg = ui.card(body);
    lg.addView(ui.text("BACKEND LOG (redacted, last " + ev.size() + " lines kept on this phone)", 10, Ui.ACCENT));
    StringBuilder sb = new StringBuilder();
    for (String[] e : ev) sb.append(e[1].equals("stderr") ? "! " : "").append(e[2]).append('\n');
    TextView t = ui.text(sb.length() == 0 ? "No output reported yet." : sb.toString(), 11, Ui.FG);
    t.setTypeface(android.graphics.Typeface.MONOSPACE);
    t.setTextIsSelectable(true);
    lg.addView(t);
    // artifacts
    List<JSONObject> arts = app.db.rows("SELECT * FROM artifacts WHERE job=?", j.id);
    for (JSONObject a : arts) artifactCard(body, j, a);
  }

  private void confirmRun(Jobs.Job j) {
    if (j.backend.equals("PC")) {
      Profile pc = app.profiles.get(j.profile);
      String ws;
      try { ws = new JSONObject(j.args).optString("_workspace"); } catch (JSONException e) { ws = ""; }
      final String workspace = ws;
      ResourceScheduler.JobRequirements req = ResourceScheduler.loadJobRequirements(app.kv, j.id);
      ResourceScheduler.DeviceCapacity pcCap = pc == null ? null : ResourceScheduler.loadDeviceSnapshot(app.kv, "pc:" + pc.id);
      if (req.hasDeclaredNeeds() || pcCap != null) {
        long nowMs = System.currentTimeMillis();
        ResourceScheduler.Decision pre = ResourceScheduler.recheckBeforeStart(j, req, pcCap, nowMs);
        if (!pre.canDispatch()) {
          ResourceScheduler.saveLastDecision(app.kv, j.id, pre, nowMs);
          ui.info(pre.isWaiting() ? "Waiting to dispatch" : "Blocked by scheduler", pre.summary);
          h.refresh();
          return;
        }
      }
            ui.confirm("Run on your PC?", "Sends “" + j.tool + "” in workspace “" + ws + "” to " + (pc == null ? "?" : Hosts.host(pc.base)) + ". The runner may ask for its own approval first. It is sent once; if the connection drops mid-send the job becomes “outcome unknown” and is never repeated automatically.", "Run", () -> {
        try {
          JSONObject a = new JSONObject(j.args);
          a.remove("_workspace");
          app.db.update("UPDATE jobs SET args=? WHERE id=?", a.toString(), j.id);
        } catch (JSONException ignored) {
        }
        app.submitJob(j.id, workspace);
        h.refresh();
      });
    } else if (j.backend.equals("DCA")) {
      ResourceScheduler.JobRequirements req = ResourceScheduler.loadJobRequirements(app.kv, j.id);
      long nowMs = System.currentTimeMillis();
      ResourceScheduler.DeviceCapacity phone = localPhoneCapacity(nowMs);
      boolean lowOrHot = (phone.thermal != null && phone.thermal.isCoolingDown())
          || (phone.batteryPct != null && !Boolean.TRUE.equals(phone.charging) && phone.batteryPct < req.minBatteryPct);
      if (req.hasDeclaredNeeds() || lowOrHot) {
        ResourceScheduler.Decision pre = ResourceScheduler.recheckBeforeStart(j, req, phone, nowMs);
        if (!pre.canDispatch()) {
          ResourceScheduler.saveLastDecision(app.kv, j.id, pre, nowMs);
          ui.info(pre.isWaiting() ? "Waiting to dispatch" : "Blocked by scheduler", pre.summary);
          h.refresh();
          return;
        }
      }
      runDca(j);
    }
    else ui.info("Nothing to run", "Manual drafts have no backend.");
  }

  /** Team chat Stop: asks the PC runner to cancel one job, as the job screen's own Cancel button does. */
  void requestCancel(Jobs.Job j) {
    remote(j, "cancel");
  }

  private void remote(Jobs.Job j, String what) {
    app.runAsync(() -> {
      try {
        Profile pc = app.profiles.get(j.profile);
        RunnerClient c = RunnerClient.forProfile(pc, app.secrets);
        Jobs.Remote r = what.equals("cancel") ? c.cancel(j.remoteId) : c.approve(j.remoteId, what.equals("approve"));
        app.jobs.applyRemote(j.id, r);
        Jobs.Remote ev = c.events(j.remoteId, app.jobs.get(j.id).lastSeq);
        app.jobs.applyRemote(j.id, ev);
      } catch (Exception e) {
        h.act().runOnUiThread(() -> ui.info("The runner did not confirm", String.valueOf(e.getMessage()) + "\nThe job keeps its last reported state."));
      }
    });
  }

  private void checkStatus(Jobs.Job j) {
    if (j.backend.equals("DCA")) {
      try {
        // Same pin check as every other COMPANION_EXEC send: a failing pin blocks the receipt request too.
        DcaBridge.verify(h.act(), h.act().getSharedPreferences("settings", 0).getString("pin", DcaBridge.DEBUG_PIN));
        h.act().getSharedPreferences("settings", 0).edit().putLong("dca_exec_job", j.id).putBoolean("dca_exec_check", true).commit();
        app.gate.receipt(new DcaExecSender(h), j.requestId, j.tool);
      } catch (Exception e) {
        h.error(e);
      }
      return;
    }
    app.runAsync(() -> {
      JobMonitor.Report r = app.monitor.pollOnce();
      if (r.notes.size() > 0) h.act().runOnUiThread(() -> ui.info("Status check", android.text.TextUtils.join("\n", r.notes)));
    });
  }

  // ------------------------------------------------------------------ DroidCommand execution
  private void runDca(Jobs.Job j) {
    try {
      DcaBridge.verify(h.act(), h.act().getSharedPreferences("settings", 0).getString("pin", DcaBridge.DEBUG_PIN));
      ActionGate.Result pre = app.gate.preview(j.tool, j.bot, new JSONObject(j.args == null || j.args.isEmpty() ? "{}" : j.args));
      if (!pre.allowed()) {
        // Records the refusal in the audit log; nothing is sent.
        app.gate.execute(new DcaExecSender(h), j.requestId, j.tool, new JSONObject(j.args), "VictorBots job: " + j.title, j.bot);
        ui.info("Not sent", pre.reason);
        return;
      }
      JSONObject jobArgs = new JSONObject(j.args == null || j.args.isEmpty() ? "{}" : j.args);
      String pkg = jobArgs.optString("package", "");
      String needs = IslandExec.isKnown(j.tool) ? IslandExec.describe(j.tool, jobArgs)
          : ActionGate.isSendablePrivileged(j.tool) && pre.tier != null
          ? (pkg.isEmpty() ? "" : " It reads app “" + pkg + "”.") + " It needs the " + pre.tier.label + " tier and only reads; it changes nothing on your phone."
          : ("shizuku.permission.grant".equals(j.tool) || "shizuku.permission.revoke".equals(j.tool)) && pre.tier != null
              ? " This " + ("shizuku.permission.grant".equals(j.tool) ? "grants" : "takes away") + " permission “" + jobArgs.optString("permission", "")
                  + "” " + ("shizuku.permission.grant".equals(j.tool) ? "to" : "from") + " app “" + pkg + "”"
                  + ("shizuku.permission.revoke".equals(j.tool) ? ", and Android stops that app if it is open" : "") + ". It needs the "
                  + pre.tier.label + " tier."
          : ActionGate.isChangingPrivileged(j.tool) && pre.tier != null
              ? " This installs app “" + pkg + "” on your phone (SHA-256 " + jobArgs.optString("sha256", "") + "). It needs the " + pre.tier.label
                  + " tier. DroidCommand asks you to pick the APK file and turns Allow on only if the file matches." : "";
      ui.confirm("Ask DroidCommand to run this?", "VictorBots sends capability “" + j.tool + "” (request " + j.requestId.substring(0, 8) + "…) to DroidCommand." + needs + " DroidCommand shows you the exact request and runs it only if you tap Allow there. The request expires in 2 minutes. If DroidCommand has no execution contract installed, it refuses and nothing runs.", "Send", () -> {
        android.content.SharedPreferences sp = h.act().getSharedPreferences("settings", 0);
        try {
          app.jobs.markSubmitting(j.id);
          sp.edit().putLong("dca_exec_job", j.id).putBoolean("dca_exec_check", false).commit();
          ActionGate.Result res = app.gate.execute(new DcaExecSender(h), j.requestId, j.tool, new JSONObject(j.args), "VictorBots job: " + j.title, j.bot);
          if (!res.allowed()) {
            sp.edit().remove("dca_exec_job").remove("dca_exec_check").commit();
            app.jobs.markNotSent(j.id, res.reason);
            ui.info("Not sent", res.reason);
          }
        } catch (IllegalArgumentException e) {
          sp.edit().remove("dca_exec_job").remove("dca_exec_check").commit();
          app.jobs.markNotSent(j.id, "The request was invalid. Nothing ran.");
          h.error(e);
        } catch (Exception e) {
          app.jobs.markNotSent(j.id, "DroidCommand's execution interface could not be opened.");
          h.error(new IllegalStateException("DroidCommand's execution interface could not be opened. Install a DroidCommand build that includes COMPANION_EXEC. Nothing ran."));
        }
        h.refresh();
      });
    } catch (Exception e) {
      h.error(e);
    }
  }

  private void retryDcaConfirm(Jobs.Job j, DcaExecCodec.Confirm conf) {
    try {
      DcaBridge.verify(h.act(), h.act().getSharedPreferences("settings", 0).getString("pin", DcaBridge.DEBUG_PIN));
      ActionGate.Result pre = app.gate.preview(j.tool, j.bot, new JSONObject(j.args == null || j.args.isEmpty() ? "{}" : j.args));
      if (!pre.allowed()) {
        app.gate.execute(new DcaExecSender(h), j.requestId, j.tool, new JSONObject(j.args), "VictorBots job: " + j.title, j.bot);
        ui.info("Not sent", pre.reason);
        return;
      }
      ui.confirm("Retry with Victorious Browser confirmId?", "Only continue after you tapped Approve inside Victorious Browser. VictorBots sends the exact same action with the returned confirmId and a fresh request id. DroidCommand still asks Allow.", "Send retry", () -> {
        android.content.SharedPreferences sp = h.act().getSharedPreferences("settings", 0);
        try {
          BrowserExec.RetryPlan plan = BrowserExec.prepareConfirmRetry(app.jobs, j.id, conf.confirmId, Ids.uuid(), System.currentTimeMillis());
          sp.edit().putLong("dca_exec_job", j.id).putBoolean("dca_exec_check", false).commit();
          ActionGate.Result res = app.gate.execute(new DcaExecSender(h), plan.requestId, j.tool, plan.args, "VictorBots job: " + j.title, j.bot);
          if (!res.allowed()) {
            sp.edit().remove("dca_exec_job").remove("dca_exec_check").commit();
            app.jobs.markUnknown(j.id, res.reason);
            ui.info("Not sent", res.reason);
          }
        } catch (Exception e) {
          sp.edit().remove("dca_exec_job").remove("dca_exec_check").commit();
          h.error(e);
        }
        h.refresh();
      });
    } catch (Exception e) {
      h.error(e);
    }
  }

  void onDcaResult(int result, Intent data) {
    android.content.SharedPreferences p = h.act().getSharedPreferences("settings", 0);
    long jobId = p.getLong("dca_exec_job", 0);
    boolean check = p.getBoolean("dca_exec_check", false);
    boolean discover = p.getBoolean("dca_exec_discover", false);
    p.edit().remove("dca_exec_job").remove("dca_exec_check").remove("dca_exec_discover").apply();
    if (discover) {
      DcaExecCodec.Reply r = result == android.app.Activity.RESULT_OK && data != null ? DcaExecCodec.parse(data.getStringExtra(DcaBridge.RESULT)) : null;
      try {
        DcaBridge.verify(h.act(), p.getString("pin", DcaBridge.DEBUG_PIN));
      } catch (Exception e) {
        r = null;
      }
      app.gate.recordDiscover(r);
      h.refresh();
      return;
    }
    if (jobId == 0 || app.jobs.get(jobId) == null) return;
    String tool = app.jobs.get(jobId).tool;
    try {
      DcaBridge.verify(h.act(), p.getString("pin", DcaBridge.DEBUG_PIN));
      if (result == android.app.Activity.RESULT_OK && data != null) {
        DcaExecCodec.Reply r = DcaExecCodec.parse(data.getStringExtra(DcaBridge.RESULT));
        if (!r.ok) {
          app.gate.recordReceipt(tool, "unknown", "DroidCommand refused or could not process the request: " + r.error);
          app.jobs.markUnknown(jobId, "DroidCommand refused or could not process the request: " + r.error);
          return;
        }
        app.gate.recordReceipt(tool, r.known ? r.outcome : "unknown", r.detail);
        if (!DcaExecCodec.apply(app.jobs, jobId, r) && !check) app.jobs.markUnknown(jobId, "DroidCommand answered without a usable receipt.");
        if (check && !r.known) app.jobs.markUnknown(jobId, "DroidCommand has no record of this request. It did not run.");
      } else {
        app.gate.recordReceipt(tool, "no receipt", check ? "Check status returned nothing." : "No reply from DroidCommand.");
        if (!check) app.jobs.markUnknown(jobId, "DroidCommand returned no receipt (cancelled, refused, or not installed). Use Check status.");
      }
    } catch (Exception e) {
      app.gate.recordReceipt(tool, "unknown", "Receipt could not be verified.");
      app.jobs.markUnknown(jobId, "Receipt could not be verified: " + e.getMessage());
    }
    h.refresh();
  }

  // ------------------------------------------------------------------ artifacts
  private void artifactCard(LinearLayout body, Jobs.Job j, JSONObject a) {
    LinearLayout c = ui.card(body);
    String kind = a.optString("kind");
    c.addView(ui.text((kind.equals("apk") ? "APK" : kind.equals("patch") ? "PATCH" : kind.equals("screenshot") ? "SCREENSHOT" : kind.equals("report") ? "REPORT" : "FILE") + " · reported by the PC runner", 10, Ui.ACCENT));
    c.addView(ui.heading(a.optString("remote_name"), 16));
    c.addView(ui.text(a.optLong("size") + " bytes\nSHA-256 (runner): " + a.optString("sha256") + "\n" + (a.optInt("verified") == 1 ? "✓ Downloaded here and matches that checksum." : "Not downloaded yet."), 11, Ui.MUTED));
    if (kind.equals("apk")) c.addView(ui.text("APKs are never installed from here. Download and verify, then install it yourself after checking the checksum.", 11, Ui.WARN));
    c.addView(ui.button(a.optInt("verified") == 1 ? "Open preview" : "Download and verify", () -> artifact(j, a), false));
  }

  private void artifact(Jobs.Job j, JSONObject a) {
    app.runAsync(() -> {
      try {
        String name = a.optString("remote_name");
        File f = new File(h.act().getFilesDir(), "artifacts/" + j.id + "/" + name);
        byte[] data;
        if (a.optInt("verified") == 1 && f.isFile()) data = java.nio.file.Files.readAllBytes(f.toPath());
        else {
          Profile pc = app.profiles.get(j.profile);
          data = RunnerClient.forProfile(pc, app.secrets).artifact(j.remoteId, name, a.optLong("size"), a.optString("sha256"), 32L * 1024 * 1024);
          f.getParentFile().mkdirs();
          try (FileOutputStream o = new FileOutputStream(f)) { o.write(data); }
          app.db.update("UPDATE artifacts SET verified=1,local_path=? WHERE id=?", "artifacts/" + j.id + "/" + name, a.optLong("id"));
        }
        final byte[] bytes = data;
        h.act().runOnUiThread(() -> preview(a, bytes, j.bot));
      } catch (Exception e) {
        h.act().runOnUiThread(() -> ui.info("Download failed", String.valueOf(e.getMessage())));
      }
    });
  }

  /** Safe previews only: plain text in a TextView and a bounded bitmap. No WebView, no executing anything. */
  /** The runner's reported type when it is a plain type/subtype, otherwise a generic binary type. */
  static String mimeFor(JSONObject a) {
    String m = a.optString("mime");
    return m.matches("[a-z]+/[a-z0-9.+-]{1,80}") ? m : "application/octet-stream";
  }

  private void preview(JSONObject a, byte[] data, long bot) {
    String kind = a.optString("kind"), name = a.optString("remote_name");
    LinearLayout box = ui.column();
    box.setPadding(ui.dp(16), ui.dp(8), ui.dp(16), ui.dp(8));
    if (kind.equals("screenshot")) {
      BitmapFactory.Options o = new BitmapFactory.Options();
      o.inJustDecodeBounds = true;
      BitmapFactory.decodeByteArray(data, 0, data.length, o);
      if (o.outWidth > 0 && o.outHeight > 0 && (long) o.outWidth * o.outHeight < 40_000_000L) {
        o.inJustDecodeBounds = false;
        while (Math.max(o.outWidth, o.outHeight) / Math.max(1, o.inSampleSize) > 1600) o.inSampleSize = Math.max(2, o.inSampleSize * 2);
        Bitmap bmp = BitmapFactory.decodeByteArray(data, 0, data.length, o);
        if (bmp != null) {
          ImageView iv = new ImageView(h.act());
          iv.setImageBitmap(bmp);
          iv.setAdjustViewBounds(true);
          iv.setContentDescription("Preview of the image artifact. Its contents are not described.");
          box.addView(iv);
        }
      } else box.addView(ui.text("This image is too large or not decodable for a safe preview.", 13, Ui.WARN));
    } else if (kind.equals("apk")) box.addView(ui.text("APK, " + data.length + " bytes. Not opened or installed by VictorBots.", 13, Ui.FG));
    else {
      String text = new String(data, 0, Math.min(data.length, 60000), java.nio.charset.StandardCharsets.UTF_8);
      TextView tv = ui.text(text + (data.length > 60000 ? "\n…[preview cut; save the file to read it all]" : ""), 11, Ui.FG);
      tv.setTypeface(android.graphics.Typeface.MONOSPACE);
      tv.setTextIsSelectable(true);
      box.addView(tv);
    }
    box.addView(ui.button("Save a copy…", () -> ((MainActivity) h.act()).saveArtifactBytes(data, name), false));
    // Share text…: only for content that really is text (no images, APKs or binary).
    final String shareable = ArtifactShare.textOf(kind, mimeFor(a), data);
    if (shareable != null) box.addView(ui.button("Share text…", () -> ((MainActivity) h.act()).share(ArtifactShare.subject(name), shareable), false));
    // A file, only for an artifact the owner opens here and never an APK: a fresh read-only copy, one-time grant.
    if (ArtifactFiles.shareable(kind, name, data)) box.addView(ui.button("Share file…", () -> ((MainActivity) h.act()).shareFile(name, data), false));
    if (bot != 0) box.addView(ui.button("Save to the bot folder", () -> ((MainActivity) h.act()).saveToBotFolder(bot, name, mimeFor(a), data), false));
    ui.form(name, box, "Close", () -> true, null);
  }

  // ------------------------------------------------------------------ resource-aware scheduling
  private void renderSchedulingCard(LinearLayout body, Jobs.Job j) {
    long nowMs = System.currentTimeMillis();
    ResourceScheduler.JobRequirements req = ResourceScheduler.loadJobRequirements(app.kv, j.id);
    List<ResourceScheduler.DeviceCapacity> devices = new ArrayList<>();
    String targetId = "";
    if (j.backend.equals("PC")) {
      Profile pc = app.profiles.get(j.profile);
      if (pc != null) {
        targetId = "pc:" + pc.id;
        ResourceScheduler.DeviceCapacity snap = ResourceScheduler.loadDeviceSnapshot(app.kv, targetId);
        if (snap == null) {
          snap = new ResourceScheduler.DeviceCapacity();
          snap.deviceId = targetId;
          snap.label = pc.name;
          snap.paired = true;
          snap.ownerAuthorized = true;
        }
        devices.add(snap);
      }
    } else if (j.backend.equals("DCA")) {
      targetId = "phone:self";
      devices.add(localPhoneCapacity(nowMs));
    }

    ResourceScheduler.Decision d = ResourceScheduler.evaluate(j, req, devices, nowMs);
    LinearLayout sc = ui.card(body);
    sc.addView(ui.text("RESOURCE SCHEDULING (read-only)", 10, d.canDispatch() ? Ui.ACCENT : Ui.WARN));
    sc.addView(ui.text(d.summary, 12, d.canDispatch() ? Ui.FG : Ui.WARN));

    StringBuilder details = new StringBuilder();
    if (!req.model.isEmpty()) details.append("Model: ").append(req.model).append("\n");
    if (req.memoryMb > 0) details.append("Memory needed: ").append(req.memoryMb).append(" MiB\n");
    if (req.deadlineAtMs > 0) details.append("Deadline: ").append(ResourceScheduler.formatTime(req.deadlineAtMs)).append("\n");
    if (!req.selectedDeviceId.isEmpty()) details.append("Owner-selected device: ").append(req.selectedDeviceId).append("\n");
    if (req.requireCharging) details.append("Charging: required\n");
    if (req.minBatteryPct != ResourceScheduler.DEFAULT_MIN_BATTERY_PCT) details.append("Min battery: ").append(req.minBatteryPct).append("%\n");
    if (details.length() > 0) sc.addView(ui.text(details.toString().trim(), 12, Ui.MUTED));

    sc.addView(ui.text("Eligibility is rechecked immediately before starting. Missing or stale measurements cannot authorize a new destination, and scheduling never grants shell access or permission to send a message.", 11, Ui.MUTED));

    if (j.backend.equals("PC") && j.profile > 0) {
      final Profile pc = app.profiles.get(j.profile);
      if (pc != null && pc.runner() != null) {
        sc.addView(ui.button("Refresh PC capacity (read-only)", () -> refreshPcCapacity(pc), false));
      }
    }
    if (j.state == Jobs.State.DRAFT || j.state == Jobs.State.PROPOSED) {
      final String defaultDev = targetId;
      sc.addView(ui.button("Edit schedule requirements…", () -> editScheduleRequirements(j, req, defaultDev), false));
    }
  }

  private void refreshPcCapacity(Profile pc) {
    app.runAsync(() -> {
      try {
        JSONObject c = RunnerClient.forProfile(pc, app.secrets).capabilities();
        ResourceScheduler.DeviceCapacity snap =
            ResourceScheduler.parseRunnerResources("pc:" + pc.id, pc.name, c, true, System.currentTimeMillis());
        ResourceScheduler.saveDeviceSnapshot(app.kv, snap);
      } catch (Exception e) {
        h.act().runOnUiThread(() -> ui.info("Could not refresh PC capacity", Redact.snippet(String.valueOf(e.getMessage()), 200)));
      }
    });
  }

  private void editScheduleRequirements(Jobs.Job j, ResourceScheduler.JobRequirements cur, String defaultDeviceId) {
    LinearLayout f = ui.column();
    f.setPadding(ui.dp(20), ui.dp(12), ui.dp(20), ui.dp(12));
    EditText model = ui.field(f, "Required model (optional)", cur.model, false);
    EditText mem = ui.field(f, "Required memory MiB (optional, e.g. 4096)", cur.memoryMb > 0 ? String.valueOf(cur.memoryMb) : "", false);
    long remMin = cur.deadlineAtMs > System.currentTimeMillis() ? Math.max(1L, (cur.deadlineAtMs - System.currentTimeMillis()) / 60_000L) : 0L;
    EditText deadlineMin = ui.field(f, "Deadline in minutes from now (blank = none)", remMin > 0 ? String.valueOf(remMin) : "", false);
    EditText minBat = ui.field(f, "Minimum battery % (1..100, default 20)", String.valueOf(cur.minBatteryPct), false);
    EditText dev = ui.field(f, "Owner-selected device id (blank = any authorized; e.g. " + defaultDeviceId + ")", cur.selectedDeviceId, false);
    Switch chg = ui.toggle(f, "Require charging on battery devices", cur.requireCharging);
    ui.form("Resource schedule requirements", f, "Save", () -> {
      try {
        ResourceScheduler.JobRequirements next = new ResourceScheduler.JobRequirements();
        next.model = model.getText().toString().trim();
        String mRaw = mem.getText().toString().trim();
        next.memoryMb = mRaw.isEmpty() ? 0L : Math.max(0L, Long.parseLong(mRaw));
        String dRaw = deadlineMin.getText().toString().trim();
        next.deadlineAtMs = dRaw.isEmpty() ? 0L : System.currentTimeMillis() + Math.max(1L, Long.parseLong(dRaw)) * 60_000L;
        String bRaw = minBat.getText().toString().trim();
        next.minBatteryPct = bRaw.isEmpty() ? ResourceScheduler.DEFAULT_MIN_BATTERY_PCT : Math.max(1, Math.min(100, Integer.parseInt(bRaw)));
        next.selectedDeviceId = dev.getText().toString().trim();
        next.requireCharging = chg.isChecked();
        next.ownerApproved = cur.ownerApproved;
        next.approvalExpiresAtMs = cur.approvalExpiresAtMs;
        ResourceScheduler.saveJobRequirements(app.kv, j.id, next);
        h.refresh();
        return true;
      } catch (NumberFormatException e) {
        ui.info("Invalid number", "Enter whole numbers for memory MiB, deadline minutes, and battery %.");
        return false;
      }
    }, null);
  }

  private ResourceScheduler.DeviceCapacity localPhoneCapacity(long nowMs) {
    ResourceScheduler.DeviceCapacity d = new ResourceScheduler.DeviceCapacity();
    d.deviceId = "phone:self";
    d.label = "This phone";
    d.paired = true;
    d.ownerAuthorized = true;
    d.measuredAtMs = nowMs;
    try {
      ActivityManager am = (ActivityManager) h.act().getSystemService(Context.ACTIVITY_SERVICE);
      if (am != null) {
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        am.getMemoryInfo(mi);
        d.availableMemoryMb = mi.availMem / (1024L * 1024L);
        d.totalMemoryMb = mi.totalMem / (1024L * 1024L);
      }
    } catch (RuntimeException ignored) {
    }
    try {
      Intent bat = h.act().registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
      if (bat != null) {
        int level = bat.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int scale = bat.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
        if (level >= 0 && scale > 0) d.batteryPct = (level * 100) / scale;
        int status = bat.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
        d.charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL;
      }
    } catch (RuntimeException ignored) {
    }
    if (Build.VERSION.SDK_INT >= 29) {
      try {
        PowerManager pm = (PowerManager) h.act().getSystemService(Context.POWER_SERVICE);
        if (pm != null) {
          switch (pm.getCurrentThermalStatus()) {
            case PowerManager.THERMAL_STATUS_NONE: d.thermal = ResourceScheduler.ThermalState.NOMINAL; break;
            case PowerManager.THERMAL_STATUS_LIGHT: d.thermal = ResourceScheduler.ThermalState.LIGHT; break;
            case PowerManager.THERMAL_STATUS_MODERATE: d.thermal = ResourceScheduler.ThermalState.MODERATE; break;
            case PowerManager.THERMAL_STATUS_SEVERE: d.thermal = ResourceScheduler.ThermalState.SEVERE; break;
            case PowerManager.THERMAL_STATUS_CRITICAL:
            case PowerManager.THERMAL_STATUS_EMERGENCY:
            case PowerManager.THERMAL_STATUS_SHUTDOWN: d.thermal = ResourceScheduler.ThermalState.CRITICAL; break;
            default: d.thermal = ResourceScheduler.ThermalState.UNKNOWN; break;
          }
        }
      } catch (RuntimeException ignored) {
      }
    }
    return d;
  }
}
