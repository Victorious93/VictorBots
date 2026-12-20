import com.victorious.bots.*;
import java.nio.file.*;
import java.util.*;
import org.json.JSONObject;

/** SessionStatus: read-only PC session status per bot (roadmap PR #141). */
public final class SessionStatusTest {
  static long job(Db db, long bot, long profile, String title, String state, String source, long updated) {
    return db.insert("INSERT INTO jobs(uid,request_id,title,bot,backend,profile,tool,state,state_source,created,updated) VALUES(?,?,?,?,'PC',?,'cmd.x',?,?,?,?)",
        Ids.uid(), Ids.uuid(), title, bot == 0 ? null : bot, profile == 0 ? null : profile, state, source, updated, updated);
  }

  static long bot(Db db, String name) {
    return db.insert("INSERT INTO bots(name,description,instructions,avatar,uid) VALUES(?,'','','x',?)", name, Ids.uid());
  }

  static String all(SessionStatus.Card c) {
    return String.join("\n", c.lines()) + "\n" + c.note + "\n" + c.association + "\n" + c.jobTitle + "\n" + c.botName;
  }

  public static void main(String[] a) throws Exception {
    Fakes.Env e = Fakes.env();
    Db db = e.db;
    e.profiles.setDefault(e.pc);

    // Empty / unknown states
    SessionStatus.Card none = SessionStatus.forBot(db, e.profiles, e.bot);
    T.check("bot without PC jobs: no record", !none.hasRecord && !none.cleared);
    T.eq("bot without PC jobs: host unknown", "unknown", none.host);
    T.eq("bot without PC jobs: model unknown", "unknown", none.model);
    T.eq("bot without PC jobs: job state unknown", "unknown", none.jobState);
    T.eq("bot without PC jobs: updated unknown", "unknown", none.updated);
    T.eq("bot without PC jobs: freshness unknown", SessionStatus.Freshness.UNKNOWN, none.freshness);
    T.check("unknown is never shown as idle or active", !all(none).toLowerCase(Locale.ROOT).matches("(?s).*\\b(idle|active)\\b.*"));
    T.check("no jobs note says unknown", none.note.startsWith("Unknown: no PC job"));

    SessionStatus.Card gone = SessionStatus.forBot(db, e.profiles, 99999);
    T.check("missing bot: not exists, no record", !gone.botExists && !gone.hasRecord);
    T.eq("missing bot: state unknown", "unknown", gone.jobState);
    SessionStatus.Card zero = SessionStatus.forBot(db, e.profiles, 0);
    T.check("bot id 0: unknown", !zero.botExists && zero.jobState.equals("unknown"));
    T.eq("no bots list works", 1, SessionStatus.bots(db).size());

    // Reported states
    long t0 = 1_700_000_000_000L;
    String[][] reported = {{"QUEUED", "Queued"}, {"RUNNING", "Running"}, {"AWAITING_APPROVAL", "Awaiting approval"},
        {"COMPLETED", "Completed"}, {"FAILED", "Failed"}, {"CANCELLED", "Cancelled"}};
    for (String[] rs : reported) {
      Fakes.Env f = Fakes.env();
      f.profiles.setDefault(f.pc);
      job(f.db, f.bot, f.pc, "Build", rs[0], "backend", t0);
      SessionStatus.Card c = SessionStatus.forBot(f.db, f.profiles, f.bot);
      T.check("reported " + rs[0] + ": record shown", c.hasRecord);
      T.eq("reported " + rs[0] + ": job state", rs[1] + " (reported by the PC runner)", c.jobState);
      T.eq("reported " + rs[0] + ": stale snapshot", SessionStatus.Freshness.STALE, c.freshness);
      T.check("reported " + rs[0] + ": freshness label says stale", c.freshnessLabel().startsWith("stale snapshot"));
      T.eq("reported " + rs[0] + ": host from the job's PC profile", "192.168.1.20", c.host);
      T.eq("reported " + rs[0] + ": model unknown (not stored)", "unknown", c.model);
      T.eq("reported " + rs[0] + ": updated time kept", t0, c.updatedAt);
      T.check("reported " + rs[0] + ": updated shown", !c.updated.equals("unknown") && c.updated.endsWith("(phone time)"));
      T.eq("reported " + rs[0] + ": title", "Build", c.jobTitle);
    }

    String[][] local = {{"DRAFT", "Draft"}, {"PROPOSED", "Proposed by a bot"}, {"SUBMITTING", "Sent, no answer yet"}, {"UNKNOWN", "Outcome unknown"}, {"CANCELLED", "Cancelled"}};
    for (String[] ls : local) {
      Fakes.Env f = Fakes.env();
      f.profiles.setDefault(f.pc);
      job(f.db, f.bot, f.pc, "Local", ls[0], "local", t0);
      SessionStatus.Card c = SessionStatus.forBot(f.db, f.profiles, f.bot);
      T.eq("local " + ls[0] + ": not reported", ls[1] + " (not reported by the PC runner)", c.jobState);
      T.eq("local " + ls[0] + ": freshness not reported", SessionStatus.Freshness.NOT_REPORTED, c.freshness);
    }
    {
      Fakes.Env f = Fakes.env();
      f.profiles.setDefault(f.pc);
      job(f.db, f.bot, f.pc, "Odd", "RUNNING", "backend", 0);
      SessionStatus.Card c = SessionStatus.forBot(f.db, f.profiles, f.bot);
      T.eq("missing update time is unknown", "unknown", c.updated);
      f.db.update("UPDATE jobs SET state='WEIRD'");
      SessionStatus.Card w = SessionStatus.forBot(f.db, f.profiles, f.bot);
      T.eq("unreadable state is unknown", "unknown", w.jobState);
      T.eq("unreadable state: freshness unknown", SessionStatus.Freshness.UNKNOWN, w.freshness);
    }

    // Latest record wins
    long j1 = job(db, e.bot, e.pc, "Older", "COMPLETED", "backend", t0);
    long j2 = job(db, e.bot, e.pc, "Newer", "RUNNING", "backend", t0 + 5000);
    SessionStatus.Card latest = SessionStatus.forBot(db, e.profiles, e.bot);
    T.eq("latest record by update time", "Newer", latest.jobTitle);
    db.update("UPDATE jobs SET updated=? WHERE id=?", t0 + 9000, j1);
    T.eq("a later update on an older job wins", "Older", SessionStatus.forBot(db, e.profiles, e.bot).jobTitle);
    db.update("UPDATE jobs SET updated=? WHERE id=?", t0 + 5000, j2);

    // Isolation between bots
    long other = bot(db, "Other");
    SessionStatus.Card oc = SessionStatus.forBot(db, e.profiles, other);
    T.check("another bot cannot see this bot's record", !oc.hasRecord && oc.jobTitle.isEmpty());
    job(db, other, e.pc, "Other job", "FAILED", "backend", t0 + 99000);
    T.eq("this bot still sees only its own latest record", "Older", SessionStatus.forBot(db, e.profiles, e.bot).jobTitle);
    T.eq("other bot sees its own record", "Other job", SessionStatus.forBot(db, e.profiles, other).jobTitle);
    long nobot = job(db, 0, e.pc, "Unassigned", "RUNNING", "backend", t0 + 999999);
    T.eq("jobs without a bot belong to no bot", "Older", SessionStatus.forBot(db, e.profiles, e.bot).jobTitle);
    db.update("DELETE FROM jobs WHERE id=?", nobot);

    // Non-PC jobs are not PC sessions
    long third = bot(db, "Third");
    db.insert("INSERT INTO jobs(uid,request_id,title,bot,backend,profile,tool,state,state_source,created,updated) VALUES(?,?,'DCA job',?,'DCA',?,'x','COMPLETED','backend',?,?)",
        Ids.uid(), Ids.uuid(), third, e.dca, t0, t0);
    T.check("a DroidCommand job is not a PC session record", !SessionStatus.forBot(db, e.profiles, third).hasRecord);

    // Deleted bot: its jobs lose the bot (ON DELETE SET NULL) and a reused id sees nothing
    long del = bot(db, "Deleted");
    job(db, del, e.pc, "Deleted bot job", "RUNNING", "backend", t0);
    db.update("DELETE FROM bots WHERE id=?", del);
    long reused = bot(db, "Reused");
    if (reused == del) {
      T.check("a reused bot id does not inherit the deleted bot's record", !SessionStatus.forBot(db, e.profiles, reused).hasRecord);
    } else {
      T.check("deleted bot id is unknown", !SessionStatus.forBot(db, e.profiles, del).botExists);
      T.check("new bot has no record", !SessionStatus.forBot(db, e.profiles, reused).hasRecord);
    }
    T.eq("deleted bot's job lost its bot link", 0L, db.count("SELECT COUNT(*) n FROM jobs WHERE title='Deleted bot job' AND bot IS NOT NULL"));

    // Switched association
    long pc2 = e.profiles.save(0, "Second PC", Policy.Kind.PC, "https://10.0.0.9:8443/v1", "pc2", "", null);
    db.update("UPDATE jobs SET profile=? WHERE bot=?", pc2, e.bot);
    SessionStatus.Card same = SessionStatus.forBot(db, e.profiles, e.bot);
    T.check("jobs on the second PC show while it is the runner profile? runner is first PC", !same.hasRecord && same.cleared);
    T.check("switched note", same.note.contains("switched"));
    T.eq("switched: host cleared", "unknown", same.host);
    T.eq("switched: state cleared", "unknown", same.jobState);
    T.eq("switched: title cleared", "", same.jobTitle);
    db.update("UPDATE jobs SET profile=? WHERE bot=?", e.pc, e.bot);
    T.check("back on the current PC profile: shown again", SessionStatus.forBot(db, e.profiles, e.bot).hasRecord);

    // Job profile deleted (switched/revoked profile)
    db.update("UPDATE jobs SET profile=? WHERE bot=?", 424242, e.bot);
    SessionStatus.Card jpGone = SessionStatus.forBot(db, e.profiles, e.bot);
    T.check("job's PC profile gone: cleared", !jpGone.hasRecord && jpGone.cleared);
    T.check("job's PC profile gone: note", jpGone.note.contains("no longer exists"));
    db.update("UPDATE jobs SET profile=NULL WHERE bot=?", e.bot);
    T.check("job without a profile: cleared", SessionStatus.forBot(db, e.profiles, e.bot).cleared);
    db.update("UPDATE jobs SET profile=? WHERE bot=?", e.cloud, e.bot);
    T.check("job pointing at a non-PC profile: cleared", SessionStatus.forBot(db, e.profiles, e.bot).cleared);
    db.update("UPDATE jobs SET profile=? WHERE bot=?", e.pc, e.bot);

    // Revoked association: no PC profile at all
    db.update("UPDATE profiles SET kind='CLOUD' WHERE kind='PC'");
    SessionStatus.Card revoked = SessionStatus.forBot(db, e.profiles, e.bot);
    T.check("revoked: cleared", !revoked.hasRecord && revoked.cleared);
    T.check("revoked: note", revoked.note.contains("removed"));
    T.eq("revoked: updated unknown", "unknown", revoked.updated);
    db.update("UPDATE profiles SET kind='PC' WHERE id IN (?,?)", e.pc, pc2);
    T.check("PC profile restored: record shown", SessionStatus.forBot(db, e.profiles, e.bot).hasRecord);

    // Privacy / redaction
    long pb = bot(db, "Key sk-abcdefghijklmnopqrstuvwxyz0123 name\u202Eevil");
    job(db, pb, e.pc, "token=supersecretvalue123 job", "RUNNING", "backend", t0);
    SessionStatus.Card pr = SessionStatus.forBot(db, e.profiles, pb);
    T.check("secret in job title is redacted", !pr.jobTitle.contains("supersecretvalue123"));
    T.check("secret in bot name is redacted", !pr.botName.contains("abcdefghijklmnopqrstuvwxyz0123"));
    T.check("bidi override removed from bot name", !pr.botName.contains("\u202E"));
    T.check("no PC token appears on the card", !all(pr).contains("pc-token-5678"));
    T.check("picker names are cleaned too", !SessionStatus.clean("a\u202Db", 60).contains("\u202D"));

    // Read-only: nothing changes, nothing dispatched
    long jobsBefore = db.count("SELECT COUNT(*) n FROM jobs"), usageBefore = db.count("SELECT COUNT(*) n FROM usage");
    String statesBefore = db.rows("SELECT group_concat(state||state_source||updated) s FROM jobs ORDER BY id").get(0).optString("s");
    int kvBefore = e.kv.m.size();
    for (JSONObject b : SessionStatus.bots(db)) SessionStatus.forBot(db, e.profiles, b.optLong("id"));
    T.eq("reading status adds no jobs", jobsBefore, db.count("SELECT COUNT(*) n FROM jobs"));
    T.eq("reading status logs no usage (no request)", usageBefore, db.count("SELECT COUNT(*) n FROM usage"));
    T.eq("reading status changes no job state", statesBefore, db.rows("SELECT group_concat(state||state_source||updated) s FROM jobs ORDER BY id").get(0).optString("s"));
    T.eq("reading status writes no settings", kvBefore, e.kv.m.size());
    T.eq("provider calls made", 0, e.calls.size());

    String src = new String(Files.readAllBytes(Paths.get("app/src/main/java/com/victorious/bots/SessionStatus.java")));
    for (String bad : new String[] {"RunnerClient", "Provider.", "Gateway", "HttpURLConnection", "db.update", "db.insert", "db.exec", ".submit(", "JobMonitor", "DcaBridge"})
      T.check("SessionStatus source has no " + bad, !src.contains(bad));
    String ui = new String(Files.readAllBytes(Paths.get("app/src/main/java/com/victorious/bots/ProvidersScreen.java")));
    int s = ui.indexOf("private void sessionStatusCard("), en = ui.indexOf("void renderUsage(", s);
    String card = ui.substring(s, en);
    T.check("usage screen shows the card", ui.contains("sessionStatusCard(body);"));
    for (String bad : new String[] {"RunnerClient", "monitor", "submit", "Gateway", "INSERT", "UPDATE", "DELETE", "kv.put"})
      T.check("status card UI has no " + bad, !card.contains(bad));
    T.eq("schema stays v13", 13, Migrations.VERSION);

    T.done();
  }
}
