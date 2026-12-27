import com.victorious.bots.*;
import java.util.*;
import org.json.*;

/**
 * Roadmap item "two-bot isolation test with distinct fictional facts and model pins": switching bots, restoring a
 * backup and rolling back a persona must not reveal the other bot's facts. Fictional data only. Test only.
 */
public final class BotIsolationTest {
  static final String FACT_A = "Zorblax prefers lilac notebooks";
  static final String FACT_B = "Quenby collects brass kazoos";
  static final String INSTR_A = "You are Alpha. Codeword: MARIGOLD-ALPHA.";
  static final String INSTR_B = "You are Beta. Codeword: THISTLE-BETA.";
  static final String EX_A = "Alpha sample: the lilac plan is ready.";
  static final String EX_B = "Beta sample: the kazoo shipment arrived.";

  static String S(String s, int n) {
    StringBuilder b = new StringBuilder();
    for (int i = 0; i < n; i++) b.append(s);
    return b.toString();
  }

  static String promptFor(Fakes.Env e, Memory mem, long bot, String input) throws Exception {
    JSONObject b = e.db.one("SELECT * FROM bots WHERE id=?", bot);
    long chat = e.db.insert("INSERT INTO chats(bot,title,created,uid) VALUES(?,?,?,?)", bot, "iso", 1L, Ids.uid());
    JSONObject c = e.db.one("SELECT * FROM chats WHERE id=?", chat);
    PromptBuilder.Built built = new PromptBuilder(e.db, mem).build(b, c, e.profiles.get(e.pc), input, null, "");
    StringBuilder all = new StringBuilder();
    for (Rules.Turn t : built.plan.turns) all.append(t.role).append(": ").append(t.content).append("\n");
    return all.toString();
  }

  static StyleAnalyzer.Result result(String example) throws Exception {
    StyleAnalyzer.Result r = new StyleAnalyzer.Result();
    r.examples.add(example);
    r.count = 1;
    return r;
  }

  public static void main(String[] a) throws Exception {
    Fakes.Env e = Fakes.env();
    Memory mem = new Memory(e.db, e.kv);
    String uidA = S("a", 32), uidB = S("b", 32);
    long botA = e.db.insert("INSERT INTO bots(name,description,instructions,avatar,uid,profile,model,project) VALUES('Alpha','d',?,'x',?,?,'model-alpha','')", INSTR_A, uidA, e.pc);
    long botB = e.db.insert("INSERT INTO bots(name,description,instructions,avatar,uid,profile,model,project) VALUES('Beta','d',?,'x',?,?,'model-beta','')", INSTR_B, uidB, e.cloud);
    mem.add("bot", botA, "", FACT_A, "owner", "active", 0, 0, "");
    mem.add("bot", botB, "", FACT_B, "owner", "active", 0, 0, "");

    // 1. Switching bots: each bot's prompt carries only its own instructions and facts.
    String pa = promptFor(e, mem, botA, "what do you know, zorblax lilac notebooks quenby brass kazoos?");
    String pb = promptFor(e, mem, botB, "what do you know, zorblax lilac notebooks quenby brass kazoos?");
    T.check("bot A prompt has A's instructions and fact", pa.contains("MARIGOLD-ALPHA") && pa.contains(FACT_A));
    T.check("bot B prompt has B's instructions and fact", pb.contains("THISTLE-BETA") && pb.contains(FACT_B));
    T.check("bot A prompt never shows B's instructions or fact", !pa.contains("THISTLE-BETA") && !pa.contains(FACT_B));
    T.check("bot B prompt never shows A's instructions or fact", !pb.contains("MARIGOLD-ALPHA") && !pb.contains(FACT_A));
    String again = promptFor(e, mem, botA, "second look, any kazoos?");
    T.check("switching back to A after B still shows no B fact", !again.contains(FACT_B) && again.contains(FACT_A));

    // 2. Model pins stay with their own bot.
    T.eq("bot A pin", "model-alpha", e.db.one("SELECT model FROM bots WHERE id=?", botA).optString("model"));
    T.eq("bot B pin", "model-beta", e.db.one("SELECT model FROM bots WHERE id=?", botB).optString("model"));

    // 3. Persona rollback on A leaves B's persona alone and shows nothing of B's.
    StyleProfiles sp = new StyleProfiles(e.db);
    long spA = sp.create("Alpha voice", "global", new ArrayList<String>(), uidA);
    long spB = sp.create("Beta voice", "global", new ArrayList<String>(), uidB);
    int a1 = sp.addVersion(spA, result(EX_A), new ArrayList<String>(), "first");
    sp.addVersion(spB, result(EX_B), new ArrayList<String>(), "first");
    sp.addVersion(spA, result("Alpha later sample: a newer lilac line."), new ArrayList<String>(), "second");
    String bBefore = sp.version(spB, 1).toString();
    int restored = sp.rollbackTo(spA, a1);
    T.eq("A rollback creates a new version", 3, restored);
    T.check("A's restored version holds A's example", sp.version(spA, restored).toString().contains("lilac plan"));
    T.check("A's profile never mentions B's example after rollback", !sp.get(spA).toString().contains("kazoo") && !sp.versions(spA).toString().contains("kazoo") && !sp.version(spA, restored).toString().contains("kazoo"));
    T.eq("B's version is unchanged by A's rollback", bBefore, sp.version(spB, 1).toString());
    T.eq("B's current version is unchanged", 1, sp.get(spB).optInt("current_version"));
    T.throwsIae("A cannot roll back to a version only B has", () -> sp.rollbackTo(spA, 99));

    // 4. Backup restore into a fresh install keeps every fact with its own bot.
    String json = Backup.export(e.db).toString();
    JdbcDb fresh = BackupTest.fresh();
    Backup.Preview p = Backup.apply(fresh, json, Backup.OnConflict.SKIP);
    T.check("restore applies", p.ok());
    long rA = fresh.one("SELECT id FROM bots WHERE uid=?", uidA).optLong("id");
    long rB = fresh.one("SELECT id FROM bots WHERE uid=?", uidB).optLong("id");
    T.eq("restored bot A keeps its instructions", INSTR_A, fresh.one("SELECT instructions FROM bots WHERE id=?", rA).optString("instructions"));
    T.eq("restored bot B keeps its instructions", INSTR_B, fresh.one("SELECT instructions FROM bots WHERE id=?", rB).optString("instructions"));
    StringBuilder memA = new StringBuilder(), memB = new StringBuilder();
    for (JSONObject m : fresh.rows("SELECT body FROM memories WHERE bot=?", rA)) memA.append(m.optString("body")).append('|');
    for (JSONObject m : fresh.rows("SELECT body FROM memories WHERE bot=?", rB)) memB.append(m.optString("body")).append('|');
    T.check("restored memories of A hold only A's fact", memA.toString().contains(FACT_A) && !memA.toString().contains(FACT_B));
    T.check("restored memories of B hold only B's fact", memB.toString().contains(FACT_B) && !memB.toString().contains(FACT_A));
    Memory rmem = new Memory(fresh, new Fakes.MemKV());
    boolean leak = false;
    for (Memory.Item i : rmem.retrieve(rA, "", "kazoos notebooks", 500, 3.0)) if (i.body.contains("kazoo")) leak = true;
    T.eq("restored bot A retrieval never returns B's fact", false, leak);
    T.done();
  }
}
