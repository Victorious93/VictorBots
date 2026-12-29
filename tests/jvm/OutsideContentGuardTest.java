import com.victorious.bots.*;
import java.nio.file.*;
import java.util.*;
import org.json.JSONObject;

/** Outside-content send confirmation guard: sources, clean chats, warning text, persistence, clearing, existing guards. */
public final class OutsideContentGuardTest {
  static int checks;

  static JdbcDb fresh() throws Exception {
    JdbcDb db = new JdbcDb("jdbc:sqlite::memory:");
    db.exec("PRAGMA foreign_keys=ON");
    Migrations.upgrade(db, 0);
    return db;
  }

  static long bot(JdbcDb db, String name) {
    return db.insert("INSERT INTO bots(name,description,instructions,avatar,uid) VALUES(?,?,?,?,?)", name, "", "", "x", "u-" + name);
  }

  static long chat(JdbcDb db, long bot) {
    return db.insert("INSERT INTO chats(bot,title,created,uid) VALUES(?,?,?,?)", bot, "c", 1L, "c-" + bot + "-" + System.nanoTime());
  }

  static long msg(JdbcDb db, long chat, String role, String body) {
    return db.insert("INSERT INTO messages(chat,role,body,status,created) VALUES(?,?,?,?,?)", chat, role, body, "done", 1L);
  }

  static String read(String p) throws Exception {
    return new String(Files.readAllBytes(Paths.get(p)), "UTF-8");
  }

  static boolean active(JdbcDb db, long chat) {
    return OutsideContent.of(db, null, chat).active();
  }

  public static void main(String[] a) throws Exception {
    // ---- clean chats stay unblocked
    JdbcDb db = fresh();
    long b = bot(db, "A");
    long c = chat(db, b);
    msg(db, c, "user", "hello");
    msg(db, c, "assistant", "hi");
    T.check("a plain chat has no outside content", !active(db, c));
    T.eq("no indicator for a clean chat", "", OutsideContent.indicator(OutsideContent.of(db, null, c)));
    T.eq("no warning for a clean chat", "", OutsideContent.warning(OutsideContent.of(db, null, c), "x", "y"));
    T.check("unknown chat is clean", !active(db, 99999));
    T.check("chat 0 is clean", !active(db, 0));

    // ---- attached files
    long m = msg(db, c, "user", "see file");
    db.insert("INSERT INTO attachments(message,name,mime,size,sha256,kind,body,truncated) VALUES(?,?,?,?,?,?,?,?)", m, "notes.txt", "text/plain", 3L, "s", "text", "abc", 0);
    T.check("an attached file marks the chat", active(db, c));
    T.check("attached files named", OutsideContent.of(db, null, c).describe().contains("attached files"));
    long c2 = chat(db, b);
    long m2 = msg(db, c2, "user", "pic");
    db.insert("INSERT INTO attachments(message,name,mime,size,sha256,kind,body,truncated) VALUES(?,?,?,?,?,?,?,?)", m2, "p.png", "image/png", 3L, "s", "image", "", 0);
    T.check("an attached image marks the chat", active(db, c2));
    long c3 = chat(db, b);
    long m3 = msg(db, c3, "user", "repo");
    db.insert("INSERT INTO attachments(message,name,mime,size,sha256,kind,body,truncated) VALUES(?,?,?,?,?,?,?,?)", m3, "repo:read_text_file a.txt", "", 3L, "s", "text", "abc", 0);
    T.check("a connector file marks the chat", active(db, c3));
    T.check("connector file named", OutsideContent.of(db, null, c3).describe().contains("repository connector"));
    long other = chat(db, b);
    T.check("attachments do not leak to another chat of the same bot", !active(db, other));

    // ---- tool traces saved with replies
    String[][] tools = {
      {"phone-web__search", OutsideContent.WEB, "web search"},
      {"phone-mcp-files__read", OutsideContent.MCP, "MCP"},
      {"repo__read_text_file", OutsideContent.PC_TOOLS, "PC connector"},
    };
    for (String[] t : tools) {
      long ct = chat(db, b);
      long mt = msg(db, ct, "assistant", "answer");
      db.update("UPDATE messages SET meta=? WHERE id=?", new JSONObject().put("tools", new org.json.JSONArray().put(new JSONObject().put("tool", t[0]).put("ok", true))).toString(), mt);
      T.check("tool result marks the chat: " + t[0], active(db, ct));
      T.check("tool source named: " + t[0], OutsideContent.of(db, null, ct).describe().contains(t[2]));
    }
    long cn = chat(db, b);
    long mn = msg(db, cn, "assistant", "answer");
    db.update("UPDATE messages SET meta=? WHERE id=?", new JSONObject().put("tools", new org.json.JSONArray().put(new JSONObject().put("tool", "phone-web__search").put("ok", false).put("note", "not offered"))).toString(), mn);
    T.check("a tool call that never ran does not mark the chat", !active(db, cn));
    long ce = chat(db, b);
    long me = msg(db, ce, "assistant", "answer");
    db.update("UPDATE messages SET meta=? WHERE id=?", "{not json", me);
    T.check("broken meta is ignored", !active(db, ce));
    long cg = chat(db, b);
    msg(db, cg, "assistant", "plain");
    db.update("UPDATE messages SET meta=? WHERE chat=?", "{\"model_requested\":\"x\"}", cg);
    T.check("meta without tools is clean", !active(db, cg));

    // ---- stored markers: shared-in text and character cards
    long cs = chat(db, b);
    OutsideContent.markChat(db, cs, OutsideContent.SHARED);
    T.check("shared-in text marker marks the chat", active(db, cs));
    T.check("shared-in text named", OutsideContent.of(db, null, cs).describe().contains("shared in"));
    OutsideContent.markChat(db, cs, "bogus");
    T.check("unknown marker ignored", !db.one("SELECT outside FROM chats WHERE id=?", cs).optString("outside").contains("bogus"));
    long bc = bot(db, "Card");
    long cc1 = chat(db, bc), cc2 = chat(db, bc);
    OutsideContent.markBot(db, bc, OutsideContent.CARD);
    T.check("character card marks the bot's chats", active(db, cc1) && active(db, cc2));
    T.check("card named", OutsideContent.of(db, null, cc1).describe().contains("character card"));
    T.check("card does not leak to another bot", !active(db, other));

    // ---- shared-in draft pending in settings
    Fakes.MemKV kv = new Fakes.MemKV();
    long cd = chat(db, b);
    T.check("no pending draft: clean", !OutsideContent.of(db, kv, cd).active());
    OutsideContent.sharedDraftPlaced(kv, cd);
    T.check("pending shared draft counts while not empty", OutsideContent.of(db, kv, cd, "shared text").active());
    T.check("pending shared draft ignored once the composer is emptied", !OutsideContent.of(db, kv, cd, "  ").active());
    OutsideContent.draftChanged(kv, cd, "");
    T.check("emptying the draft forgets it", !OutsideContent.sharedDraftPending(kv, cd));
    OutsideContent.sharedDraftPlaced(kv, cd);
    OutsideContent.sent(db, kv, cd, "shared text");
    T.check("sending a shared draft records it on the chat", active(db, cd));
    T.check("sending clears the pending draft", !OutsideContent.sharedDraftPending(kv, cd));

    // ---- clearing: deleting the conversation or its messages removes derived and stored marks
    db.update("DELETE FROM chats WHERE id=?", c);
    T.check("deleted conversation is gone", db.one("SELECT id FROM chats WHERE id=?", c) == null);
    db.update("DELETE FROM messages WHERE chat=?", c2);
    T.check("deleting a chat's messages clears attachment marks", !active(db, c2));
    db.update("DELETE FROM bots WHERE id=?", bc);
    T.check("deleting a card bot removes its chats", db.one("SELECT id FROM chats WHERE id=?", cc1) == null);

    // ---- persistence across reopen (file database) and migration v12 -> v13
    Path f = Files.createTempFile("vb-outside", ".db");
    JdbcDb d1 = new JdbcDb("jdbc:sqlite:" + f);
    Migrations.upgrade(d1, 0);
    long pb = bot(d1, "P");
    long pc = chat(d1, pb);
    OutsideContent.markChat(d1, pc, OutsideContent.SHARED);
    JdbcDb d2 = new JdbcDb("jdbc:sqlite:" + f);
    T.check("stored marker survives reopening the database", active(d2, pc));
    Files.deleteIfExists(f);
    T.eq("schema version is 13", 13, Migrations.VERSION);
    JdbcDb v12 = new JdbcDb("jdbc:sqlite::memory:");
    Migrations.upgrade(v12, 0);
    long ub = bot(v12, "U");
    long uc = chat(v12, ub);
    v12.tx(() -> { Migrations.run(v12, new ArrayList<String>()); return null; });
    T.eq("fresh v13 chat marker defaults to empty", "", v12.one("SELECT outside FROM chats WHERE id=?", uc).optString("outside", "missing"));
    T.eq("fresh v13 bot marker defaults to empty", "", v12.one("SELECT outside FROM bots WHERE id=?", ub).optString("outside", "missing"));
    JdbcDb up = new JdbcDb("jdbc:sqlite::memory:");
    up.exec("PRAGMA foreign_keys=OFF");
    up.tx(() -> { for (int v = 1; v <= 12; v++) Migrations.run(up, (List<String>) Migrations.class.getMethod("v" + v).invoke(null)); return null; });
    long xb = bot(up, "X");
    long xc = up.insert("INSERT INTO chats(bot,title,created,uid) VALUES(?,?,?,?)", xb, "kept", 5L, "xc");
    msg(up, xc, "user", "old message");
    up.tx(() -> { Migrations.upgrade(up, 12); return null; });
    T.eq("v12->v13 keeps chats", 1L, up.count("SELECT COUNT(*) n FROM chats"));
    T.eq("v12->v13 keeps messages", "old message", up.one("SELECT body FROM messages WHERE chat=?", xc).optString("body"));
    T.eq("v12->v13 existing chat starts clean", "", up.one("SELECT outside FROM chats WHERE id=?", xc).optString("outside", "missing"));
    T.eq("v12->v13 existing bot starts clean", "", up.one("SELECT outside FROM bots WHERE id=?", xb).optString("outside", "missing"));
    OutsideContent.markChat(up, xc, OutsideContent.SHARED);
    T.check("marker can be written after upgrade", active(up, xc));

    // ---- warning text: reason, destination, deny default
    OutsideContent.Taint t = OutsideContent.of(db, null, cs);
    String w = OutsideContent.warning(t, "this message and recent chat", "api.example (cloud)");
    T.check("warning names the source", w.contains("text shared in from another app"));
    T.check("warning says what is sent", w.contains("Sending: this message and recent chat"));
    T.check("warning says where it goes", w.contains("To: api.example (cloud)"));
    T.check("warning says Deny is the default", w.contains("Deny is the default"));
    T.check("indicator names the source", OutsideContent.indicator(t).contains("text shared in from another app"));
    OutsideContent.Taint multi = OutsideContent.of(db, null, c3);
    T.check("description lists sources", multi.describe().contains("repository connector"));

    // ---- integration with existing guards, routes and UI (source checks)
    String main = read("app/src/main/java/com/victorious/bots/MainActivity.java");
    String ui = read("app/src/main/java/com/victorious/bots/Ui.java");
    String team = read("app/src/main/java/com/victorious/bots/TeamScreen.java");
    String gw = read("app/src/main/java/com/victorious/bots/Gateway.java");
    T.check("send dialogs still exist for cloud and PC", main.contains("ui.confirm(\"Send to \" + Hosts.host(") );
    T.check("escalated dialog uses Deny", ui.contains("setNegativeButton(\"Deny\""));
    T.check("Deny takes focus", ui.contains("deny.requestFocus()"));
    T.check("no always-allow option", !ui.contains("Always allow") && !main.contains("Always allow"));
    T.check("route guard (#140) kept: expected plan still checked", gw.contains("route changed after preview"));
    T.check("budget guard (#142) kept", gw.contains("daily cloud budget reached"));
    T.check("team send, edit send and run again go through the guard", team.split("startGuarded\\(chatId", -1).length - 1 == 3);
    T.check("team guard asks only when tainted", team.contains("if (!t.active())"));
    T.check("copy is guarded", main.contains("guardOutbound(\"Copy to the clipboard?\""));
    T.check("share is guarded", main.contains("guardOutbound(\"Share this text?\""));
    String card = read("app/src/main/java/com/victorious/bots/CardScreen.java");
    T.check("character card import marks the bot", card.contains("OutsideContent.markBot("));
    String all = main + team + ui;
    T.check("file sharing only through shareFile", all.split("EXTRA_STREAM", -1).length - 1 == 1 && !all.contains("getUriForFile"));
    T.check("file share is guarded", main.contains("guardOutbound(\"Share this file?\""));
    T.eq("only the job file provider", 1, read("app/src/main/AndroidManifest.xml").split("<provider", -1).length - 1);

    System.out.println("OutsideContentGuardTest checks passed");
  }
}
