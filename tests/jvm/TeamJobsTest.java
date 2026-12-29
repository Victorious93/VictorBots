import com.victorious.bots.*;
import java.util.*;
import org.json.JSONObject;

/**
 * Roadmap "DroidCommand action results for teams": a team chat names the bot behind each job, says what proves its
 * state, and lists only sent jobs as waiting. Only a backend report confirms a job; a local cancel or an unanswered
 * send never reads as done.
 */
public final class TeamJobsTest {
  public static void main(String[] a) throws Exception {
    Fakes.Env e = Fakes.env();
    Jobs jobs = new Jobs(e.db);
    long chat = e.db.insert("INSERT INTO chats(bot,title,created,uid) VALUES(?,?,?,?)", e.bot, "Team", 1L, "team-jobs-1");
    long msg = e.db.insert("INSERT INTO messages(chat,role,body,status,created,author) VALUES(?,?,?,?,?,?)", chat, "assistant", "x", "done", 1L, e.bot);
    Map<Long, String> names = new HashMap<>();
    names.put(e.bot, "Ada");

    long proposed = jobs.create("List apps", e.bot, chat, msg, "DCA", e.dca, "device.apps.list", new JSONObject(), e.bot, 0);
    Jobs.Job p = jobs.get(proposed);
    T.eq("the proposing bot is kept on the job", e.bot, p.bot);
    T.eq("the source message is kept", msg, p.sourceMsg);
    T.eq("a proposal is not sent", "Ada's job “List apps”: Proposed by a bot. Not sent. Only you can approve it.", TeamJobs.line(p, names));
    T.check("a proposal is not waiting", TeamJobs.waiting(jobs.forChat(chat, 10)).isEmpty());

    jobs.ownerApprovesProposal(proposed);
    jobs.markSubmitting(proposed);
    Jobs.Job sent = jobs.get(proposed);
    T.check("a sent job with no answer is not confirmed", TeamJobs.evidence(sent).contains("not confirmed"));
    T.eq("a sent job is waiting", 1, TeamJobs.waiting(jobs.forChat(chat, 10)).size());

    Jobs.Remote running = new Jobs.Remote();
    running.state = "running";
    jobs.applyRemote(proposed, running);
    T.eq("running names DroidCommand as the source", "In progress, as reported by DroidCommand.", TeamJobs.evidence(jobs.get(proposed)));

    Jobs.Remote done = new Jobs.Remote();
    done.state = "completed";
    done.seq = 2;
    jobs.applyRemote(proposed, done);
    Jobs.Job completed = jobs.get(proposed);
    T.eq("completed only when the backend says so", Jobs.State.COMPLETED, completed.state);
    T.eq("completed is confirmed by DroidCommand", "Confirmed by DroidCommand.", TeamJobs.evidence(completed));
    T.check("a completed job is no longer waiting", TeamJobs.waiting(jobs.forChat(chat, 10)).isEmpty());

    long dismissed = jobs.create("Other", e.bot, chat, msg, "PC", e.pc, "cmd.unit-tests", new JSONObject(), e.bot, 0);
    jobs.cancelLocalDraft(dismissed);
    T.check("a local cancel never claims a backend report", TeamJobs.evidence(jobs.get(dismissed)).startsWith("Cancelled here"));

    long unknown = jobs.create("Third", 0, chat, msg, "PC", e.pc, "cmd.unit-tests", new JSONObject(), 0, 0);
    jobs.markSubmitting(unknown);
    jobs.markUnknown(unknown, "timeout");
    Jobs.Job u = jobs.get(unknown);
    T.check("an unknown outcome is never done and was not repeated", TeamJobs.evidence(u).contains("not repeated"));
    T.check("a job with no bot is still labelled", TeamJobs.line(u, names).startsWith("A bot's job “Third”"));
    T.eq("an unknown outcome is still waiting", 1, TeamJobs.waiting(jobs.forChat(chat, 10)).size());

    List<Jobs.Job> forMsg = TeamJobs.fromMessage(jobs.forChat(chat, 10), msg);
    T.eq("all three jobs belong to the message, oldest first", Arrays.asList(proposed, dismissed, unknown), Arrays.asList(forMsg.get(0).id, forMsg.get(1).id, forMsg.get(2).id));
    T.check("message id 0 matches nothing", TeamJobs.fromMessage(jobs.forChat(chat, 10), 0).isEmpty());

    long otherChat = e.db.insert("INSERT INTO chats(bot,title,created,uid) VALUES(?,?,?,?)", e.bot, "Other", 1L, "team-jobs-2");
    T.check("another chat's jobs stay out", jobs.forChat(otherChat, 10).isEmpty());
    T.done();
  }
}
