import com.victorious.bots.*;
import java.util.*;
import org.json.JSONObject;

/**
 * Roadmap "delegated step" item: a late success after cancellation. Once the PC runner reports a job as cancelled
 * (or the job is otherwise final), a later "completed", "failed" or "running" report for it, even one with exit code 0
 * and a result, must not move it, change its result, error or finish time, or resurrect it. Test only; no
 * behaviour change. What a late report may still add (log lines past the last seen number, artifact rows) is not pinned here.
 */
public final class RunnerLateResultAfterCancelTest {
  static Jobs.Remote report(String state, String id, Integer exit, String resultJson, String error) {
    Jobs.Remote r = new Jobs.Remote();
    r.state = state;
    r.id = id;
    r.exitCode = exit;
    r.resultJson = resultJson;
    r.error = error;
    return r;
  }

  static long sentRunning(Jobs jobs, Fakes.Env e, long chat, String remoteId) {
    long id = jobs.create("Job " + remoteId, e.bot, chat, 0, "PC", e.pc, "cmd.unit-tests", new JSONObject(), 0, 0);
    jobs.markSubmitting(id);
    jobs.applyRemote(id, report("running", remoteId, null, "{}", ""));
    return id;
  }

  public static void main(String[] a) throws Exception {
    Fakes.Env e = Fakes.env();
    Jobs jobs = new Jobs(e.db);
    long chat = e.db.insert("INSERT INTO chats(bot,title,created,uid) VALUES(?,?,?,?)", e.bot, "Team", 1L, "late-cancel-1");

    long id = sentRunning(jobs, e, chat, "r-20");
    T.eq("the job is running", Jobs.State.RUNNING, jobs.get(id).state);
    jobs.applyRemote(id, report("cancelled", "r-20", null, "{}", ""));
    Jobs.Job cancelled = jobs.get(id);
    T.eq("the runner's cancelled report cancels it", Jobs.State.CANCELLED, cancelled.state);
    long finished = cancelled.finished;

    // A late success with exit code 0 and a result.
    T.eq("a late completed report changes nothing", false,
        jobs.applyRemote(id, report("completed", "r-20", 0, "{\"answer\":\"late-secret-result\"}", "")));
    Jobs.Job after = jobs.get(id);
    T.eq("still cancelled after a late completed report", Jobs.State.CANCELLED, after.state);
    T.check("the late result is not stored", !String.valueOf(after.result).contains("late-secret-result"));
    T.eq("the result is unchanged", cancelled.result, after.result);
    T.eq("the finish time is unchanged", finished, after.finished);
    T.eq("the error is unchanged", cancelled.error, after.error);

    // A late failure and a late running report do not move it either.
    jobs.applyRemote(id, report("failed", "r-20", 1, "{}", "late-error-text"));
    jobs.applyRemote(id, report("running", "r-20", null, "{}", ""));
    jobs.applyRemote(id, report("queued", "r-20", null, "{}", ""));
    Jobs.Job last = jobs.get(id);
    T.eq("still cancelled after late failed, running and queued reports", Jobs.State.CANCELLED, last.state);
    T.check("the late error text is not stored", !String.valueOf(last.error).contains("late-error-text"));
    T.eq("the finish time is still unchanged", finished, last.finished);

    // The same holds for a job that finished normally: a later contradicting report cannot reopen or rewrite it.
    long done = sentRunning(jobs, e, chat, "r-21");
    jobs.applyRemote(done, report("completed", "r-21", 0, "{\"answer\":\"first\"}", ""));
    Jobs.Job first = jobs.get(done);
    T.eq("the job completed", Jobs.State.COMPLETED, first.state);
    jobs.applyRemote(done, report("failed", "r-21", 1, "{}", "contradiction"));
    jobs.applyRemote(done, report("cancelled", "r-21", null, "{}", ""));
    jobs.applyRemote(done, report("completed", "r-21", 0, "{\"answer\":\"second\"}", ""));
    Jobs.Job still = jobs.get(done);
    T.eq("a completed job stays completed", Jobs.State.COMPLETED, still.state);
    T.eq("its first result is kept", first.result, still.result);
    T.eq("its finish time is kept", first.finished, still.finished);

    // A cancelled job is not counted as waiting, and a late success does not bring it back into a Stop plan.
    TeamJobs.StopPlan plan = TeamJobs.stopPlan(jobs.forChat(chat, 100));
    T.check("neither final job is in the next Stop plan", !plan.askPc.contains(id) && !plan.askPc.contains(done));

    T.done();
  }
}
