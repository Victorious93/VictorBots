import com.victorious.bots.*;
import java.util.*;
import org.json.*;

/**
 * Roadmap "two-bot isolation test": the scopes BotIsolationTest does not reach. Two bots in different projects,
 * each with a bot memory, a project memory, a suggested memory and a dismissed memory (all fictional). A bot's
 * retrieval, its review lists and its built prompt hold only what that bot may see: its own active bot memory and its
 * own project's active memory. Suggested and dismissed memories never reach a prompt. A third bot in the same project
 * shares the project memory by design (and only when the owner turns project sharing on; it is off by default) but not
 * the first bot's own memory. Behaviour pin only; no source change.
 */
public final class BotIsolationScopesTest {
  static final String BOT_A = "Zorblax prefers lilac notebooks";
  static final String PROJ_A = "Orchard crates ship on Tuesdays";
  static final String SUGG_A = "Zorblax maybe likes teal staplers";
  static final String DISM_A = "Zorblax once wanted a pet walrus";
  static final String BOT_B = "Quenby collects brass kazoos";
  static final String PROJ_B = "Harbor lanterns are lit at dusk";

  static String promptFor(Fakes.Env e, Memory mem, long bot, String project, String input) throws Exception {
    JSONObject b = e.db.one("SELECT * FROM bots WHERE id=?", bot);
    long chat = e.db.insert("INSERT INTO chats(bot,title,created,uid) VALUES(?,?,?,?)", bot, "iso", 1L, Ids.uid());
    JSONObject c = e.db.one("SELECT * FROM chats WHERE id=?", chat);
    PromptBuilder.Built built = new PromptBuilder(e.db, mem).build(b, c, e.profiles.get(e.pc), input, null, "");
    StringBuilder all = new StringBuilder();
    for (Rules.Turn t : built.plan.turns) all.append(t.role).append(": ").append(t.content).append("\n");
    return all.toString();
  }

  static String bodies(List<Memory.Item> items) {
    StringBuilder s = new StringBuilder();
    for (Memory.Item i : items) s.append(i.body).append("\n");
    return s.toString();
  }

  static long bot(Fakes.Env e, String name, String uid, String project, long profile) {
    return e.db.insert("INSERT INTO bots(name,description,instructions,avatar,uid,profile,model,project) VALUES(?,'d','Be brief.','x',?,?,'m',?)", name, uid, profile, project);
  }

  public static void main(String[] args) throws Exception {
    Fakes.Env e = Fakes.env();
    Memory mem = new Memory(e.db, e.kv);
    long a = bot(e, "Alpha", "a".repeat(32), "orchard", e.pc);
    long b = bot(e, "Beta", "b".repeat(32), "harbor", e.cloud);
    long c = bot(e, "Gamma", "c".repeat(32), "orchard", e.pc);
    mem.add("bot", a, "", BOT_A, "owner", "active", 0, 0, "");
    mem.add("project", 0, "orchard", PROJ_A, "owner", "active", 0, 0, "");
    long sugg = mem.add("bot", a, "", SUGG_A, "model", "suggested", 0, 0, "");
    long dism = mem.add("bot", a, "", DISM_A, "owner", "active", 0, 0, "");
    mem.setStatus(dism, "dismissed");
    mem.add("bot", b, "", BOT_B, "owner", "active", 0, 0, "");
    mem.add("project", 0, "harbor", PROJ_B, "owner", "active", 0, 0, "");
    String q = "lilac notebooks kazoos orchard crates harbor lanterns staplers walrus";

    // Project sharing is off by default: no project memory reaches any prompt, only each bot's own active memory.
    T.eq("project memory sharing is off by default", false, mem.sharingOn());
    String offA = bodies(mem.retrieve(a, "orchard", q, 2000, 3.0));
    T.check("sharing off: A retrieval holds its own bot memory only", offA.contains(BOT_A) && !offA.contains(PROJ_A));
    String offB = bodies(mem.retrieve(b, "harbor", q, 2000, 3.0));
    T.check("sharing off: B retrieval holds its own bot memory only", offB.contains(BOT_B) && !offB.contains(PROJ_B));
    T.check("sharing off: nothing of A reaches B", !offB.contains(BOT_A) && !offB.contains(PROJ_A));

    e.kv.put(Memory.SHARE_KEY, "1");
    T.eq("project memory sharing is now on", true, mem.sharingOn());
    String ra = bodies(mem.retrieve(a, "orchard", q, 2000, 3.0));
    T.check("A retrieval holds its bot and project memory", ra.contains(BOT_A) && ra.contains(PROJ_A));
    T.check("A retrieval never holds B's bot or project memory", !ra.contains(BOT_B) && !ra.contains(PROJ_B));
    T.check("A retrieval skips its suggested and dismissed memories", !ra.contains(SUGG_A) && !ra.contains(DISM_A));

    String rb = bodies(mem.retrieve(b, "harbor", q, 2000, 3.0));
    T.check("B retrieval holds its bot and project memory", rb.contains(BOT_B) && rb.contains(PROJ_B));
    T.check("B retrieval never holds anything of A's", !rb.contains(BOT_A) && !rb.contains(PROJ_A) && !rb.contains(SUGG_A) && !rb.contains(DISM_A));

    String rc = bodies(mem.retrieve(c, "orchard", q, 2000, 3.0));
    T.check("C shares the orchard project memory by design", rc.contains(PROJ_A));
    T.check("C does not see A's own bot memory", !rc.contains(BOT_A) && !rc.contains(SUGG_A) && !rc.contains(DISM_A));
    T.check("C does not see harbor", !rc.contains(BOT_B) && !rc.contains(PROJ_B));

    String la = bodies(mem.list(a, "orchard", "active", null)) + bodies(mem.list(a, "orchard", "suggested", null)) + bodies(mem.list(a, "orchard", "dismissed", null));
    T.check("A's review lists hold none of B's memory", !la.contains(BOT_B) && !la.contains(PROJ_B));
    String lb = bodies(mem.list(b, "harbor", "active", null)) + bodies(mem.list(b, "harbor", "suggested", null)) + bodies(mem.list(b, "harbor", "dismissed", null));
    T.check("B's review lists hold none of A's memory", !lb.contains(BOT_A) && !lb.contains(PROJ_A) && !lb.contains(SUGG_A) && !lb.contains(DISM_A));
    T.eq("searching B's list for A's words finds nothing", 0, mem.list(b, "harbor", "active", "lilac notebooks walrus staplers").size());
    T.eq("C's orchard search finds only the project memory", 1, mem.list(c, "orchard", "active", "crates").size());

    String pa = promptFor(e, mem, a, "orchard", "lilac notebooks orchard crates kazoos harbor lanterns");
    T.check("A's built prompt has A's active memory", pa.contains(BOT_A) && pa.contains(PROJ_A));
    T.check("A's built prompt has no B memory, suggested or dismissed memory", !pa.contains(BOT_B) && !pa.contains(PROJ_B) && !pa.contains(SUGG_A) && !pa.contains(DISM_A));
    String pb = promptFor(e, mem, b, "harbor", "lilac notebooks orchard crates kazoos harbor lanterns staplers walrus");
    T.check("B's built prompt has B's memory only", pb.contains(BOT_B) && pb.contains(PROJ_B) && !pb.contains(BOT_A) && !pb.contains(PROJ_A) && !pb.contains(SUGG_A) && !pb.contains(DISM_A));
    T.done();
  }
}
