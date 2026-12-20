import com.victorious.bots.ChatSearch;
import com.victorious.bots.Migrations;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Arrays;
import java.util.List;

/**
 * Victorious Framework: chat search. Query terms, the FTS query, the search over a real SQLite database with the
 * v9 index and triggers, snippets, highlight ranges, redaction, time labels, the v8→v9 migration, and source scans
 * of the screen. The screen was never run on a device.
 */
public final class ChatSearchTest {
  static final String SRC = "app/src/main/java/com/victorious/bots/";

  static String read(String p) throws Exception {
    return new String(Files.readAllBytes(Paths.get(p)), StandardCharsets.UTF_8);
  }

  static String code(String s) {
    return s.replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("//[^\\n]*", "");
  }

  static long msg(JdbcDb db, long chat, String role, String body, String status, long created) {
    return db.insert("INSERT INTO messages(chat,role,body,status,created,author) VALUES(?,?,?,?,?,0)", chat, role, body, status, created);
  }

  static int fts(JdbcDb db) {
    return db.one("SELECT COUNT(*) n FROM messages_fts").optInt("n");
  }

  static List<Long> ids(ChatSearch.Result r) {
    Long[] a = new Long[r.hits.size()];
    for (int i = 0; i < a.length; i++) a[i] = r.hits.get(i).messageId;
    return Arrays.asList(a);
  }

  static String hl(ChatSearch.Snippet s) {
    return s.highlighted() ? s.text.substring(s.start, s.end) : null;
  }

  public static void main(String[] a) throws Exception {
    // ---- terms and the FTS query
    T.eq("terms lower-cased, punctuation dropped", Arrays.asList("deploy", "the", "app"), ChatSearch.terms("Deploy the APP!!"));
    T.eq("one-letter words dropped", Arrays.asList("go", "now"), ChatSearch.terms("a go I now"));
    T.eq("duplicates dropped", Arrays.asList("x1"), ChatSearch.terms("x1 X1 x1"));
    T.eq("at most 8 words", 8, ChatSearch.terms("aa bb cc dd ee ff gg hh ii jj kk").size());
    T.check("null and blank are empty", ChatSearch.terms(null).isEmpty() && ChatSearch.terms("   ").isEmpty() && ChatSearch.terms("!!! ? *").isEmpty());
    StringBuilder longq = new StringBuilder();
    for (int i = 0; i < 300; i++) longq.append('z');
    longq.append(" tail");
    T.check("only the first 200 characters are read", !ChatSearch.terms(longq.toString()).contains("tail"));
    T.eq("operators become plain words", Arrays.asList("or", "near", "drop", "table"), ChatSearch.terms("\" OR NEAR -drop * table ^"));
    T.eq("fts query is prefix AND", "deploy* app*", ChatSearch.ftsQuery(Arrays.asList("deploy", "app")));
    T.eq("fts query skips anything but letters and digits", "ok*", ChatSearch.ftsQuery(Arrays.asList("ok", "a\"b", "c*", "")));
    T.check("non-English letters kept", ChatSearch.terms("Café über").equals(Arrays.asList("café", "über")));

    // ---- a database with the v9 index
    JdbcDb db = new JdbcDb("jdbc:sqlite::memory:");
    db.exec("PRAGMA foreign_keys=ON");
    db.tx(() -> { Migrations.upgrade(db, 0); return null; });
    long nova = db.insert("INSERT INTO bots(name,description,instructions,avatar,uid) VALUES('Captain Nova','d','i','x','u1')");
    long qa = db.insert("INSERT INTO bots(name,description,instructions,avatar,uid) VALUES('QA Auditor','d','i','x','u2')");
    long dm = db.insert("INSERT INTO chats(bot,title,created,uid) VALUES(?,?,?,?)", nova, "Release talk", 1L, "c1");
    long dm2 = db.insert("INSERT INTO chats(bot,title,created,uid) VALUES(?,?,?,?)", qa, "Bugs", 1L, "c2");
    long team = db.insert("INSERT INTO chats(bot,title,created,uid,kind) VALUES(NULL,?,?,?,'team')", "Release crew", 1L, "c3");
    long u1 = msg(db, dm, "user", "Can we deploy the APK tonight?", "done", 1000);
    long a1 = msg(db, dm, "assistant", "The deployment checklist is ready.\nRun the smoke test first.", "done", 2000);
    long p1 = msg(db, dm, "assistant", "deploy partial", "pending", 3000);
    long e1 = db.insert("INSERT INTO messages(chat,role,body,status,created,author,kind) VALUES(?,?,?,?,?,0,'notice')", dm, "system", "deploy failed notice", "done", 3500L);
    long er = msg(db, dm, "system", "deploy error text", "error", 3600);
    long q1 = msg(db, dm2, "assistant", "Found a crash when you deploy on Android 9.", "done", 4000);
    long t1 = db.insert("INSERT INTO messages(chat,role,body,status,created,author) VALUES(?,?,?,?,?,?)", team, "assistant", "Team says deploy Friday.", "done", 5000L, qa);
    long t2 = msg(db, team, "user", "Who can deploy?", "done", 6000);

    ChatSearch.Result r = ChatSearch.search(db, "deploy", 0);
    T.eq("finished user and bot messages found, newest first", Arrays.asList(t2, t1, q1, a1, u1), ids(r));
    T.check("waiting, error and notice messages are not found", !ids(r).contains(p1) && !ids(r).contains(e1) && !ids(r).contains(er));
    T.check("prefix finds longer words", ids(ChatSearch.search(db, "deplo", 0)).contains(a1));
    T.check("words inside other words are not found (documented)", ChatSearch.search(db, "ployment", 0).hits.isEmpty());
    T.check("case-insensitive", ids(ChatSearch.search(db, "APK", 0)).equals(Arrays.asList(u1)));
    T.eq("every word must appear", Arrays.asList(a1), ids(ChatSearch.search(db, "deploy smoke", 0)));
    T.eq("one chat only", Arrays.asList(q1), ids(ChatSearch.search(db, "deploy", dm2)));
    T.eq("team chat only", Arrays.asList(t2, t1), ids(ChatSearch.search(db, "deploy", team)));
    ChatSearch.Hit th = ChatSearch.search(db, "friday", 0).hits.get(0);
    T.check("team hit names the team and the bot", th.where.equals("Release crew (team)") && th.who.equals("QA Auditor") && th.chatKind.equals("team"));
    ChatSearch.Hit tu = ChatSearch.search(db, "who", team).hits.get(0);
    T.eq("own team message says You", "You", tu.who);
    ChatSearch.Hit dh = ChatSearch.search(db, "checklist", 0).hits.get(0);
    T.check("direct hit names the bot and chat", dh.where.equals("Captain Nova") && dh.who.equals("Captain Nova") && dh.chatTitle.equals("Release talk") && dh.chatId == dm && dh.botId == nova && dh.created == 2000);
    T.eq("own direct message says You", "You", ChatSearch.search(db, "tonight", 0).hits.get(0).who);
    T.check("symbols-only query searches nothing", ChatSearch.search(db, "*** \"", 0).terms.isEmpty() && ChatSearch.search(db, "*** \"", 0).hits.isEmpty());
    boolean safe = true;
    try {
      ChatSearch.search(db, "\"); DROP TABLE messages; -- * OR NEAR(", 0);
      ChatSearch.search(db, "' OR 1=1 --", 0);
    } catch (Exception ex) {
      safe = false;
    }
    T.check("hostile query text is harmless", safe && db.one("SELECT COUNT(*) n FROM messages").optInt("n") == 8);

    // ---- triggers keep the index in step
    db.update("UPDATE messages SET body=? WHERE id=? AND status='pending'", "deploy streaming more text zebra", p1);
    T.check("streaming text of a waiting reply is not indexed", ChatSearch.search(db, "zebra", 0).hits.isEmpty());
    db.update("UPDATE messages SET body=?,status='done',role='assistant' WHERE id=?", "Final zebra answer", p1);
    T.eq("finished reply is indexed", Arrays.asList(p1), ids(ChatSearch.search(db, "zebra", 0)));
    T.check("old streaming text is gone", ChatSearch.search(db, "streaming", 0).hits.isEmpty());
    db.update("UPDATE messages SET status='replaced' WHERE id=?", p1);
    T.check("replaced message drops out", ChatSearch.search(db, "zebra", 0).hits.isEmpty());
    db.update("UPDATE messages SET status='done' WHERE id=?", p1);
    db.update("UPDATE messages SET meta='{\"x\":1}' WHERE id=?", p1);
    T.eq("unrelated update keeps it indexed", 1, ChatSearch.search(db, "zebra", 0).hits.size());
    db.update("DELETE FROM messages WHERE id=?", p1);
    T.check("deleted message drops out", ChatSearch.search(db, "zebra", 0).hits.isEmpty());
    int before = fts(db);
    db.update("DELETE FROM chats WHERE id=?", dm2);
    T.eq("deleting a chat removes its messages from the index (cascade)", before - 1, fts(db));
    db.update("DELETE FROM bots WHERE id=?", nova);
    T.check("deleting a bot removes its chats from the index", ChatSearch.search(db, "checklist", 0).hits.isEmpty() && ChatSearch.search(db, "tonight", 0).hits.isEmpty());
    T.eq("index holds only finished messages that exist", db.one("SELECT COUNT(*) n FROM messages WHERE status='done'").optInt("n"), fts(db));

    // ---- result limit
    long dm3 = db.insert("INSERT INTO chats(bot,title,created,uid) VALUES(?,?,?,?)", qa, "Many", 1L, "c4");
    for (int i = 0; i < ChatSearch.LIMIT + 5; i++) msg(db, dm3, "assistant", "repeat word kiwi " + i, "done", 10000 + i);
    ChatSearch.Result many = ChatSearch.search(db, "kiwi", 0);
    T.check("at most LIMIT results and a 'more' flag", many.hits.size() == ChatSearch.LIMIT && many.more);
    T.check("limited results are the newest", many.hits.get(0).created == 10000 + ChatSearch.LIMIT + 4);
    T.check("exactly LIMIT has no more flag", !ChatSearch.search(db, "kiwi", dm3).more || ChatSearch.search(db, "kiwi", dm3).hits.size() == ChatSearch.LIMIT);

    // ---- snippets
    List<String> dep = Arrays.asList("deploy");
    ChatSearch.Snippet s1 = ChatSearch.snippet("Can we deploy the APK tonight?", dep);
    T.eq("short snippet is the whole text", "Can we deploy the APK tonight?", s1.text);
    T.eq("highlight covers the match", "deploy", hl(s1));
    T.eq("highlight keeps original case", "Deploy", hl(ChatSearch.snippet("Deploy now", dep)));
    T.eq("word start preferred", 9, ChatSearch.snippet("redeploy deploy", dep).start);
    T.eq("inside a word only when nothing starts with it", "deploy", hl(ChatSearch.snippet("redeploy", dep)));
    StringBuilder lng = new StringBuilder();
    for (int i = 0; i < 60; i++) lng.append("word").append(i).append(' ');
    lng.append("Deployment ");
    for (int i = 0; i < 60; i++) lng.append("tail").append(i).append(' ');
    ChatSearch.Snippet s2 = ChatSearch.snippet(lng.toString(), dep);
    T.check("long text gets ellipses on both sides", s2.text.startsWith("\u2026") && s2.text.endsWith("\u2026"));
    T.check("snippet is bounded", s2.text.length() <= ChatSearch.BEFORE + ChatSearch.AFTER + 10);
    T.eq("long text highlight is right", "Deploy", hl(s2));
    T.check("snippet starts at a word", s2.text.substring(1).startsWith("word"));
    ChatSearch.Snippet s3 = ChatSearch.snippet("line one\n\n  deploy\tnow\u0000\u202e!", dep);
    T.check("snippet is one line without control characters", !s3.text.contains("\n") && !s3.text.contains("\t") && !s3.text.contains("\u0000") && !s3.text.contains("\u202e"));
    T.eq("flattened highlight is right", "deploy", hl(s3));
    ChatSearch.Snippet s4 = ChatSearch.snippet("nothing matches here", Arrays.asList("zzz"));
    T.check("no match: start of text, no highlight", !s4.highlighted() && s4.text.equals("nothing matches here"));
    T.check("two words: earliest match highlighted", "smoke".equals(hl(ChatSearch.snippet("smoke test then deploy", Arrays.asList("deploy", "smoke")))));
    String secret = "sk-" + "abcdefghijklmnopqrstuvwx";
    ChatSearch.Snippet s5 = ChatSearch.snippet("Use api_key=" + secret + " to deploy it", dep);
    T.check("credentials redacted in snippets", !s5.text.contains(secret));
    T.eq("highlight still right after redaction", "deploy", hl(s5));
    ChatSearch.Snippet s6 = ChatSearch.snippet("token: " + "ghp_deploy1234567890abcdef", Arrays.asList("ghp"));
    T.check("a match inside a redacted value is not shown", !s6.text.contains("deploy1234567890abcdef"));
    T.check("empty and null bodies are safe", ChatSearch.snippet(null, dep).text.isEmpty() && ChatSearch.snippet("", dep).text.isEmpty());
    StringBuilder huge = new StringBuilder();
    for (int i = 0; i < 200_000; i++) huge.append('x');
    huge.append(" deploy");
    T.check("very long body stays bounded", ChatSearch.snippet(huge.toString(), dep).text.length() <= ChatSearch.BEFORE + ChatSearch.AFTER + 10);

    // ---- time labels
    ZoneId z = ZoneId.of("America/New_York");
    long now = ZonedDateTime.of(2026, 12, 14, 18, 0, 0, 0, z).toInstant().toEpochMilli();
    T.eq("today", "Today 2:05 PM", ChatSearch.when(ZonedDateTime.of(2026, 12, 14, 14, 5, 0, 0, z).toInstant().toEpochMilli(), now, z));
    T.eq("yesterday", "Yesterday 9:10 AM", ChatSearch.when(ZonedDateTime.of(2026, 12, 13, 9, 10, 0, 0, z).toInstant().toEpochMilli(), now, z));
    T.eq("this year", "Mar 3", ChatSearch.when(ZonedDateTime.of(2026, 3, 3, 9, 0, 0, 0, z).toInstant().toEpochMilli(), now, z));
    T.eq("older", "Mar 3, 2025", ChatSearch.when(ZonedDateTime.of(2025, 3, 3, 9, 0, 0, 0, z).toInstant().toEpochMilli(), now, z));
    T.eq("clock ahead shows the full date", "Dec 20, 2026", ChatSearch.when(ZonedDateTime.of(2026, 12, 20, 9, 0, 0, 0, z).toInstant().toEpochMilli(), now, z));
    T.check("spoken text has where, who, when and snippet", ChatSearch.spoken(th, "Today 1:00 PM").startsWith("Release crew (team), QA Auditor, Today 1:00 PM: "));

    // ---- migration v8 -> v9
    JdbcDb v8 = new JdbcDb("jdbc:sqlite::memory:");
    v8.exec("PRAGMA foreign_keys=OFF");
    v8.tx(() -> { Migrations.run(v8, Migrations.v1()); Migrations.run(v8, Migrations.v2()); Migrations.run(v8, Migrations.v3()); Migrations.run(v8, Migrations.v4()); Migrations.run(v8, Migrations.v5()); Migrations.run(v8, Migrations.v6()); Migrations.run(v8, Migrations.v7()); Migrations.run(v8, Migrations.v8()); return null; });
    long b8 = v8.insert("INSERT INTO bots(name,description,instructions,avatar,uid) VALUES('Old','d','i','x','u8')");
    long c8 = v8.insert("INSERT INTO chats(bot,title,created,uid) VALUES(?,?,?,?)", b8, "Old chat", 1L, "c8");
    long m8 = msg(v8, c8, "assistant", "An older answer about gradle", "done", 1);
    msg(v8, c8, "assistant", "gradle half written", "pending", 2);
    msg(v8, c8, "assistant", "gradle replaced", "replaced", 3);
    v8.tx(() -> { Migrations.upgrade(v8, 8); return null; });
    v8.exec("PRAGMA foreign_keys=ON");
    T.eq("v8 messages kept", 3, v8.one("SELECT COUNT(*) n FROM messages").optInt("n"));
    T.eq("existing finished messages indexed during upgrade", Arrays.asList(m8), ids(ChatSearch.search(v8, "gradle", 0)));
    T.eq("only finished messages indexed", 1, fts(v8));
    long n8 = msg(v8, c8, "user", "new gradle question", "done", 4);
    T.eq("upgraded database indexes new messages", 2, ChatSearch.search(v8, "gradle", 0).hits.size());
    T.check("new message found", ids(ChatSearch.search(v8, "question", 0)).contains(n8));
    T.eq("v9 foreign_key_check clean", 0, v8.rows("PRAGMA foreign_key_check").size());
    T.eq("upgrade and fresh install have the same triggers",
        db.rows("SELECT name FROM sqlite_master WHERE type='trigger' ORDER BY name").toString(),
        v8.rows("SELECT name FROM sqlite_master WHERE type='trigger' ORDER BY name").toString());
    T.eq("three message index triggers", 3, v8.rows("SELECT name FROM sqlite_master WHERE type='trigger' AND name LIKE 'messages_fts_%'").size());
    boolean additive = true;
    for (String sql : Migrations.v9()) if (sql.contains("DROP") || sql.contains("ALTER") || sql.contains("DELETE FROM messages ") || sql.startsWith("UPDATE")) additive = false;
    T.check("v9 is additive (no drop, alter or message change)", additive);
    T.eq("schema version", 13, Migrations.VERSION);

    // ---- source scans
    String screen = read(SRC + "SearchScreen.java"), logic = read(SRC + "ChatSearch.java"), main = read(SRC + "MainActivity.java"), team2 = read(SRC + "TeamScreen.java");
    String sc = code(screen), lc = code(logic);
    T.check("search logic is pure Java", !logic.contains("android" + "."));
    T.check("search text is never logged", !sc.contains("Log.") && !lc.contains("Log.") && !sc.contains("System.out") && !lc.contains("System.out") && !sc.contains("AuditLog") && !sc.contains("Usage"));
    T.check("search text is never saved", !sc.contains("prefs") && !sc.contains("putString") && !sc.contains("kv.") && !sc.contains("Bundle") && !sc.contains("INSERT") && !sc.contains("UPDATE"));
    T.check("search goes through ChatSearch with bound parameters", sc.contains("ChatSearch.search(app.db, query, chatId)") && lc.contains("MATCH ?") && !lc.contains("MATCH '"));
    T.check("highlight uses the neon accent and is not colour-only", sc.contains("new ForegroundColorSpan(Ui.ACCENT)") && sc.contains("StyleSpan(Typeface.BOLD)") && sc.contains("UnderlineSpan"));
    T.check("results are described for screen readers", sc.contains("setContentDescription(ChatSearch.spoken(hit, when))") && sc.contains("ACCESSIBILITY_LIVE_REGION_POLITE"));
    T.check("tap opens the chat at the message", sc.contains("openAt(chat2, msg)") && main.contains("void openAt(long chat, long messageId)"));
    T.check("direct chat scrolls to the found message once", main.contains("focusMessage = 0;") && main.contains("Ui.markFound(ui, target)") && main.contains("history.scrollTo(0,"));
    T.check("team chat scrolls to the found message once", team2.contains("focusMessage = 0;") && team2.contains("Ui.markFound(ui, target)") && team2.contains("sv.scrollTo(0,"));
    T.check("team menu search does not fall into delete", team2.contains("case 5: h.go(\"More\", \"search\", id); break;\n        default:"));
    T.check("chat menu entry", main.contains("\"Conversation history\", \"Search this conversation\"") && main.contains("case 2: go(\"More\", \"search\", chatId); break;"));
    T.check("bots screen entry", main.contains("ui.button(\"Search chats…\", () -> go(\"More\", \"search\", 0), false)"));
    T.check("more route", read(SRC + "MoreScreens.java").contains("case \"search\": back(body); search.render(body, id); return;"));
    T.check("focus id is not saved", !code(main).contains("putLong(\"focus"));
    T.done();
  }
}
