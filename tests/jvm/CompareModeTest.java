import com.victorious.bots.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import org.json.JSONObject;

public final class CompareModeTest {
  static long addBot(Fakes.Env e, String name, long profile, String dcaModel) {
    long id = e.db.insert(
        "INSERT INTO bots(name,description,instructions,avatar,profile,dca_model,uid) VALUES(?,?,?,?,?,?,?)",
        name,
        "desc",
        "You are " + name + ".",
        "◆",
        profile,
        dcaModel == null ? "" : dcaModel,
        Ids.uid());
    return id;
  }

  static boolean throwsArg(Runnable r) {
    try {
      r.run();
      return false;
    } catch (IllegalArgumentException e) {
      return true;
    }
  }

  static boolean throwsState(Runnable r) {
    try {
      r.run();
      return false;
    } catch (IllegalStateException e) {
      return true;
    }
  }

  public static void main(String[] args) throws Exception {
    Fakes.Env e = Fakes.env();
    e.gateway.settings = e.kv;
    Memory mem = new Memory(e.db, e.kv);

    long bPc = addBot(e, "Android Engineer", e.pc, "");
    long bCloud = addBot(e, "Chief of Staff", e.cloud, "");
    long bDca1 = addBot(e, "QA Auditor", e.dca, "gemini-local");
    long bDca2 = addBot(e, "Knowledge Keeper", e.dca, "");

    // 1. Selection validation
    T.check("null selection rejected", throwsArg(() -> CompareMode.validateSelection(e.db, null)));
    T.check("1 bot rejected", throwsArg(() -> CompareMode.validateSelection(e.db, Collections.singletonList(bPc))));
    T.check("duplicates reducing to 1 rejected", throwsArg(() -> CompareMode.validateSelection(e.db, Arrays.asList(bPc, bPc))));
    T.check("4 bots rejected", throwsArg(() -> CompareMode.validateSelection(e.db, Arrays.asList(bPc, bCloud, bDca1, bDca2))));
    T.check("missing bot rejected", throwsArg(() -> CompareMode.validateSelection(e.db, Arrays.asList(bPc, 99999L))));
    List<Long> deduped = CompareMode.validateSelection(e.db, Arrays.asList(bPc, bCloud, bPc));
    T.eq("dedup preserves order", Arrays.asList(bPc, bCloud), deduped);

    // 2. Prompt validation
    T.check("blank prompt rejected", throwsArg(() -> CompareMode.validatePrompt("   ")));
    T.eq("valid prompt trimmed", "Compare architectures", CompareMode.validatePrompt("  Compare architectures  "));

    // 3. Policy planning: PC_ONLY vs PC_PREFERRED vs ALLOW_CLOUD
    long now = 1_766_700_000_000L;
    e.kv.put(Profiles.GLOBAL_POLICY, Policy.Mode.PC_ONLY.id);
    CompareMode.BatchPlan pcOnly = CompareMode.planBatch(
        e.db, e.profiles, e.gateway, e.kv, Arrays.asList(bPc, bCloud), null, 0, "hello", false, now);
    T.eq("PC_ONLY: PC slot allowed", false, pcOnly.slots.get(0).blocked);
    T.eq("PC_ONLY: Cloud slot blocked", true, pcOnly.slots.get(1).blocked);
    T.eq("PC_ONLY: not all blocked", false, pcOnly.allBlocked);

    e.kv.put(Profiles.GLOBAL_POLICY, Policy.Mode.PC_PREFERRED.id);
    CompareMode.BatchPlan pcPref = CompareMode.planBatch(
        e.db, e.profiles, e.gateway, e.kv, Arrays.asList(bPc, bCloud), null, 0, "hello", false, now);
    T.eq("PC_PREFERRED unconfirmed: cloud needs confirm", true, pcPref.slots.get(1).needsCloudConfirm);
    T.eq("PC_PREFERRED unconfirmed: batch needs confirm", true, pcPref.anyNeedsCloudConfirm);
    CompareMode.BatchPlan pcPrefOk = CompareMode.planBatch(
        e.db, e.profiles, e.gateway, e.kv, Arrays.asList(bPc, bCloud), null, 0, "hello", true, now);
    T.eq("PC_PREFERRED confirmed: cloud allowed", false, pcPrefOk.slots.get(1).blocked);
    T.eq("PC_PREFERRED confirmed: no confirm needed", false, pcPrefOk.anyNeedsCloudConfirm);

    // 4. Execution + partial failure isolation + usage logging
    e.kv.put(Profiles.GLOBAL_POLICY, Policy.Mode.ALLOW_CLOUD.id);
    long bCloudFail = addBot(e, "Failing Cloud", e.cloud, "");
    e.calls.clear();
    e.transport = (cfg, turns, stream, sink, cancel) -> {
      e.calls.add(cfg.base + "|" + cfg.key + "|" + cfg.model);
      String sys = turns.isEmpty() ? "" : turns.get(0).content;
      if (sys.contains("Failing Cloud")) {
        throw new ProviderError(ProviderError.Category.SERVER, 500, "upstream 500 with Bearer secret_token_99999", true);
      }
      Provider.Reply r = new Provider.Reply();
      r.text = "Reply from " + (sys.contains("Android Engineer") ? "PC" : "Cloud");
      r.modelReported = cfg.model + "-v2";
      r.usage.in = 15L;
      r.usage.out = 10L;
      r.latencyMs = 42;
      return r;
    };

    CompareMode.BatchPlan runBatch = CompareMode.planBatch(
        e.db, e.profiles, e.gateway, e.kv, Arrays.asList(bPc, bCloud, bCloudFail), null, 0, "Explain IPC", false, now);
    CompareMode.RunResult run = CompareMode.startRun(runBatch, now);
    CompareMode.runHttpsSlots(e.db, mem, e.gateway, runBatch, run, new Provider.Cancel(), null);

    T.eq("3 calls attempted", 3, e.calls.size());
    T.eq("2 slots succeeded", 2, run.doneCount());
    T.eq("slot 0 done", CompareMode.Status.DONE, run.slots.get(0).status);
    T.check("slot 0 receipt says PC", run.slots.get(0).receipt().startsWith("PC · "));
    T.eq("slot 1 done", CompareMode.Status.DONE, run.slots.get(1).status);
    T.check("slot 1 receipt says Cloud", run.slots.get(1).receipt().startsWith("Cloud · "));
    T.eq("slot 2 failed", CompareMode.Status.FAILED, run.slots.get(2).status);
    T.check("slot 2 error redacted bearer token", !run.slots.get(2).error.contains("secret_token_99999"));
    T.check("usage ledger logged compare replies", e.db.count("SELECT COUNT(*) n FROM usage") >= 3);

    // 5. Daily cloud budget enforcement (mid-batch cap reached between slot 1 and slot 2)
    long bCloudA = addBot(e, "Cloud A", e.cloud, "");
    long bCloudB = addBot(e, "Cloud B", e.cloud, "");
    // Cap at 60 tokens total today; earlier calls used 25 tokens (slot 1), so only 35 remain.
    long usedSoFar = CloudBudget.status(e.db, e.kv, System.currentTimeMillis()).tokens.longValue();
    CloudBudget.save(e.kv, String.valueOf(usedSoFar + 20), "");
    e.transport = (cfg, turns, stream, sink, cancel) -> {
      Provider.Reply r = new Provider.Reply();
      r.text = "budget reply";
      r.modelReported = cfg.model;
      r.usage.in = 15L;
      r.usage.out = 10L; // 25 tokens -> pushes over cap of usedSoFar + 20
      r.latencyMs = 10;
      return r;
    };
    CompareMode.BatchPlan budgetBatch = CompareMode.planBatch(
        e.db, e.profiles, e.gateway, e.kv, Arrays.asList(bCloudA, bCloudB), null, 0, "Budget check", false, System.currentTimeMillis());
    T.eq("before run budget not yet blocked", false, budgetBatch.cloudBudgetBlocked);
    CompareMode.RunResult budgetRun = CompareMode.startRun(budgetBatch, System.currentTimeMillis());
    CompareMode.runHttpsSlots(e.db, mem, e.gateway, budgetBatch, budgetRun, new Provider.Cancel(), null);
    T.eq("first cloud slot succeeded", CompareMode.Status.DONE, budgetRun.slots.get(0).status);
    T.eq("second cloud slot stopped by daily budget", CompareMode.Status.FAILED, budgetRun.slots.get(1).status);
    T.check("second slot mentions cloud budget", budgetRun.slots.get(1).error.toLowerCase(Locale.ROOT).contains("budget"));
    // Now pre-run planning must block cloud slots while still allowing PC slots.
    CompareMode.BatchPlan postCap = CompareMode.planBatch(
        e.db, e.profiles, e.gateway, e.kv, Arrays.asList(bPc, bCloudA), null, 0, "After cap", false, System.currentTimeMillis());
    T.eq("post-cap batch sees budget blocked", true, postCap.cloudBudgetBlocked);
    T.eq("post-cap PC slot still allowed", false, postCap.slots.get(0).blocked);
    T.eq("post-cap cloud slot blocked", true, postCap.slots.get(1).blocked);
    CloudBudget.save(e.kv, "", ""); // clear cap for remaining tests

    // 6. Outside-content taint propagation (from source chat and from bot)
    long srcChat = e.db.insert("INSERT INTO chats(bot,title,created,uid) VALUES(?,?,?,?)", bPc, "Web chat", now, Ids.uid());
    OutsideContent.markChat(e.db, srcChat, OutsideContent.WEB);
    CompareMode.BatchPlan taintedChat = CompareMode.planBatch(
        e.db, e.profiles, e.gateway, e.kv, Arrays.asList(bPc, bCloud), null, srcChat, "Summarize", false, now);
    T.eq("tainted source chat propagates taint", true, taintedChat.taint.active());
    T.check("taint contains web", taintedChat.taint.sources.contains(OutsideContent.WEB));

    long cardBot = addBot(e, "Imported Card", e.pc, "");
    OutsideContent.markBot(e.db, cardBot, OutsideContent.CARD);
    CompareMode.BatchPlan taintedBot = CompareMode.planBatch(
        e.db, e.profiles, e.gateway, e.kv, Arrays.asList(cardBot, bPc), null, 0, "Hello", false, now);
    T.eq("tainted bot propagates taint", true, taintedBot.taint.active());
    T.check("taint contains card", taintedBot.taint.sources.contains(OutsideContent.CARD));

    // 7. DroidCommand DcaQueue serialization (strictly one outstanding request at a time)
    CompareMode.BatchPlan dcaBatch = CompareMode.planBatch(
        e.db, e.profiles, e.gateway, e.kv, Arrays.asList(bDca1, bDca2), null, 0, "Ask phone", false, now);
    T.eq("2 DCA slots counted", 2, dcaBatch.dcaCount);
    T.check("preview notes one-at-a-time", String.join("\n", dcaBatch.previewLines()).contains("one request at a time"));
    CompareMode.RunResult dcaRun = CompareMode.startRun(dcaBatch, now);
    T.eq("first pending is 0", 0, dcaRun.dcaQueue.nextPendingIndex());
    CompareMode.SlotPlan first = dcaRun.dcaQueue.startNext();
    T.eq("started bot is bDca1", bDca1, first.botId);
    T.eq("active index is 0", 0, dcaRun.dcaQueue.activeIndex());
    T.eq("nextPendingIndex blocked while active", -1, dcaRun.dcaQueue.nextPendingIndex());
    T.check("second startNext throws while active", throwsState(() -> dcaRun.dcaQueue.startNext()));
    dcaRun.dcaQueue.completeActive("Phone answer 1", "gemini-local");
    T.eq("slot 0 done", CompareMode.Status.DONE, dcaRun.slots.get(0).status);
    T.check("DCA receipt honest about unverifiable destination", dcaRun.slots.get(0).receipt().contains("destination not verifiable"));
    T.eq("next pending unlocked as 1", 1, dcaRun.dcaQueue.nextPendingIndex());
    CompareMode.SlotPlan second = dcaRun.dcaQueue.startNext();
    T.eq("started bot is bDca2", bDca2, second.botId);
    dcaRun.dcaQueue.failActive("DroidCommand cancelled");
    T.eq("slot 1 failed", CompareMode.Status.FAILED, dcaRun.slots.get(1).status);
    T.eq("queue empty", -1, dcaRun.dcaQueue.nextPendingIndex());

    // 8. Continue in chat (creates fresh chat, leaves existing chats untouched, preserves taint)
    long chatsBefore = e.db.count("SELECT COUNT(*) n FROM chats");
    long newChatId = CompareMode.continueInChat(e.db, bPc, "Explain IPC", run.slots.get(0), taintedChat.taint);
    T.eq("exactly 1 new chat created", chatsBefore + 1, e.db.count("SELECT COUNT(*) n FROM chats"));
    T.eq("new chat has 2 messages", 2L, e.db.count("SELECT COUNT(*) n FROM messages WHERE chat=?", newChatId));
    T.check("new chat preserves outside taint", OutsideContent.of(e.db, e.kv, newChatId).sources.contains(OutsideContent.WEB));
    T.check("continue rejects failed slot", throwsArg(() -> CompareMode.continueInChat(e.db, bCloudFail, "Explain IPC", run.slots.get(2), null)));
    T.check("continue rejects mismatched bot id", throwsArg(() -> CompareMode.continueInChat(e.db, bCloud, "Explain IPC", run.slots.get(0), null)));

    // 9. Markdown export & redaction
    run.prompt = "Check key sk-live_secret1234567890";
    run.slots.get(0).text = "Use api_key=my_secret_value_999 for local test";
    String mdRedacted = CompareMode.exportMarkdown(run, true);
    T.check("redacted export has redacted label", mdRedacted.contains(ChatExport.REDACTED_LABEL));
    T.check("redacted export strips sk- key", !mdRedacted.contains("sk-live_secret1234567890"));
    T.check("redacted export strips api_key", !mdRedacted.contains("my_secret_value_999"));
    T.check("redacted export never leaks stored cloud key", !mdRedacted.contains("cloud-key-1234"));
    String mdRaw = CompareMode.exportMarkdown(run, false);
    T.check("unredacted export has unredacted label", mdRaw.contains(ChatExport.UNREDACTED_LABEL));

    // 10. Source-scan invariants
    String modeSrc = new String(Files.readAllBytes(Paths.get("app/src/main/java/com/victorious/bots/CompareMode.java")), StandardCharsets.UTF_8);
    String screenSrc = new String(Files.readAllBytes(Paths.get("app/src/main/java/com/victorious/bots/CompareScreen.java")), StandardCharsets.UTF_8);
    T.check("CompareMode has no android imports", !modeSrc.contains("import android."));
    T.check("CompareScreen never calls Provider.chat", !screenSrc.contains("Provider.chat"));
    T.check("CompareScreen never uses FileProvider or EXTRA_STREAM", !screenSrc.contains("FileProvider") && !screenSrc.contains("EXTRA_STREAM"));

    T.done();
  }
}
