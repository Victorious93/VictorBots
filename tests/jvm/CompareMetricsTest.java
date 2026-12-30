import com.victorious.bots.*;
import java.util.*;
import org.json.JSONObject;

/**
 * Roadmap "Compare task success, latency and memory independently". Compare mode keeps the result (answered, failed,
 * blocked, cancelled), the reply time and the number of approved memory items as three separate facts per bot: no
 * combined score, a slower bot is not marked as worse, and a bot with more memory is not marked as better. The memory
 * count is what actually went into that bot's request, never another bot's memory. Whether the answer solved the task
 * stays the owner's judgment and is not recorded here. Fictional bots and facts; fake transport; nothing on a device.
 */
public final class CompareMetricsTest {
  public static void main(String[] args) throws Exception {
    Fakes.Env e = Fakes.env();
    e.gateway.settings = e.kv;
    Memory mem = new Memory(e.db, e.kv);
    e.kv.put(Profiles.GLOBAL_POLICY, Policy.Mode.ALLOW_CLOUD.id);
    long fast = CompareModeTest.addBot(e, "Fast Fox", e.pc, "");
    long slow = CompareModeTest.addBot(e, "Slow Owl", e.pc, "");
    long bare = CompareModeTest.addBot(e, "Bare Hen", e.pc, "");
    mem.add("bot", fast, "", "Fox likes plum jam", "owner", "active", 0, 0, "");
    mem.add("bot", slow, "", "Owl likes plum jam", "owner", "active", 0, 0, "");
    mem.add("bot", slow, "", "Owl sleeps in the plum tree", "owner", "active", 0, 0, "");
    mem.add("bot", bare, "", "Hen item not approved yet", "assistant", "suggested", 0, 0, "");

    e.transport = (cfg, turns, stream, sink, cancel) -> {
      String sys = turns.isEmpty() ? "" : turns.get(0).content;
      if (sys.contains("Bare Hen")) throw new ProviderError(ProviderError.Category.SERVER, 500, "upstream error", true);
      Provider.Reply r = new Provider.Reply();
      r.text = "ok";
      r.modelReported = cfg.model;
      r.latencyMs = sys.contains("Slow Owl") ? 900 : 40;
      return r;
    };
    long now = 1_766_700_000_000L;
    CompareMode.BatchPlan batch = CompareMode.planBatch(
        e.db, e.profiles, e.gateway, e.kv, Arrays.asList(fast, slow, bare), null, 0, "plum jam", false, now);
    CompareMode.RunResult run = CompareMode.startRun(batch, now);
    T.eq("no memory count before anything runs", null, run.slots.get(0).memoryItems);
    CompareMode.runHttpsSlots(e.db, mem, e.gateway, batch, run, new Provider.Cancel(), null);

    CompareMode.SlotResult f = run.slots.get(0), s = run.slots.get(1), b = run.slots.get(2);
    T.eq("fast bot: answered", CompareMode.Status.DONE, f.status);
    T.eq("slow bot: answered", CompareMode.Status.DONE, s.status);
    T.eq("fast bot: reply time", 40L, f.latencyMs);
    T.eq("slow bot: reply time", 900L, s.latencyMs);
    T.eq("fast bot: its own memory only", Integer.valueOf(1), f.memoryItems);
    T.eq("slow bot: its own memory only", Integer.valueOf(2), s.memoryItems);
    T.check("receipt shows time and memory side by side", f.receipt().contains("40 ms") && f.receipt().endsWith("memory 1"));
    T.check("slow receipt shows its own numbers", s.receipt().contains("900 ms") && s.receipt().endsWith("memory 2"));
    T.check("receipts never rank or score", !f.receipt().toLowerCase(Locale.ROOT).matches(".*(best|worse|better|score|rank|winner).*")
        && !s.receipt().toLowerCase(Locale.ROOT).matches(".*(best|worse|better|score|rank|winner).*"));

    T.eq("failed bot: failed, not answered", CompareMode.Status.FAILED, b.status);
    T.eq("failed bot: no memory count (nothing came back)", null, b.memoryItems);
    T.check("failed receipt carries no time or memory", b.receipt().startsWith("Failed") && !b.receipt().contains("memory"));

    JSONObject meta = new JSONObject(f.metaJson);
    T.eq("reply meta keeps time", 40L, meta.getLong("ms"));
    T.eq("reply meta keeps memory count", 1, meta.getInt("mem"));
    T.check("memory text itself never goes into the meta or receipt", !f.metaJson.contains("plum") && !f.receipt().contains("plum")
        && !s.metaJson.contains("plum") && !s.receipt().contains("plum"));

    // A bot with no approved memory says so; a suggested (not approved) item does not count.
    long none = CompareModeTest.addBot(e, "Plain Cat", e.pc, "");
    mem.add("bot", none, "", "Cat item waiting for review", "assistant", "suggested", 0, 0, "");
    CompareMode.BatchPlan b2 = CompareMode.planBatch(
        e.db, e.profiles, e.gateway, e.kv, Arrays.asList(none, fast), null, 0, "plum jam", false, now);
    CompareMode.RunResult r2 = CompareMode.startRun(b2, now);
    CompareMode.runHttpsSlots(e.db, mem, e.gateway, b2, r2, new Provider.Cancel(), null);
    T.eq("no approved memory counts as zero", Integer.valueOf(0), r2.slots.get(0).memoryItems);
    T.check("receipt says no memory used", r2.slots.get(0).receipt().endsWith("no memory used"));

    // A cancelled or blocked slot sends nothing, so it has no time or memory count.
    CompareMode.BatchPlan b3 = CompareMode.planBatch(
        e.db, e.profiles, e.gateway, e.kv, Arrays.asList(fast, slow), null, 0, "plum jam", false, now);
    CompareMode.RunResult r3 = CompareMode.startRun(b3, now);
    Provider.Cancel stop = new Provider.Cancel();
    stop.cancel();
    CompareMode.runHttpsSlots(e.db, mem, e.gateway, b3, r3, stop, null);
    T.eq("cancelled slot: cancelled", CompareMode.Status.CANCELLED, r3.slots.get(0).status);
    T.eq("cancelled slot: no memory count", null, r3.slots.get(0).memoryItems);
    T.eq("cancelled slot: no reply time", 0L, r3.slots.get(0).latencyMs);
    T.done();
  }
}
