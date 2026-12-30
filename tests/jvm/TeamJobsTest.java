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

    // Binding: bot, paired device and run are named from facts the job holds, never guessed.
    Map<Long, String> devices = new HashMap<>();
    devices.put(e.dca, "DroidCommand AI");
    devices.put(e.pc, "My PC");
    T.eq("a completed DroidCommand job names bot, device and nothing invented for the run",
        "Bot: Ada. Device: DroidCommand AI (DroidCommand). Run: none yet.", TeamJobs.binding(jobs.get(proposed), names, devices));
    long withRun = jobs.create("Run me", e.bot, otherChat, msg, "PC", e.pc, "cmd.unit-tests", new JSONObject(), e.bot, 0);
    jobs.ownerApprovesProposal(withRun);
    jobs.markSubmitting(withRun);
    Jobs.Remote rr = new Jobs.Remote();
    rr.id = "run-77";
    rr.state = "running";
    jobs.applyRemote(withRun, rr);
    T.eq("the run id appears only after the backend reported it",
        "Bot: Ada. Device: My PC (the PC runner). Run: run-77.", TeamJobs.binding(jobs.get(withRun), names, devices));
    T.eq("no bot and an unknown device read none",
        "Bot: none. Device: none (the PC runner). Run: none yet.", TeamJobs.binding(u, names, new HashMap<Long, String>()));
    String before = TeamJobs.binding(jobs.get(withRun), names, devices);
    T.eq("reading the binding is repeatable and changes nothing", before, TeamJobs.binding(jobs.get(withRun), names, devices));
    T.eq("reading the binding does not change the job state", Jobs.State.RUNNING, jobs.get(withRun).state);
    // Approval: read from the state; the owner's accept and Run are the only ways forward.
    long ap = jobs.create("Approve me", e.bot, otherChat, msg, "DCA", e.dca, "device.apps.list", new JSONObject(), e.bot, 0);
    T.eq("a proposal has no approval yet", "Your approval: not given. Nothing was sent.", TeamJobs.approval(jobs.get(ap)));
    jobs.ownerApprovesProposal(ap);
    T.eq("an accepted draft was not sent", "Your approval: accepted, but you have not tapped Run. Nothing was sent.", TeamJobs.approval(jobs.get(ap)));
    jobs.markSubmitting(ap);
    T.eq("a sent job says you sent it", "Your approval: you sent it.", TeamJobs.approval(jobs.get(ap)));
    Jobs.Remote ar = new Jobs.Remote();
    ar.id = "dca-1";
    ar.state = "awaiting_approval";
    jobs.applyRemote(ap, ar);
    T.eq("a DroidCommand job in the backend approval step is named", "Your approval: you sent it. Now waiting for your approval in Victorious Browser.", TeamJobs.approval(jobs.get(ap)));
    T.eq("a running PC job says you sent it", "Your approval: you sent it.", TeamJobs.approval(jobs.get(withRun)));
    String aBefore = TeamJobs.approval(jobs.get(withRun));
    T.eq("reading the approval is repeatable", aBefore, TeamJobs.approval(jobs.get(withRun)));
    T.eq("reading the approval changes no state", Jobs.State.RUNNING, jobs.get(withRun).state);
    // Action type: from the tool name only, never args or results.
    T.eq("the action names the tool", "Action: device.apps.list.", TeamJobs.action(jobs.get(proposed)));
    Jobs.Job odd = jobs.get(proposed);
    odd.tool = "";
    T.eq("a blank tool reads none named", "Action: none named.", TeamJobs.action(odd));
    odd.tool = "a\nb  c";
    T.eq("whitespace is collapsed", "Action: a b c.", TeamJobs.action(odd));
    odd.tool = new String(new char[100]).replace((char) 0, (char) 120);
    T.eq("a long tool name is cut", "Action: " + new String(new char[60]).replace((char) 0, (char) 120) + "....", TeamJobs.action(odd));
    odd.tool = null;
    T.eq("a missing tool reads none named", "Action: none named.", TeamJobs.action(odd));
    T.check("TeamScreen shows the action beside each reply's job line", screenHasAction());
    // The team chat shows the binding under each waiting job, from read-only calls.
    String screen = new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get("app/src/main/java/com/victorious/bots/TeamScreen.java")), "UTF-8");
    T.check("TeamScreen shows the binding for each waiting job", screen.contains("TeamJobs.binding(j, names, deviceNames)") && screen.contains("TeamJobs.approval(j)") && screen.contains("TeamJobs.waiting(chatJobs)"));
    T.done();
  }

  private static boolean screenHasAction() throws Exception {
    String s = new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get("app/src/main/java/com/victorious/bots/TeamScreen.java")), "UTF-8");
    return s.contains("TeamJobs.line(j, names) + \" \" + TeamJobs.action(j)");
  }
}
