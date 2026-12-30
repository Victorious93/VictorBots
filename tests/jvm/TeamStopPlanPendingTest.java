import com.victorious.bots.*;
import java.util.*;
import org.json.JSONObject;

/**
 * Team chat Stop, edge cases left after TeamStopPlanTest. A stop request is only a request: planning it changes no
 * job, the job keeps its reported state until the PC runner says "cancelled", and once it does the job leaves the plan.
 * A job whose outcome is unknown is never cancelled (it may have run) and a queued or just-sent DroidCommand job has no
 * cancel path, so both are named as left running. Nothing is resent.
 */
public final class TeamStopPlanPendingTest {
  static long sent(Jobs jobs, Fakes.Env e, long chat, String backend, long profile, String remoteState, String remoteId) {
    long id = jobs.create("Job " + backend + " " + remoteState, e.bot, chat, 0, backend, profile, "cmd.unit-tests", new JSONObject(), 0, 0);
    jobs.markSubmitting(id);
    if (remoteState != null) {
      Jobs.Remote r = new Jobs.Remote();
      r.state = remoteState;
      r.id = remoteId;
      jobs.applyRemote(id, r);
    }
    return id;
  }

  static List<Long> ids(List<Jobs.Job> js) {
    List<Long> out = new ArrayList<>();
    for (Jobs.Job j : js) out.add(j.id);
    return out;
  }

  public static void main(String[] a) throws Exception {
    Fakes.Env e = Fakes.env();
    Jobs jobs = new Jobs(e.db);
    long chat = e.db.insert("INSERT INTO chats(bot,title,created,uid) VALUES(?,?,?,?)", e.bot, "Team", 1L, "stop-pending-1");

    long pcRunning = sent(jobs, e, chat, "PC", e.pc, "running", "r-10");
    long pcUnknown = sent(jobs, e, chat, "PC", e.pc, "running", "r-11");
    jobs.markUnknown(pcUnknown, "connection dropped");
    long dcaQueued = sent(jobs, e, chat, "DCA", e.dca, "queued", "");
    long dcaSending = sent(jobs, e, chat, "DCA", e.dca, null, "");

    T.eq("the unknown-outcome job is in the unknown state", Jobs.State.UNKNOWN, jobs.get(pcUnknown).state);

    TeamJobs.StopPlan p = TeamJobs.stopPlan(jobs.forChat(chat, 100));
    T.eq("only the running PC job is sent a cancel request", Arrays.asList(pcRunning), ids(p.askPc));
    T.check("nothing is cancelled here", p.cancelHere.isEmpty());
    T.eq("an unknown PC job, a queued DroidCommand job and a just-sent DroidCommand job are left running",
        new HashSet<>(Arrays.asList(pcUnknown, dcaQueued, dcaSending)), new HashSet<>(ids(p.cannot)));

    // Planning a stop changes nothing, and asking again gives the same plan: the request stays pending.
    T.eq("planning does not change a running job", Jobs.State.RUNNING, jobs.get(pcRunning).state);
    T.eq("planning does not change an unknown job", Jobs.State.UNKNOWN, jobs.get(pcUnknown).state);
    TeamJobs.StopPlan again = TeamJobs.stopPlan(jobs.forChat(chat, 100));
    T.eq("a second Stop plans the same cancel request", ids(p.askPc), ids(again.askPc));
    T.eq("a second Stop names the same jobs as left running", new HashSet<>(ids(p.cannot)), new HashSet<>(ids(again.cannot)));

    // A runner report of "running" after the request is not an acknowledgement: the job stays pending.
    Jobs.Remote still = new Jobs.Remote();
    still.state = "running";
    still.id = "r-10";
    jobs.applyRemote(pcRunning, still);
    T.eq("a job the runner still reports as running is still cancellable on the next Stop", Arrays.asList(pcRunning), ids(TeamJobs.stopPlan(jobs.forChat(chat, 100)).askPc));

    // Only the runner's own "cancelled" report ends it, and then it leaves the plan.
    Jobs.Remote acked = new Jobs.Remote();
    acked.state = "cancelled";
    acked.id = "r-10";
    jobs.applyRemote(pcRunning, acked);
    T.eq("the runner's cancelled report moves the job to Cancelled", Jobs.State.CANCELLED, jobs.get(pcRunning).state);
    T.check("a cancelled job is no longer waiting", !ids(TeamJobs.waiting(jobs.forChat(chat, 100))).contains(pcRunning));
    T.check("a cancelled job is not in the next plan", TeamJobs.stopPlan(jobs.forChat(chat, 100)).askPc.isEmpty());
    T.check("the summary no longer mentions the PC after it acknowledged", !TeamJobs.stopPlan(jobs.forChat(chat, 100)).summary().contains("on your PC"));
    T.eq("the unknown job was not cancelled or resent by any of this", Jobs.State.UNKNOWN, jobs.get(pcUnknown).state);
    T.done();
  }
}
