import com.victorious.bots.*;
import java.util.*;
import org.json.JSONObject;

/**
 * Team chat Stop: which sent jobs it may ask to cancel. Only the PC runner's cancel request and a local cancel of a
 * DroidCommand job still waiting for browser approval are used. A running DroidCommand job and a job with no answer
 * yet are left running and named, and drafts, proposals and finished jobs are never touched.
 */
public final class TeamStopPlanTest {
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
    long chat = e.db.insert("INSERT INTO chats(bot,title,created,uid) VALUES(?,?,?,?)", e.bot, "Team", 1L, "stop-plan-1");

    long pcRunning = sent(jobs, e, chat, "PC", e.pc, "running", "r-1");
    long pcQueued = sent(jobs, e, chat, "PC", e.pc, "queued", "r-2");
    long pcNoId = sent(jobs, e, chat, "PC", e.pc, "running", "");
    long dcaWaiting = sent(jobs, e, chat, "DCA", e.dca, "awaiting_approval", "");
    long dcaRunning = sent(jobs, e, chat, "DCA", e.dca, "running", "");
    long noAnswer = sent(jobs, e, chat, "PC", e.pc, null, "");
    long done = sent(jobs, e, chat, "PC", e.pc, "completed", "r-3");
    long draft = jobs.create("Draft", e.bot, chat, 0, "PC", e.pc, "cmd.unit-tests", new JSONObject(), 0, 0);
    long proposal = jobs.create("Proposal", e.bot, chat, 0, "DCA", e.dca, "device.apps.list", new JSONObject(), e.bot, 0);

    TeamJobs.StopPlan p = TeamJobs.stopPlan(jobs.forChat(chat, 100));
    T.eq("the PC runner is asked to cancel its running and queued jobs", Arrays.asList(pcRunning, pcQueued), ids(p.askPc));
    T.eq("a DroidCommand job waiting for browser approval is cancelled here", Arrays.asList(dcaWaiting), ids(p.cancelHere));
    T.eq("a PC job with no runner id, a running DroidCommand job and an unanswered send are left running", Arrays.asList(pcNoId, dcaRunning, noAnswer), ids(p.cannot));
    List<Long> all = new ArrayList<>(ids(p.askPc));
    all.addAll(ids(p.cancelHere));
    all.addAll(ids(p.cannot));
    T.check("finished jobs, drafts and proposals are never in the plan", !all.contains(done) && !all.contains(draft) && !all.contains(proposal));
    String s = p.summary();
    T.check("summary says the PC is asked, not that jobs are cancelled", s.contains("2 jobs on your PC: VictorBots asks the PC runner to cancel them") && s.contains("only when the runner reports it"));
    T.check("summary names what keeps going", s.contains("3 jobs can't be cancelled from here"));

    for (Jobs.Job j : p.cancelHere) jobs.cancelAwaitingApproval(j.id, "Stop");
    T.eq("the browser-approval job is cancelled locally", Jobs.State.CANCELLED, jobs.get(dcaWaiting).state);
    T.eq("a PC job keeps its reported state until the runner answers", Jobs.State.RUNNING, jobs.get(pcRunning).state);

    long otherChat = e.db.insert("INSERT INTO chats(bot,title,created,uid) VALUES(?,?,?,?)", e.bot, "Other", 1L, "stop-plan-2");
    T.check("a chat with no sent jobs has an empty plan", TeamJobs.stopPlan(jobs.forChat(otherChat, 100)).isEmpty());
    T.done();
  }
}
