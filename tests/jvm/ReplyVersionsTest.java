import com.victorious.bots.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import org.json.*;

/**
 * Victorious Framework: switching between kept versions of the last reply (Regenerate and Edit & resend keep the
 * replaced messages). Pure tail logic, then the real switch over SQLite with the chat-search index. Never run on a
 * device.
 */
public final class ReplyVersionsTest {
  static long next = 1;

  static ChatHistory.Msg m(String role, String status) {
    return new ChatHistory.Msg(next++, role, status, "text", "");
  }

  static List<ChatHistory.Msg> list(ChatHistory.Msg... ms) {
    return new ArrayList<>(Arrays.asList(ms));
  }

  static String R = ChatHistory.REPLACED;

  static List<Long> ids(ChatHistory.Msg... ms) {
    List<Long> l = new ArrayList<>();
    for (ChatHistory.Msg x : ms) l.add(x.id);
    return l;
  }

  public static void main(String[] args) throws Exception {
    // ---- pure logic
    ChatHistory.Msg u1 = m("user", "done"), a1 = m("assistant", "done");
    ChatHistory.Msg u2old = m("user", R), a2old = m("assistant", R);
    ChatHistory.Msg u2 = m("user", "done"), a2 = m("assistant", "done");
    ChatHistory.Versions v = ChatHistory.versions(list(u1, a1, u2old, a2old, u2, a2));
    T.check("a regenerated reply has two versions", v != null && v.count() == 2);
    T.eq("the earlier version is first", ids(u2old, a2old), v.groups.get(0));
    T.eq("the current version is the newest", 1, v.current);
    T.eq("label", "Reply 2 of 2", v.label());
    T.eq("no versions without a replaced one", null, ChatHistory.versions(list(u1, a1, u2, a2)));
    T.eq("no versions on an empty chat", null, ChatHistory.versions(list()));
    T.eq("no versions while a request is pending", null, ChatHistory.versions(list(u1, a1, u2old, a2old, u2, m("system", "pending"))));
    T.eq("no versions when the last message has no reply", null, ChatHistory.versions(list(u1, a1, u2old, a2old, m("user", "done"))));

    // replaced messages of an older turn belong to that turn, not the tail
    ChatHistory.Msg u3 = m("user", "done"), a3 = m("assistant", "done");
    T.eq("older replaced versions do not count once the chat moved on", null, ChatHistory.versions(list(u1, a1, u2old, a2old, u2, a2, u3, a3)));

    // three versions, a failed one left out, several replies in one version
    ChatHistory.Msg uf = m("user", R), ef = m("system", R);
    ChatHistory.Msg ub = m("user", R), ab1 = m("assistant", R), ab2 = m("assistant", R);
    ChatHistory.Msg uc = m("user", "done"), ac = m("assistant", "done");
    v = ChatHistory.versions(list(u1, a1, u2old, a2old, uf, ef, ub, ab1, ab2, uc, ac));
    T.eq("a failed version is left out", 3, v.count());
    T.eq("a version can hold several replies", ids(ub, ab1, ab2), v.groups.get(1));
    T.eq("current is last", "Reply 3 of 3", v.label());
    ChatHistory.Msg un = m("user", R);
    ChatHistory.Msg note = new ChatHistory.Msg(next++, "assistant", R, "notice", "");
    T.eq("a version holding a notice is left out", null, ChatHistory.versions(list(u1, a1, un, note, uc, ac)));
    T.eq("a lone replaced user message is left out", null, ChatHistory.versions(list(u1, a1, m("user", R), uc, ac)));
    T.eq("the first exchange of a chat can have versions", 2, ChatHistory.versions(list(m("user", R), m("assistant", R), uc, ac)).count());
    ChatHistory.Msg ue = m("user", "done"), err = m("system", "error");
    T.eq("a failure notice now shown can be swapped for a kept reply", 2, ChatHistory.versions(list(u1, a1, u2old, a2old, ue, err)).count());

    // after switching back, the newer version sits after the shown one
    v = ChatHistory.versions(list(u1, a1, re(u2old, "done"), re(a2old, "done"), re(u2, R), re(a2, R)));
    T.check("an earlier version shown: the later one is still offered", v != null && v.current == 0 && v.count() == 2 && v.groups.get(1).equals(ids(u2, a2)));

    // ---- the real switch over SQLite
    Fakes.Env e = Fakes.env();
    long chat = e.db.insert("INSERT INTO chats(bot,title,created) VALUES(?,?,?)", e.bot, "t", 1);
    long q1 = msg(e, chat, "user", "done", "hello");
    long r1 = msg(e, chat, "assistant", "done", "first answer apple");
    long q2a = msg(e, chat, "user", R, "tell me a fruit");
    long r2a = msg(e, chat, "assistant", R, "banana is the old answer");
    long q2b = msg(e, chat, "user", "done", "tell me a fruit");
    long r2b = msg(e, chat, "assistant", "done", "cherry is the new answer");
    e.db.exec("INSERT INTO messages_fts(docid,body) SELECT id,body FROM messages WHERE status='done' AND id NOT IN (SELECT docid FROM messages_fts)");
    ChatHistory.Versions dv = dbVersions(e, chat);
    T.check("database: two versions, the new one shown", dv != null && dv.count() == 2 && dv.current == 1);
    ChatHistory.switchTo(e.db, chat, dv, 0);
    T.eq("the old question is shown again", "done", status(e, q2a));
    T.eq("the old reply is shown again", "done", status(e, r2a));
    T.eq("the new question is hidden", R, status(e, q2b));
    T.eq("the new reply is hidden", R, status(e, r2b));
    T.eq("earlier messages untouched", "done", status(e, q1));
    T.eq("nothing was deleted", 6L, e.db.one("SELECT COUNT(*) AS n FROM messages WHERE chat=?", chat).optLong("n"));
    T.check("chat search finds the shown reply", hits(e, "banana") == 1 && hits(e, "cherry") == 0);
    ChatHistory.Versions back = dbVersions(e, chat);
    T.check("now the earlier one is shown and the later one is offered", back.current == 0 && back.count() == 2);
    T.check("the prompt history follows the shown version", history(e, chat).contains("banana is the old answer") && !history(e, chat).contains("cherry"));

    // a stale screen changes nothing
    T.check("a stale switch is refused", throwsIse(() -> ChatHistory.switchTo(e.db, chat, dv, 0)));
    T.eq("...and nothing changed", "done", status(e, r2a));
    T.check("switching to the shown version is refused", throwsIae(() -> ChatHistory.switchTo(e.db, chat, back, 0)));
    T.check("an out-of-range version is refused", throwsIae(() -> ChatHistory.switchTo(e.db, chat, back, 5)) && throwsIae(() -> ChatHistory.switchTo(e.db, chat, back, -1)));
    T.check("no versions object is refused", throwsIae(() -> ChatHistory.switchTo(e.db, chat, null, 0)));
    ChatHistory.switchTo(e.db, chat, back, 1);
    T.check("switching forward again restores the newest", status(e, r2b).equals("done") && status(e, r2a).equals(R) && hits(e, "cherry") == 1 && hits(e, "banana") == 0);

    // a pending reply blocks switching
    ChatHistory.Versions before = dbVersions(e, chat);
    long pend = msg(e, chat, "system", "pending", "Waiting…");
    T.eq("no versions while waiting", null, dbVersions(e, chat));
    T.check("a switch while waiting is refused", throwsIse(() -> ChatHistory.switchTo(e.db, chat, before, 0)));
    T.eq("...and the shown reply stays", "done", status(e, r2b));
    e.db.exec("DELETE FROM messages WHERE id=" + pend);

    // another chat's messages are never touched
    long other = e.db.insert("INSERT INTO chats(bot,title,created,uid) VALUES(?,?,?,?)", e.bot, "o", 1, "other-chat-uid");
    long oq = msg(e, other, "user", R, "x"), oa = msg(e, other, "assistant", R, "y");
    T.check("another chat's hidden messages are not a version here", dbVersions(e, chat).count() == 2);
    T.check("...and stay hidden", status(e, oq).equals(R) && status(e, oa).equals(R));

    // ---- source scans: the chat screen only switches through ChatHistory.switchTo and sends nothing
    String main = new String(Files.readAllBytes(Paths.get("app/src/main/java/com/victorious/bots/MainActivity.java")), StandardCharsets.UTF_8);
    int at = main.indexOf("private void switchVersion(");
    String body = main.substring(at, main.indexOf("\n  }\n", at));
    T.check("switchVersion calls ChatHistory.switchTo", body.contains("ChatHistory.switchTo(app.db, chatId, v, target)"));
    T.check("switchVersion sends nothing", !body.contains("doSend") && !body.contains("gateway") && !body.contains("Gateway") && !body.contains("DcaBridge"));
    T.check("switchVersion checks for a pending reply first", body.indexOf("pending(chatId)") < body.indexOf("switchTo"));
    T.done();
  }

  static long msg(Fakes.Env e, long chat, String role, String status, String body) {
    return e.db.insert("INSERT INTO messages(chat,role,body,status,created) VALUES(?,?,?,?,?)", chat, role, body, status, 1);
  }

  static String status(Fakes.Env e, long id) {
    return e.db.one("SELECT status FROM messages WHERE id=?", id).optString("status");
  }

  static int hits(Fakes.Env e, String word) {
    return e.db.rows("SELECT docid FROM messages_fts WHERE messages_fts MATCH ?", word).size();
  }

  static ChatHistory.Versions dbVersions(Fakes.Env e, long chat) {
    return ChatHistory.versions(ChatHistory.from(e.db.rows("SELECT id,role,status,kind FROM messages WHERE chat=? ORDER BY id", chat)));
  }

  static ChatHistory.Msg re(ChatHistory.Msg x, String status) {
    return new ChatHistory.Msg(x.id, x.role, status, x.kind, x.body);
  }

  static String history(Fakes.Env e, long chat) {
    StringBuilder b = new StringBuilder();
    for (JSONObject r : e.db.rows("SELECT body FROM messages WHERE chat=? AND status='done' ORDER BY id", chat)) b.append(r.optString("body")).append('\n');
    return b.toString();
  }

  interface Thrower {
    void run() throws Exception;
  }

  static boolean throwsIse(Thrower t) {
    try {
      t.run();
      return false;
    } catch (IllegalStateException x) {
      return true;
    } catch (Exception x) {
      return false;
    }
  }

  static boolean throwsIae(Thrower t) {
    try {
      t.run();
      return false;
    } catch (IllegalArgumentException x) {
      return true;
    } catch (Exception x) {
      return false;
    }
  }
}
