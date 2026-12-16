import com.victorious.bots.*;
import java.util.*;
import org.json.*;

/** RoutineNotice edge cases: wording, clipping, summaries, the fresh-completion baseline and PC run normalisation. */
public final class RoutineNoticeTest {
  static JSONObject run(long sch, String st, String err) throws Exception {
    return new JSONObject().put("scheduled", sch).put("status", st).put("error", err);
  }

  public static void main(String[] a) throws Exception {
    // clip
    T.eq("clip null", "", RoutineNotice.clip(null, 5));
    T.eq("clip short unchanged", "abc", RoutineNotice.clip("abc", 5));
    T.eq("clip exact length unchanged", "abcde", RoutineNotice.clip("abcde", 5));
    T.eq("clip long gets an ellipsis within the limit", "abcd…", RoutineNotice.clip("abcdefgh", 5));
    String emoji = "ab\uD83D\uDE00cd"; // surrogate pair at index 2-3
    String cut = RoutineNotice.clip(emoji, 4);
    T.check("clip never leaves a lone high surrogate", !cut.isEmpty() && !Character.isHighSurrogate(cut.charAt(cut.length() - 2)));
    T.check("clip result is never longer than n", cut.length() <= 4);

    // statusLabel, title, shouldNotify
    T.eq("label null", "unknown", RoutineNotice.statusLabel(null));
    T.eq("label started", "in progress", RoutineNotice.statusLabel("started"));
    T.eq("label skipped", "skipped (still running)", RoutineNotice.statusLabel("skipped_overlap"));
    T.eq("label passes an unknown word through", "weird", RoutineNotice.statusLabel("weird"));
    T.eq("title trims the name", "Brief · succeeded", RoutineNotice.title("  Brief ", "succeeded"));
    T.eq("title falls back for a blank name", "Routine · failed", RoutineNotice.title("   ", "failed"));
    T.eq("title falls back for null", "Routine · missed", RoutineNotice.title(null, "missed"));
    T.check("null status never notifies", !RoutineNotice.shouldNotify(true, null));
    T.check("unknown status word never notifies", !RoutineNotice.shouldNotify(true, "queued"));
    T.check("opted out never notifies even when failed", !RoutineNotice.shouldNotify(false, "failed"));

    // body: where it ran, outcome, clipped error, nothing else
    T.eq("success body is only where it ran", "This ran on this phone.", RoutineNotice.body("PHONE", "succeeded", null));
    T.eq("success body ignores blank error", "This ran on your PC.", RoutineNotice.body("PC", "succeeded", "   "));
    T.eq("failed body names the outcome", "This ran on this phone. Outcome: failed. boom", RoutineNotice.body("PHONE", "failed", " boom "));
    T.eq("missed body names the outcome", "This ran on your PC. Outcome: missed.", RoutineNotice.body("PC", "missed", ""));
    StringBuilder longErr = new StringBuilder();
    for (int i = 0; i < 400; i++) longErr.append('x');
    String b = RoutineNotice.body("PHONE", "failed", longErr.toString());
    T.check("error text in a notice is clipped to 180", b.endsWith("…") && b.length() < 230);

    // historyLine
    String h = RoutineNotice.historyLine("PHONE", 0, "failed", "no network");
    T.check("history with no time says so", h.startsWith("unknown time — failed · This ran on this phone."));
    T.check("history appends the error in brackets", h.endsWith("(no network)"));
    T.check("history without error has no brackets", !RoutineNotice.historyLine("PC", 5, "succeeded", "").contains("("));

    // Summary.of
    T.throwsIae("summary of a missing routine is refused", () -> RoutineNotice.of(null, new ArrayList<JSONObject>()));
    JSONObject r = new JSONObject().put("id", 7).put("uid", "u1").put("name", "Brief").put("target", "PHONE")
        .put("schedule", "{\"type\":\"interval\",\"minutes\":30}").put("tz", "UTC").put("overlap", "skip")
        .put("missed", "skip").put("enabled", 1).put("next_run", 5000L);
    List<JSONObject> runs = new ArrayList<>();
    runs.add(run(100, "succeeded", ""));
    runs.add(null);
    runs.add(run(300, "failed", "bad key"));
    runs.add(run(200, "missed", ""));
    runs.add(run(250, "skipped_overlap", ""));
    runs.add(run(150, "unknown", ""));
    runs.add(run(350, "started", ""));
    RoutineNotice.Summary s = RoutineNotice.of(r, runs);
    T.eq("counts succeeded", 1L, s.succeeded);
    T.eq("counts failed", 1L, s.failed);
    T.eq("counts missed", 1L, s.missedCount);
    T.eq("counts skipped", 1L, s.skipped);
    T.eq("counts unknown", 1L, s.unknown);
    T.eq("counts started", 1L, s.started);
    T.eq("last run is the latest scheduled one, whatever the list order", "started", s.lastStatus);
    T.eq("schedule text", "every 30 min", s.scheduleText);
    T.check("phone routine keeps its next run", s.nextRun != null && s.nextRun == 5000L && s.onPhone && s.enabled);
    T.eq("phone summary says where it runs", "Runs on this phone", s.whereItRuns);
    T.eq("ran-on line follows the last run", "This ran on this phone.", s.lastRanOn);

    JSONObject pc = new JSONObject(r.toString()).put("target", "PC");
    RoutineNotice.Summary ps = RoutineNotice.of(pc, new ArrayList<JSONObject>());
    T.check("PC routine never shows a phone next-run time", ps.nextRun == null && !ps.onPhone);
    T.eq("no runs: no last status", null, ps.lastStatus);
    T.eq("no runs: no ran-on line", "", ps.lastRanOn);
    JSONObject nullNext = new JSONObject(r.toString()).put("next_run", JSONObject.NULL);
    T.check("null next_run stays null", RoutineNotice.of(nullNext, null).nextRun == null);
    T.eq("disabled routine reads as disabled", false, RoutineNotice.of(new JSONObject(r.toString()).put("enabled", 0), null).enabled);

    // freshCompletions
    Fakes.MemKV kv = new Fakes.MemKV();
    List<JSONObject> two = Arrays.asList(run(1000, "succeeded", ""), run(2000, "failed", "x"));
    T.eq("first call only records a baseline", 0, RoutineNotice.freshCompletions("u1", "Brief", "PHONE", two, kv).size());
    T.eq("baseline is the newest run", "2000", kv.get(RoutineNotice.seenKey("u1"), ""));
    T.eq("a repeat call finds nothing new", 0, RoutineNotice.freshCompletions("u1", "Brief", "PHONE", two, kv).size());
    List<JSONObject> more = new ArrayList<>(two);
    more.add(run(3000, "succeeded", ""));
    more.add(run(3500, "started", ""));
    more.add(run(4000, "failed", "net"));
    List<Routines.Finished> fresh = RoutineNotice.freshCompletions("u1", "Brief", "PHONE", more, kv);
    T.eq("only finished runs after the baseline notify", 2, fresh.size());
    T.eq("  first is the success", "succeeded", fresh.get(0).status);
    T.eq("  second carries the error", "net", fresh.get(1).error);
    T.eq("baseline moves to the newest run, even an unfinished one", "4000", kv.get(RoutineNotice.seenKey("u1"), ""));
    T.eq("baselines are per routine", "", kv.get(RoutineNotice.seenKey("u2"), ""));
    kv.put(RoutineNotice.seenKey("u3"), "garbage");
    T.eq("a damaged baseline is reset, not trusted", 0, RoutineNotice.freshCompletions("u3", "n", "PHONE", two, kv).size());
    T.eq("  and rewritten", "2000", kv.get(RoutineNotice.seenKey("u3"), ""));
    T.eq("no store means no notices", 0, RoutineNotice.freshCompletions("u1", "n", "PHONE", more, null).size());
    T.eq("seen key for a null uid does not crash", "routines.seen.", RoutineNotice.seenKey(null));

    // fromRunner: seconds become milliseconds, milliseconds are kept
    JSONArray ra = new JSONArray();
    ra.put(new JSONObject().put("scheduled", 1700000000).put("status", "succeeded"));
    ra.put(new JSONObject().put("scheduled", 1700000000123L).put("status", "failed").put("note", "disk full"));
    ra.put(new JSONObject().put("scheduled", 5).put("status", "unknown").put("job_state", "lost"));
    ra.put("not an object");
    List<JSONObject> n = RoutineNotice.fromRunner(ra);
    T.eq("junk entries are skipped", 3, n.size());
    T.eq("seconds are converted", 1700000000000L, n.get(0).getLong("scheduled"));
    T.eq("milliseconds are kept", 1700000000123L, n.get(1).getLong("scheduled"));
    T.eq("note becomes the error", "disk full", n.get(1).getString("error"));
    T.eq("job_state fills a missing note", "job lost", n.get(2).getString("error"));
    T.eq("null array gives an empty list", 0, RoutineNotice.fromRunner(null).size());

    T.done();
  }
}
