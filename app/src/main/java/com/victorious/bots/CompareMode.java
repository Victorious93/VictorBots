package com.victorious.bots;

import java.util.*;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Pure-Java engine for Compare mode: sends one prompt to 2–3 selected bots and collects their
 * replies with honest per-bot receipts, enforcing Gateway policy, daily cloud budget, outside-content
 * taint, and DroidCommand's one-outstanding-request rule. No schema change.
 */
public final class CompareMode {
  public static final int MIN_BOTS = 2;
  public static final int MAX_BOTS = 3;
  public static final int MAX_EXPORT_CHARS = ChatExport.MAX_CHARS;

  public enum Status {
    PENDING,
    WAITING_DCA,
    DONE,
    FAILED,
    BLOCKED,
    CANCELLED
  }

  public interface SlotListener {
    void onUpdate(int index, SlotResult slot);
  }

  public static final class SlotPlan {
    public long botId;
    public String botName = "";
    public String botAvatar = "";
    public String botProject = "";
    public String botInstructions = "";
    public String dcaModel = "";
    public long profileOverride;
    public Gateway.Plan plan;
    public JobRoutePreview.Preview route;
    public boolean isDroidCommand;
    public boolean isCloud;
    public boolean needsCloudConfirm;
    public boolean blocked;
    public String blockReason = "";

    public String destinationLabel() {
      if (plan == null || plan.profile == null) return "no provider configured";
      return Diagnostics.destination(plan.profile);
    }

    public String modelLabel() {
      if (isDroidCommand) {
        return dcaModel.isEmpty() ? DcaModels.DEFAULT_LABEL : dcaModel;
      }
      if (plan == null || plan.model == null || plan.model.trim().isEmpty()) return "no model set";
      return plan.model;
    }
  }

  public static final class BatchPlan {
    public String prompt = "";
    public long sourceChatId;
    public boolean ownerConfirmedCloud;
    public List<SlotPlan> slots = new ArrayList<>();
    public OutsideContent.Taint taint = new OutsideContent.Taint();
    public CloudBudget.Status cloudBudget;
    public boolean cloudBudgetBlocked;
    public String cloudBudgetNotice = "";
    public int pcCount;
    public int cloudCount;
    public int dcaCount;
    public boolean anyNeedsCloudConfirm;
    public boolean allBlocked;

    /** Human-readable route, budget, serialization and outside-content preview lines. */
    public List<String> previewLines() {
      List<String> out = new ArrayList<>();
      for (SlotPlan s : slots) {
        StringBuilder line = new StringBuilder();
        line.append(s.botName).append(": ").append(s.destinationLabel()).append(" · ").append(s.modelLabel());
        if (s.plan != null && s.plan.mode != null) line.append(" · ").append(s.plan.mode.label);
        if (s.blocked) line.append(" [blocked: ").append(s.blockReason).append("]");
        else if (s.needsCloudConfirm) line.append(" [needs your one-time OK]");
        out.add(line.toString());
      }
      if (cloudCount > 0 && cloudBudget != null && cloudBudget.limits.any()) {
        out.add(cloudBudgetBlocked ? cloudBudgetNotice : "Daily cloud budget: " + String.join("; ", CloudBudget.summary(cloudBudget)));
      }
      if (dcaCount > 1) {
        out.add("DroidCommand handles one request at a time, so DroidCommand bots will ask for your Allow one after another.");
      } else if (dcaCount == 1) {
        out.add("DroidCommand asks for your Allow on screen; VictorBots cannot verify its destination.");
      }
      if (taint != null && taint.active()) {
        out.add("Outside content present: " + OutsideContent.describe(taint.sources));
      }
      return out;
    }
  }

  public static final class SlotResult {
    public long botId;
    public String botName = "";
    public String botAvatar = "";
    public long profileId;
    public Policy.Kind kind;
    public String destination = "";
    public String model = "";
    public String modelReported = "";
    public String dcaAsked = "";
    public Status status = Status.PENDING;
    public boolean ok;
    public String text = "";
    public String error = "";
    public Long tokensIn;
    public Long tokensOut;
    public long latencyMs;
    /**
     * How many approved memory items went into this slot's request. {@code null} when nothing was sent or it is not
     * known (DroidCommand slots). Kept apart from the result status and the reply time: no combined score.
     */
    public Integer memoryItems;
    public String metaJson = "{}";

    public String receipt() {
      if (status == Status.PENDING) return "Pending · " + destination;
      if (status == Status.WAITING_DCA) return "Waiting for DroidCommand consent…";
      if (status == Status.BLOCKED) return "Not sent — " + error;
      if (status == Status.CANCELLED) return "Cancelled" + (error.isEmpty() ? "" : " — " + error);
      if (!ok) return "Failed — " + (error.isEmpty() ? "request failed" : error);
      if (kind == Policy.Kind.DROIDCOMMAND) {
        String m = !modelReported.isEmpty() ? modelReported
            : (!dcaAsked.isEmpty() ? dcaAsked + " (requested)" : "model chosen by DroidCommand");
        return "DroidCommand · " + m + " · destination not verifiable";
      }
      String where = kind == Policy.Kind.PC ? "PC" : (kind == Policy.Kind.CLOUD ? "Cloud" : "Provider");
      String m = !modelReported.isEmpty() ? modelReported : model;
      StringBuilder b = new StringBuilder();
      b.append(where).append(" · ").append(destination);
      if (!m.isEmpty()) b.append(" · ").append(m);
      if (tokensIn != null || tokensOut != null) {
        b.append(" · tokens ");
        b.append(tokensIn == null ? "?" : tokensIn).append("/").append(tokensOut == null ? "?" : tokensOut);
      }
      if (latencyMs > 0) b.append(" · ").append(latencyMs).append(" ms");
      if (memoryItems != null) b.append(" · ").append(memoryItems == 0 ? "no memory used" : "memory " + memoryItems);
      return b.toString();
    }
  }

  /**
   * Serializes DroidCommand COMPANION_ASSIST requests across a compare run so at most one
   * DroidCommand request is outstanding at any moment.
   */
  public static final class DcaQueue {
    private final List<SlotPlan> plans;
    private final List<SlotResult> results;
    private final List<Integer> queue = new ArrayList<>();
    private int activeIndex = -1;

    DcaQueue(List<SlotPlan> plans, List<SlotResult> results) {
      this.plans = plans;
      this.results = results;
      for (int i = 0; i < plans.size(); i++) {
        SlotPlan sp = plans.get(i);
        if (sp.isDroidCommand && !sp.blocked) queue.add(i);
      }
    }

    public int activeIndex() {
      return activeIndex;
    }

    public boolean hasActive() {
      return activeIndex >= 0;
    }

    public int remainingCount() {
      return queue.size() + (activeIndex >= 0 ? 1 : 0);
    }

    /** Next queued slot index, or -1 if a DroidCommand request is already active or none remain. */
    public int nextPendingIndex() {
      if (activeIndex >= 0 || queue.isEmpty()) return -1;
      return queue.get(0);
    }

    /** Marks the next queued DroidCommand slot active. Throws if one is already outstanding. */
    public SlotPlan startNext() {
      if (activeIndex >= 0) {
        throw new IllegalStateException("A DroidCommand request is already waiting. Finish or cancel it before starting the next bot.");
      }
      if (queue.isEmpty()) return null;
      int idx = queue.remove(0);
      activeIndex = idx;
      SlotResult sr = results.get(idx);
      sr.status = Status.WAITING_DCA;
      return plans.get(idx);
    }

    public SlotResult completeActive(String replyText, String modelUsed) {
      if (activeIndex < 0) return null;
      int idx = activeIndex;
      activeIndex = -1;
      SlotPlan sp = plans.get(idx);
      SlotResult sr = results.get(idx);
      sr.status = Status.DONE;
      sr.ok = true;
      sr.text = replyText == null ? "" : replyText;
      sr.modelReported = modelUsed == null ? "" : modelUsed.trim();
      sr.dcaAsked = sp.dcaModel == null ? "" : sp.dcaModel;
      sr.metaJson = DcaModels.replyMeta(sr.dcaAsked, sr.modelReported);
      return sr;
    }

    public SlotResult failActive(String error) {
      if (activeIndex < 0) return null;
      int idx = activeIndex;
      activeIndex = -1;
      SlotResult sr = results.get(idx);
      sr.status = Status.FAILED;
      sr.ok = false;
      sr.error = Redact.text(error == null || error.trim().isEmpty() ? "DroidCommand request failed." : error.trim());
      return sr;
    }

    public void cancelAll(String reason) {
      String msg = Redact.text(reason == null ? "" : reason.trim());
      if (activeIndex >= 0) {
        SlotResult sr = results.get(activeIndex);
        sr.status = Status.CANCELLED;
        sr.ok = false;
        sr.error = msg;
        activeIndex = -1;
      }
      while (!queue.isEmpty()) {
        int idx = queue.remove(0);
        SlotResult sr = results.get(idx);
        sr.status = Status.CANCELLED;
        sr.ok = false;
        sr.error = msg;
      }
    }
  }

  public static final class RunResult {
    public String prompt = "";
    public long createdAt;
    public OutsideContent.Taint taint = new OutsideContent.Taint();
    public List<SlotResult> slots = new ArrayList<>();
    public DcaQueue dcaQueue;

    public int doneCount() {
      int n = 0;
      for (SlotResult s : slots) if (s.ok) n++;
      return n;
    }

    public boolean anyPending() {
      for (SlotResult s : slots) {
        if (s.status == Status.PENDING || s.status == Status.WAITING_DCA) return true;
      }
      return false;
    }
  }

  private CompareMode() {}

  /** Deduplicates bot ids preserving order, verifies every bot exists, and enforces 2–3 bots. */
  public static List<Long> validateSelection(Db db, List<Long> botIds) {
    if (botIds == null) throw new IllegalArgumentException("Select between " + MIN_BOTS + " and " + MAX_BOTS + " bots to compare.");
    LinkedHashSet<Long> unique = new LinkedHashSet<>();
    for (Long id : botIds) {
      if (id != null && id > 0) unique.add(id);
    }
    if (unique.size() < MIN_BOTS) {
      throw new IllegalArgumentException("Select at least " + MIN_BOTS + " distinct bots to compare.");
    }
    if (unique.size() > MAX_BOTS) {
      throw new IllegalArgumentException("Select at most " + MAX_BOTS + " bots to compare at once.");
    }
    List<Long> valid = new ArrayList<>(unique.size());
    for (long id : unique) {
      JSONObject bot = db.one("SELECT id FROM bots WHERE id=?", id);
      if (bot == null) throw new IllegalArgumentException("Selected bot no longer exists.");
      valid.add(id);
    }
    return valid;
  }

  /** Validates the comparison prompt against Rules.MAX_INPUT. */
  public static String validatePrompt(String prompt) {
    Rules.length(prompt, Rules.MAX_INPUT, "Prompt");
    return prompt.trim();
  }

  /** Resolves routes, policy, daily cloud budget, and outside-content taint without sending anything. */
  public static BatchPlan planBatch(
      Db db,
      Profiles profiles,
      Gateway gateway,
      KV kv,
      List<Long> botIds,
      Map<Long, Long> profileOverrides,
      long sourceChatId,
      String prompt,
      boolean ownerConfirmedCloud,
      long nowMs) {
    List<Long> selected = validateSelection(db, botIds);
    String cleanPrompt = prompt == null ? "" : prompt.trim();
    BatchPlan batch = new BatchPlan();
    batch.prompt = cleanPrompt;
    batch.sourceChatId = sourceChatId;
    batch.ownerConfirmedCloud = ownerConfirmedCloud;

    OutsideContent.Taint taint = sourceChatId != 0
        ? OutsideContent.of(db, kv, sourceChatId, cleanPrompt)
        : new OutsideContent.Taint();

    Policy.Mode globalMode = profiles.globalMode();
    int blockedCount = 0;

    for (long botId : selected) {
      JSONObject bot = db.one("SELECT * FROM bots WHERE id=?", botId);
      if (bot == null) throw new IllegalArgumentException("Selected bot no longer exists.");
      for (String src : OutsideContent.parse(bot.optString("outside"))) {
        taint.sources.add(src);
      }
      long override = profileOverrides == null ? 0L : profileOverrides.getOrDefault(botId, 0L);
      Gateway.Plan plan = gateway.plan(botId, override, Policy.Purpose.CHAT, ownerConfirmedCloud, "");

      SlotPlan sp = new SlotPlan();
      sp.botId = botId;
      sp.botName = bot.optString("name", "Bot");
      sp.botAvatar = bot.optString("avatar", "◆");
      sp.botProject = bot.optString("project", "");
      sp.botInstructions = bot.optString("instructions", "");
      sp.dcaModel = bot.optString("dca_model", "");
      sp.profileOverride = override;
      sp.plan = plan;
      sp.route = JobRoutePreview.preview(db, gateway, kv, botId, override, plan);

      if (plan.profile == null) {
        sp.blocked = true;
        sp.blockReason = "No provider profile is configured.";
      } else {
        sp.isDroidCommand = plan.profile.kind == Policy.Kind.DROIDCOMMAND;
        sp.isCloud = plan.profile.kind == Policy.Kind.CLOUD;
        if (sp.isDroidCommand) batch.dcaCount++;
        else if (sp.isCloud) batch.cloudCount++;
        else batch.pcCount++;

        if (!plan.decision.allowed) {
          if (globalMode == Policy.Mode.PC_PREFERRED && plan.profile.kind != Policy.Kind.PC && !ownerConfirmedCloud) {
            sp.needsCloudConfirm = true;
            batch.anyNeedsCloudConfirm = true;
          } else {
            sp.blocked = true;
            sp.blockReason = plan.decision.reason;
          }
        } else if (!sp.isDroidCommand && (plan.model == null || plan.model.trim().isEmpty())) {
          sp.blocked = true;
          sp.blockReason = "No model is set for " + plan.profile.name + ".";
        }
      }
      if (sp.blocked) blockedCount++;
      batch.slots.add(sp);
    }

    batch.taint = taint;
    if (batch.cloudCount > 0 && kv != null) {
      batch.cloudBudget = CloudBudget.status(db, kv, nowMs);
      if (batch.cloudBudget.blocked()) {
        batch.cloudBudgetBlocked = true;
        batch.cloudBudgetNotice = CloudBudget.blockedNotice(batch.cloudBudget);
        for (SlotPlan sp : batch.slots) {
          if (sp.isCloud && !sp.blocked) {
            sp.blocked = true;
            sp.needsCloudConfirm = false;
            sp.blockReason = batch.cloudBudgetNotice;
            blockedCount++;
          }
        }
      }
    }
    batch.allBlocked = blockedCount >= batch.slots.size();
    return batch;
  }

  /** Creates a RunResult initialized from a BatchPlan, ready for HTTPS execution and DroidCommand stepping. */
  public static RunResult startRun(BatchPlan batch, long nowMs) {
    validatePrompt(batch.prompt);
    RunResult run = new RunResult();
    run.prompt = batch.prompt;
    run.createdAt = nowMs;
    run.taint = batch.taint == null ? new OutsideContent.Taint() : batch.taint;
    for (SlotPlan sp : batch.slots) {
      SlotResult sr = new SlotResult();
      sr.botId = sp.botId;
      sr.botName = sp.botName;
      sr.botAvatar = sp.botAvatar;
      sr.profileId = sp.plan != null && sp.plan.profile != null ? sp.plan.profile.id : 0L;
      sr.kind = sp.plan != null && sp.plan.profile != null ? sp.plan.profile.kind : null;
      sr.destination = sp.destinationLabel();
      sr.model = sp.modelLabel();
      sr.dcaAsked = sp.dcaModel;
      if (sp.blocked) {
        sr.status = Status.BLOCKED;
        sr.ok = false;
        sr.error = sp.blockReason;
      } else if (sp.needsCloudConfirm) {
        sr.status = Status.BLOCKED;
        sr.ok = false;
        sr.error = "Needs your one-time confirmation before sending off your PC.";
      } else {
        sr.status = Status.PENDING;
      }
      run.slots.add(sr);
    }
    run.dcaQueue = new DcaQueue(batch.slots, run.slots);
    return run;
  }

  /**
   * Executes every non-DroidCommand slot through Gateway.run so policy, route pinning, daily cloud
   * budget, and usage logging are enforced per reply. Partial failures stay isolated to their slot.
   */
  public static void runHttpsSlots(
      Db db,
      Memory memory,
      Gateway gateway,
      BatchPlan batch,
      RunResult run,
      Provider.Cancel cancel,
      SlotListener listener) {
    PromptBuilder pb = new PromptBuilder(db, memory);
    for (int i = 0; i < batch.slots.size(); i++) {
      SlotPlan sp = batch.slots.get(i);
      SlotResult sr = run.slots.get(i);
      if (sp.isDroidCommand || sr.status != Status.PENDING) continue;
      if (cancel != null && cancel.isCancelled()) {
        sr.status = Status.CANCELLED;
        sr.ok = false;
        sr.error = "Stopped by you.";
        if (listener != null) listener.onUpdate(i, sr);
        continue;
      }
      JSONObject bot = db.one("SELECT * FROM bots WHERE id=?", sp.botId);
      if (bot == null) {
        sr.status = Status.FAILED;
        sr.ok = false;
        sr.error = "Bot no longer exists.";
        if (listener != null) listener.onUpdate(i, sr);
        continue;
      }
      try {
        PromptBuilder.Built built = pb.build(bot, null, sp.plan.profile, batch.prompt, Collections.emptyList(), "");
        Gateway.Req req = new Gateway.Req();
        req.purpose = Policy.Purpose.CHAT;
        req.botId = sp.botId;
        req.profileOverride = sp.profileOverride;
        req.ownerConfirmed = batch.ownerConfirmedCloud;
        req.expectedPlan = sp.plan;
        req.turns = built.plan.turns;
        req.stream = false;
        req.cancel = cancel;
        Gateway.Result res = gateway.run(req);
        sr.status = Status.DONE;
        sr.ok = true;
        sr.text = res.reply.text == null ? "" : res.reply.text;
        sr.modelReported = res.reply.modelReported == null ? "" : res.reply.modelReported;
        sr.tokensIn = res.reply.usage == null ? null : res.reply.usage.in;
        sr.tokensOut = res.reply.usage == null ? null : res.reply.usage.out;
        sr.latencyMs = res.reply.latencyMs;
        sr.memoryItems = built.memory.size();
        sr.metaJson = buildReplyMeta(sp, res, sr.memoryItems);
      } catch (Gateway.Denied d) {
        sr.status = Status.FAILED;
        sr.ok = false;
        sr.error = Redact.text(d.getMessage() == null ? "Blocked by policy." : d.getMessage());
      } catch (ProviderError e) {
        sr.status = Status.FAILED;
        sr.ok = false;
        sr.error = Redact.text(e.getMessage() == null ? "Provider error." : e.getMessage());
      } catch (Exception e) {
        sr.status = Status.FAILED;
        sr.ok = false;
        sr.error = Redact.text(e.getMessage() == null ? "Request failed." : e.getMessage());
      }
      if (listener != null) listener.onUpdate(i, sr);
    }
  }

  /** Builds character-budgeted COMPANION_ASSIST turns for one DroidCommand slot. */
  public static List<Rules.Turn> buildDcaTurns(Memory memory, JSONObject bot, String prompt) {
    String asked = bot.optString("dca_model");
    String sys = PromptVars.expand(bot.optString("instructions"), bot.optString("name"), asked)
        + Memory.block(memory.retrieve(bot.optLong("id"), bot.optString("project"), prompt, memory.budgetTokens(), 3.0));
    return Rules.context(Collections.emptyList(), sys, prompt);
  }

  private static String buildReplyMeta(SlotPlan sp, Gateway.Result res, int memoryItems) {
    JSONObject o = new JSONObject();
    try {
      if (sp.plan != null && sp.plan.profile != null) {
        o.put("dest", Diagnostics.destination(sp.plan.profile));
        o.put("kind", sp.plan.profile.kind.name());
      }
      String m = res.reply.modelReported != null && !res.reply.modelReported.isEmpty()
          ? res.reply.modelReported
          : (sp.plan == null ? "" : sp.plan.model);
      if (!m.isEmpty()) o.put("model", m);
      if (res.reply.usage != null) {
        if (res.reply.usage.in != null) o.put("in", res.reply.usage.in);
        if (res.reply.usage.out != null) o.put("out", res.reply.usage.out);
      }
      if (res.reply.latencyMs > 0) o.put("ms", res.reply.latencyMs);
      o.put("mem", memoryItems);
      o.put("compare", true);
    } catch (JSONException ignored) {
    }
    return o.toString();
  }

  /**
   * Starts a fresh conversation with one bot seeded with the comparison prompt and its chosen reply,
   * leaving all existing conversations untouched. Preserves outside-content taint on the new chat.
   */
  public static long continueInChat(Db db, long botId, String prompt, SlotResult chosen, OutsideContent.Taint taint) {
    if (chosen == null || !chosen.ok || chosen.text == null || chosen.text.trim().isEmpty()) {
      throw new IllegalArgumentException("Choose a completed reply to continue in chat.");
    }
    if (chosen.botId != botId) {
      throw new IllegalArgumentException("Reply does not belong to this bot.");
    }
    String cleanPrompt = validatePrompt(prompt);
    JSONObject bot = db.one("SELECT id FROM bots WHERE id=?", botId);
    if (bot == null) throw new IllegalArgumentException("Bot no longer exists.");

    long now = System.currentTimeMillis();
    String title = clipTitle(cleanPrompt, 65);
    long chatId = db.insert(
        "INSERT INTO chats(bot,title,created,uid) VALUES(?,?,?,?)",
        botId,
        title,
        now,
        Ids.uid());
    db.insert(
        "INSERT INTO messages(chat,role,body,status,created,author,meta) VALUES(?,?,?,?,?,?,?)",
        chatId,
        "user",
        cleanPrompt,
        "done",
        now,
        0L,
        "{}");
    db.insert(
        "INSERT INTO messages(chat,role,body,status,created,author,meta) VALUES(?,?,?,?,?,?,?)",
        chatId,
        "assistant",
        chosen.text,
        "done",
        now + 1,
        0L,
        chosen.metaJson == null || chosen.metaJson.isEmpty() ? "{}" : chosen.metaJson);
    if (taint != null && taint.active()) {
      for (String src : taint.sources) OutsideContent.markChat(db, chatId, src);
    }
    return chatId;
  }

  /** Exports a compare run as Markdown. Redacted by default; never includes API keys or avatar bytes. */
  public static String exportMarkdown(RunResult run, boolean redact) {
    if (run == null) throw new IllegalArgumentException("Nothing to export yet.");
    StringBuilder b = new StringBuilder();
    b.append("# VictorBots Comparison\n\n");
    b.append(redact ? ChatExport.REDACTED_LABEL : ChatExport.UNREDACTED_LABEL).append("\n\n");
    b.append("## Prompt\n\n");
    b.append(redact ? Redact.text(run.prompt) : run.prompt).append("\n\n");
    for (SlotResult s : run.slots) {
      b.append("## ").append(s.botName).append("\n\n");
      b.append("_").append(redact ? Redact.text(s.receipt()) : s.receipt()).append("_\n\n");
      if (s.ok) {
        b.append(redact ? Redact.text(s.text) : s.text).append("\n\n");
      } else {
        String err = s.error.isEmpty() ? s.status.name().toLowerCase(Locale.ROOT) : s.error;
        b.append("> ").append(redact ? Redact.text(err) : err).append("\n\n");
      }
    }
    String out = b.toString().trim() + "\n";
    if (out.length() > MAX_EXPORT_CHARS) {
      out = out.substring(0, MAX_EXPORT_CHARS - 32) + "\n\n[Truncated for export size]\n";
    }
    return out;
  }

  private static String clipTitle(String s, int max) {
    String clean = s.replace('\n', ' ').replace('\r', ' ').trim();
    return clean.length() <= max ? clean : clean.substring(0, max - 1) + "…";
  }
}
