package com.victorious.bots;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.text.Editable;
import android.view.View;
import android.text.TextWatcher;
import android.widget.*;
import java.util.*;
import org.json.JSONObject;

/**
 * Compare mode screen: send one prompt to 2–3 selected bots and inspect their replies with honest
 * per-bot receipts, daily cloud budget checks, outside-content guards, and serialized DroidCommand
 * consent. Uses only Ui palette roles (no colour literals) and text-only sharing.
 */
final class CompareScreen {
  private final Host h;
  private final Ui ui;
  private final BotApp app;
  private final MarkdownView markdown;

  private final List<Long> selected = new ArrayList<>();
  private long sourceChatId = 0;
  private String promptDraft = "";
  private boolean running = false;
  private Provider.Cancel activeCancel;
  private CompareMode.BatchPlan activeBatch;
  private CompareMode.RunResult lastRun;

  CompareScreen(Host h) {
    this.h = h;
    this.ui = h.ui();
    this.app = h.app();
    this.markdown = new MarkdownView(ui);
  }

  /** Pre-selects a bot and optional source chat (preserving outside-content taint from that chat). */
  void seed(long botId, long fromChatId) {
    if (botId > 0 && !selected.contains(botId)) {
      if (selected.size() >= CompareMode.MAX_BOTS) selected.remove(selected.size() - 1);
      selected.add(0, botId);
    }
    this.sourceChatId = fromChatId;
  }

  void render(LinearLayout body) {
    body.addView(ui.text("COMPARE", 11, Ui.ACCENT));
    body.addView(ui.heading("Compare bots side by side.", 28));
    body.addView(ui.text(
        "Send one prompt to " + CompareMode.MIN_BOTS + "–" + CompareMode.MAX_BOTS
            + " bots. Each bot uses its own instructions, approved memory and provider policy. Existing conversations stay untouched.",
        13,
        Ui.MUTED));

    List<JSONObject> bots = app.db.rows("SELECT * FROM bots ORDER BY id");
    // Drop any deleted bot ids from selection.
    Set<Long> liveIds = new HashSet<>();
    for (JSONObject b : bots) liveIds.add(b.optLong("id"));
    selected.removeIf(id -> !liveIds.contains(id));

    if (bots.size() < CompareMode.MIN_BOTS) {
      LinearLayout empty = ui.card(body);
      empty.addView(ui.heading("Need at least two bots", 17));
      empty.addView(ui.text("Create another bot on the Bots tab first, then come back to compare replies.", 13, Ui.MUTED));
      return;
    }

    // 1. Bot picker card
    LinearLayout pickCard = ui.card(body);
    pickCard.addView(ui.text("STEP 1 · PICK " + CompareMode.MIN_BOTS + "–" + CompareMode.MAX_BOTS + " BOTS (" + selected.size() + " SELECTED)", 11, Ui.ACCENT));
    for (JSONObject b : bots) {
      final long bid = b.optLong("id");
      final boolean isSel = selected.contains(bid);
      Gateway.Plan p = app.gateway.plan(bid, 0, Policy.Purpose.CHAT, false, "");
      String routeDesc = p.profile == null ? "no provider" : Diagnostics.destination(p.profile) + " · " + (p.profile.kind == Policy.Kind.DROIDCOMMAND ? (b.optString("dca_model").isEmpty() ? "DroidCommand model" : b.optString("dca_model")) : (p.model.isEmpty() ? "no model" : p.model));
      LinearLayout row = ui.row();
      String btnLabel = (isSel ? "Selected: " : "Pick: ") + b.optString("avatar", "◆") + " " + b.optString("name", "Bot");
      Button toggle = ui.button(btnLabel, () -> toggleBot(bid), isSel);
      toggle.setEnabled(!running);
      toggle.setContentDescription((isSel ? "Selected, " : "Not selected, ") + b.optString("name", "Bot") + ". " + routeDesc + ". Double tap to " + (isSel ? "remove from" : "add to") + " the comparison");
      row.addView(toggle);
      pickCard.addView(row);
      pickCard.addView(ui.text("  " + routeDesc, 11, isSel ? Ui.ACCENT2 : Ui.MUTED));
    }

    // 2. Prompt composer card
    LinearLayout promptCard = ui.card(body);
    promptCard.addView(ui.text("STEP 2 · PROMPT", 11, Ui.ACCENT));
    EditText box = ui.field(promptCard, "Same prompt sent to every selected bot", promptDraft, true);
    box.setHint("Ask one question or task to compare replies…");
    box.setEnabled(!running);
    box.addTextChangedListener(new TextWatcher() {
      @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
      @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
      @Override public void afterTextChanged(Editable s) { promptDraft = s == null ? "" : s.toString(); }
    });

    // 3. Route, budget and outside-content preview
    CompareMode.BatchPlan preview = null;
    if (selected.size() >= CompareMode.MIN_BOTS && selected.size() <= CompareMode.MAX_BOTS) {
      try {
        preview = CompareMode.planBatch(app.db, app.profiles, app.gateway, app.kv, selected, null, sourceChatId, promptDraft, false, System.currentTimeMillis());
      } catch (Exception ignored) {
      }
    }
    if (preview != null) {
      LinearLayout prevCard = ui.card(body);
      prevCard.addView(ui.text("ROUTE & SAFETY PREVIEW (NOTHING SENT YET)", 11, Ui.ACCENT));
      for (String line : preview.previewLines()) {
        int col = line.contains("[blocked:") || line.startsWith("Daily cloud budget reached") ? Ui.BAD
            : (line.contains("Outside content") || line.contains("one-time OK") ? Ui.WARN : Ui.MUTED);
        prevCard.addView(ui.text(line, 12, col));
      }
    }

    // Action row
    LinearLayout actions = ui.row();
    if (running) {
      actions.addView(ui.button("Stop comparison", this::stopRun, false));
    } else {
      Button go = ui.button("Compare replies", () -> startCompare(false), true);
      go.setEnabled(selected.size() >= CompareMode.MIN_BOTS && selected.size() <= CompareMode.MAX_BOTS);
      actions.addView(go);
      if (lastRun != null) {
        actions.addView(ui.button("Clear results", () -> { lastRun = null; h.refresh(); }, false));
      }
    }
    body.addView(actions);

    // 4. Results cards: stacked on compact phones, side by side on medium and expanded widths.
    if (lastRun != null) {
      renderResults(body, lastRun);
    }
  }

  private void toggleBot(long bid) {
    if (running) return;
    if (selected.contains(bid)) {
      selected.remove(Long.valueOf(bid));
    } else {
      if (selected.size() >= CompareMode.MAX_BOTS) {
        ui.toast("Compare up to " + CompareMode.MAX_BOTS + " bots at once.");
        return;
      }
      selected.add(bid);
    }
    h.refresh();
  }

  private void startCompare(boolean confirmedCloud) {
    try {
      CompareMode.validateSelection(app.db, selected);
      String prompt = CompareMode.validatePrompt(promptDraft);
      CompareMode.BatchPlan batch = CompareMode.planBatch(
          app.db,
          app.profiles,
          app.gateway,
          app.kv,
          selected,
          null,
          sourceChatId,
          prompt,
          confirmedCloud,
          System.currentTimeMillis());

      if (batch.allBlocked) {
        ui.info("Nothing can be sent", String.join("\n", batch.previewLines()));
        return;
      }
      if (batch.anyNeedsCloudConfirm && !confirmedCloud) {
        String msg = "Your policy keeps work on your PC first. One or more selected bots would send this prompt off your PC:\n\n"
            + String.join("\n", batch.previewLines())
            + "\n\nOnly this one comparison run.";
        confirmCompareSend("Send off your PC for this comparison?", msg, "Send this comparison", batch, () -> startCompare(true));
        return;
      }

      String summary = "Send this prompt to " + batch.slots.size() + " bots?\n\n"
          + String.join("\n", batch.previewLines());
      confirmCompareSend("Compare replies?", summary, "Compare", batch, () -> executeBatch(batch));
    } catch (Exception e) {
      ui.info("Cannot compare yet", String.valueOf(e.getMessage()));
    }
  }

  private void confirmCompareSend(String title, String msg, String yes, CompareMode.BatchPlan batch, Runnable onYes) {
    if (batch.taint != null && batch.taint.active()) {
      String warn = OutsideContent.warning(batch.taint, "your prompt (from a chat or bot with outside content)", "the selected bot providers");
      ui.confirmEscalated(title, msg + "\n\n" + warn, yes, onYes);
    } else {
      ui.confirm(title, msg, yes, onYes);
    }
  }

  private void executeBatch(CompareMode.BatchPlan batch) {
    if (running) return;
    running = true;
    activeBatch = batch;
    activeCancel = new Provider.Cancel();
    lastRun = CompareMode.startRun(batch, System.currentTimeMillis());
    h.refresh();

    final Provider.Cancel cancel = activeCancel;
    final CompareMode.RunResult run = lastRun;
    app.runAsync(() -> {
      CompareMode.runHttpsSlots(app.db, app.memory, app.gateway, batch, run, cancel, (idx, slot) ->
          h.act().runOnUiThread(h::refresh));
      h.act().runOnUiThread(() -> {
        if (cancel.isCancelled()) {
          if (run.dcaQueue != null) run.dcaQueue.cancelAll("Stopped by you.");
          finishRun();
          return;
        }
        stepDroidCommand();
      });
    });
  }

  private void stepDroidCommand() {
    if (lastRun == null || lastRun.dcaQueue == null) {
      finishRun();
      return;
    }
    if (lastRun.dcaQueue.hasActive()) return;
    if (lastRun.dcaQueue.nextPendingIndex() < 0) {
      finishRun();
      return;
    }
    CompareMode.SlotPlan next = lastRun.dcaQueue.startNext();
    if (next == null) {
      finishRun();
      return;
    }
    h.refresh();
    try {
      JSONObject bot = app.store.bot(next.botId);
      List<Rules.Turn> turns = CompareMode.buildDcaTurns(app.memory, bot, lastRun.prompt);
      ((MainActivity) h.act()).launchCompareDca(next.botId, turns, next.dcaModel);
    } catch (Exception e) {
      lastRun.dcaQueue.failActive(e.getMessage());
      h.refresh();
      stepDroidCommand();
    }
  }

  /** Called by MainActivity.onActivityResult when one queued DroidCommand compare request returns. */
  void onDcaResult(boolean ok, String text, String modelUsed, String errorMsg) {
    if (lastRun == null || lastRun.dcaQueue == null || !lastRun.dcaQueue.hasActive()) return;
    if (ok) {
      lastRun.dcaQueue.completeActive(text, modelUsed);
    } else {
      lastRun.dcaQueue.failActive(errorMsg);
    }
    h.refresh();
    if (activeCancel != null && activeCancel.isCancelled()) {
      lastRun.dcaQueue.cancelAll("Stopped by you.");
      finishRun();
      return;
    }
    stepDroidCommand();
  }

  private void stopRun() {
    if (activeCancel != null) activeCancel.cancel();
    if (lastRun != null && lastRun.dcaQueue != null) {
      lastRun.dcaQueue.cancelAll("Stopped by you.");
    }
    finishRun();
  }

  private void finishRun() {
    running = false;
    activeCancel = null;
    activeBatch = null;
    h.refresh();
  }

  private void renderResults(LinearLayout body, CompareMode.RunResult run) {
    LinearLayout hdr = ui.card(body);
    TextView progress = ui.text("RESULTS · " + run.doneCount() + "/" + run.slots.size() + " COMPLETED", 11, Ui.ACCENT);
    ui.live(progress); // TalkBack announces each completed reply without interrupting
    hdr.addView(progress);
    hdr.addView(ui.text("Prompt: " + Ui.clip(run.prompt, 180), 13, Ui.FG));
    if (run.taint != null && run.taint.active()) {
      hdr.addView(ui.text(OutsideContent.indicator(run.taint), 11, Ui.WARN));
    }
    if (!running) {
      hdr.addView(ui.button("Export Markdown (redacted)…", () -> exportMenu(run), false));
    }

    int columns = LayoutMetrics.compareColumns(ui.widthDp(), run.slots.size());
    LinearLayout rowOfCards = null;
    int inRow = 0;
    for (CompareMode.SlotResult sr : run.slots) {
      LinearLayout card;
      if (columns <= 1) {
        card = ui.card(body);
      } else {
        if (rowOfCards == null || inRow == columns) {
          rowOfCards = ui.row();
          rowOfCards.setGravity(android.view.Gravity.TOP);
          body.addView(rowOfCards, new LinearLayout.LayoutParams(-1, -2));
          inRow = 0;
        }
        card = ui.column();
        card.setPadding(ui.dp(18), ui.dp(16), ui.dp(18), ui.dp(16));
        card.setBackground(ui.bg(Ui.CARD, 22));
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, -2, 1);
        cp.setMargins(ui.dp(4), ui.dp(6), ui.dp(4), ui.dp(8));
        rowOfCards.addView(card, cp);
        inRow++;
      }
      card.addView(ui.heading(sr.botAvatar + " " + sr.botName, 17));
      int statusColor = sr.status == CompareMode.Status.DONE ? Ui.ACCENT
          : (sr.status == CompareMode.Status.PENDING || sr.status == CompareMode.Status.WAITING_DCA ? Ui.WARN : Ui.BAD);
      card.addView(ui.text(sr.receipt(), 11, statusColor));
      ui.gap(card, 6);

      if (sr.ok) {
        markdown.render(card, sr.text, new MarkdownView.Actions() {
          @Override public void copy(String text, String what) { guardedCopy(run.taint, text, what); }
          @Override public void openLink(String url, boolean mismatch) { ((MainActivity) h.act()).confirmOpenLink(url, mismatch); }
          @Override public void longPress() { guardedCopy(run.taint, sr.text, "Reply"); }
        });
        LinearLayout row = ui.row();
        row.addView(ui.chip("Continue in chat", "Continue conversation with " + sr.botName + " using this reply", () -> continueWithReply(run, sr)));
        row.addView(ui.chip("Copy reply", "Copy reply from " + sr.botName, () -> guardedCopy(run.taint, sr.text, "Reply")));
        card.addView(row);
      } else if (sr.status == CompareMode.Status.PENDING) {
        card.addView(ui.live(ui.text("Waiting for reply…", 13, Ui.MUTED)));
      } else if (sr.status == CompareMode.Status.WAITING_DCA) {
        card.addView(ui.live(ui.text("Waiting for your Allow in DroidCommand…", 13, Ui.WARN)));
      } else {
        card.addView(ui.live(ui.text(sr.error.isEmpty() ? sr.status.name() : sr.error, 13, Ui.BAD)));
      }
    }
    // Fill the last row so cards keep equal widths.
    if (columns > 1 && rowOfCards != null) {
      while (inRow < columns) {
        LinearLayout.LayoutParams fp = new LinearLayout.LayoutParams(0, 1, 1);
        fp.setMargins(ui.dp(4), 0, ui.dp(4), 0);
        rowOfCards.addView(new View(ui.c), fp);
        inRow++;
      }
    }
  }

  private void continueWithReply(CompareMode.RunResult run, CompareMode.SlotResult sr) {
    try {
      long newChatId = CompareMode.continueInChat(app.db, sr.botId, run.prompt, sr, run.taint);
      ui.toast("Opened new chat with " + sr.botName);
      ((MainActivity) h.act()).openAt(newChatId, 0);
    } catch (Exception e) {
      ui.info("Could not continue", String.valueOf(e.getMessage()));
    }
  }

  private void exportMenu(CompareMode.RunResult run) {
    String[] items = {
        "Copy Markdown (redacted — recommended)",
        "Share Markdown as text (redacted — recommended)",
        "Copy Markdown (unredacted — may include secrets)",
        "Share Markdown as text (unredacted — may include secrets)"
    };
    ui.choose("Export comparison", items, which -> {
      boolean redact = which == 0 || which == 1;
      boolean share = which == 1 || which == 3;
      String md = CompareMode.exportMarkdown(run, redact);
      String what = redact ? "redacted comparison Markdown" : "UNREDACTED comparison Markdown";
      String where = share ? "another app (text only)" : "the phone's clipboard";
      Runnable doAction = () -> {
        if (share) {
          Intent i = new Intent(Intent.ACTION_SEND)
              .setType("text/plain")
              .putExtra(Intent.EXTRA_SUBJECT, "VictorBots Comparison")
              .putExtra(Intent.EXTRA_TEXT, md);
          h.act().startActivity(Intent.createChooser(i, "Share comparison"));
        } else {
          ((ClipboardManager) h.act().getSystemService(Context.CLIPBOARD_SERVICE))
              .setPrimaryClip(ClipData.newPlainText("VictorBots", md));
          ui.toast("Comparison copied (" + (redact ? "redacted" : "unredacted") + ")");
        }
      };
      if (run.taint != null && run.taint.active()) {
        ui.confirmDeny(
            share ? "Share comparison?" : "Copy comparison?",
            OutsideContent.askText(run.taint, what, where),
            "Allow once",
            doAction,
            null);
      } else if (!redact) {
        ui.confirmDeny(
            "Export without redaction?",
            ChatExport.UNREDACTED_LABEL + "\n\nThis sends " + what + " to " + where + ".",
            "Export unredacted",
            doAction,
            null);
      } else {
        doAction.run();
      }
    });
  }

  private void guardedCopy(OutsideContent.Taint taint, String text, String what) {
    Runnable doCopy = () -> {
      ((ClipboardManager) h.act().getSystemService(Context.CLIPBOARD_SERVICE))
          .setPrimaryClip(ClipData.newPlainText("VictorBots", text));
      ui.toast(what + " copied to clipboard");
    };
    if (taint != null && taint.active()) {
      ui.confirmDeny(
          "Copy to the clipboard?",
          OutsideContent.askText(taint, "this " + what.toLowerCase(Locale.ROOT), "the phone's clipboard"),
          "Allow once",
          doCopy,
          null);
    } else {
      doCopy.run();
    }
  }
}
