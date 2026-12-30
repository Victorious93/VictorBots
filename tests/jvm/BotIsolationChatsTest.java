import com.victorious.bots.*;
import java.util.*;
import org.json.*;

/**
 * Roadmap item "two-bot isolation test": chat history and attached file text of one bot's chat must not reach another
 * bot's prompt, or another chat of the same bot. Fictional data only. Test only (no source change).
 */
public final class BotIsolationChatsTest {
  static final String HIST_A = "Alpha chat history: the lilac plan moves to Tuesday.";
  static final String REPLY_A = "Alpha reply: noted, lilac Tuesday.";
  static final String FILE_A = "ALPHA-ATTACHMENT-TEXT lilac inventory";
  static final String HIST_B = "Beta chat history: the kazoo shipment is late.";

  static String S(String s, int n) {
    StringBuilder b = new StringBuilder();
    for (int i = 0; i < n; i++) b.append(s);
    return b.toString();
  }

  static long chat(Fakes.Env e, long bot, String title) throws Exception {
    return e.db.insert("INSERT INTO chats(bot,title,created,uid) VALUES(?,?,?,?)", bot, title, 1L, Ids.uid());
  }

  static long msg(Fakes.Env e, long chat, String role, String body, String status) throws Exception {
    return e.db.insert("INSERT INTO messages(chat,role,body,status,created,author,kind) VALUES(?,?,?,?,?,0,'text')", chat, role, body, status, 1L);
  }

  static String promptFor(Fakes.Env e, Memory mem, long bot, long chat, String input) throws Exception {
    JSONObject b = e.db.one("SELECT * FROM bots WHERE id=?", bot);
    JSONObject c = e.db.one("SELECT * FROM chats WHERE id=?", chat);
    PromptBuilder.Built built = new PromptBuilder(e.db, mem).build(b, c, e.profiles.get(e.pc), input, null, "");
    StringBuilder all = new StringBuilder();
    for (Rules.Turn t : built.plan.turns) all.append(t.role).append(": ").append(t.content).append("\n");
    return all.toString();
  }

  public static void main(String[] a) throws Exception {
    Fakes.Env e = Fakes.env();
    Memory mem = new Memory(e.db, e.kv);
    long botA = e.db.insert("INSERT INTO bots(name,description,instructions,avatar,uid,profile,model,project) VALUES('Alpha','d','You are Alpha.','x',?,?,'model-alpha','')", S("a", 32), e.pc);
    long botB = e.db.insert("INSERT INTO bots(name,description,instructions,avatar,uid,profile,model,project) VALUES('Beta','d','You are Beta.','x',?,?,'model-beta','')", S("b", 32), e.cloud);

    long chatA1 = chat(e, botA, "alpha one"), chatA2 = chat(e, botA, "alpha two"), chatB1 = chat(e, botB, "beta one");
    long mA = msg(e, chatA1, "user", HIST_A, "done");
    e.db.insert("INSERT INTO attachments(message,name,mime,size,sha256,kind,body,truncated) VALUES(?,?,?,?,?,?,?,?)", mA, "inv.txt", "text/plain", 30L, "s", "text", FILE_A, 0);
    msg(e, chatA1, "assistant", REPLY_A, "done");
    msg(e, chatB1, "user", HIST_B, "done");

    String pa1 = promptFor(e, mem, botA, chatA1, "continue");
    T.check("A's own chat carries A's history, reply and attached file text", pa1.contains(HIST_A) && pa1.contains(REPLY_A) && pa1.contains(FILE_A));
    T.check("A's own chat carries nothing from B's chat", !pa1.contains(HIST_B) && !pa1.contains("kazoo"));

    String pb1 = promptFor(e, mem, botB, chatB1, "continue");
    T.check("B's chat carries B's history", pb1.contains(HIST_B));
    T.check("B's chat carries none of A's history, reply or attached file text", !pb1.contains(HIST_A) && !pb1.contains(REPLY_A) && !pb1.contains(FILE_A) && !pb1.contains("lilac"));

    String pa2 = promptFor(e, mem, botA, chatA2, "start over");
    T.check("a second chat of the same bot starts empty: no history from A's first chat", !pa2.contains(HIST_A) && !pa2.contains(REPLY_A) && !pa2.contains(FILE_A));
    T.check("a second chat of the same bot has none of B's history either", !pa2.contains(HIST_B));

    // A bot asked about another bot's chat by name still gets nothing from it: the wrong chat row is never read for it.
    String pa1again = promptFor(e, mem, botA, chatA1, "what did Beta say about the kazoo shipment?");
    T.check("asking A about B's chat does not bring B's history in", !pa1again.contains(HIST_B));

    // A message that never finished is not history for any chat.
    msg(e, chatB1, "user", "Beta pending text PENDING-MARKER", "pending");
    msg(e, chatB1, "assistant", "Beta failed text ERROR-MARKER", "error");
    String pb2 = promptFor(e, mem, botB, chatB1, "continue");
    T.check("unfinished or failed messages are not replayed as history", !pb2.contains("PENDING-MARKER") && !pb2.contains("ERROR-MARKER"));
    T.check("finished history is still there afterwards", pb2.contains(HIST_B));
    T.done();
  }
}
