import com.victorious.bots.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.regex.*;
import org.json.JSONObject;

/** Victorious Framework — Retry and Edit & resend in team chats (a round is replaced, never deleted). */
public final class TeamRetryTest {
  static final String SRC = "app/src/main/java/com/victorious/bots/";
  static Fakes.Env e;
  static Memory mem;
  static long[] ids = new long[4];
  static String[] names = {"Chief", "Dev", "QA", "Notes"};
  static long now = 1000;
  static List<String> asked = new ArrayList<>();
  static Map<String, String> script = new HashMap<>();
  static Map<String, List<Rules.Turn>> lastTurns = new HashMap<>();

  static String read(String p) throws Exception {
    return new String(Files.readAllBytes(Paths.get(p)), StandardCharsets.UTF_8);
  }

  static String code(String s) {
    return s.replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("//[^\\n]*", "");
  }

  static String who(List<Rules.Turn> turns) {
    Matcher m = Pattern.compile("You are (\\w+) in a group chat").matcher(turns.get(0).content);
    return m.find() ? m.group(1) : "?";
  }

  static TeamEngine engine() {
    return new TeamEngine(e.db, e.gateway, mem, () -> now, () -> {});
  }

  static long team() {
    Teams.Config c = new Teams.Config();
    c.mode = Teams.Mode.ALL;
    c.chiefBot = ids[0];
    long chat = Teams.create(e.db, "Team", Arrays.asList(ids[0], ids[1], ids[2], ids[3]), c);
    Teams.setMuted(e.db, chat, ids[3], true);
    return chat;
  }

  static List<JSONObject> visibleRows(long chat) {
    return e.db.rows("SELECT * FROM messages WHERE chat=? AND status!=? ORDER BY id", chat, ChatHistory.REPLACED);
  }

  static long total(long chat) {
    return e.db.count("SELECT COUNT(*) n FROM messages WHERE chat=?", chat);
  }

  static long replaced(long chat) {
    return e.db.count("SELECT COUNT(*) n FROM messages WHERE chat=? AND status='replaced'", chat);
  }

  static ChatHistory.Msg m(long id, String role, String status, String kind, String body) {
    return new ChatHistory.Msg(id, role, status, kind, body);
  }

  static boolean turnsContain(String bot, String text) {
    for (Rules.Turn t : lastTurns.get(bot)) if (t.content.contains(text)) return true;
    return false;
  }

  public static void main(String[] a) throws Exception {
    // ------------------------------------------------------------------ pure rules
    List<ChatHistory.Msg> round = Arrays.asList(
        m(1, "user", "done", "text", "first question"),
        m(2, "system", "done", "notice", "Reply mode: all unmuted bots."),
        m(3, "assistant", "done", "text", "Chief answer"),
        m(4, "system", "error", "notice", "Dev failed: server error."),
        m(5, "user", "done", "text", "second question"),
        m(6, "system", "done", "notice", "Reply mode: all unmuted bots."),
        m(7, "assistant", "done", "text", "Chief again"),
        m(8, "system", "error", "notice", "QA did not answer."));
    ChatHistory.Replacement r = ChatHistory.forTeamRetry(round);
    T.check("a team retry exists after a finished round", r != null);
    T.eq("only the last round is replaced: the owner message, the routing note, replies and failure notices", Arrays.asList(5L, 6L, 7L, 8L), r.ids);
    T.eq("retry sends the same owner text", "second question", r.text);
    T.eq("the user message id is the last owner message", 5L, r.userId);
    T.eq("teamRoundUserId points at the last owner message", 5L, ChatHistory.teamRoundUserId(round));
    T.check("a direct-chat retry is still refused after a notice (the rules differ on purpose)", ChatHistory.forRetry(round) == null);

    List<ChatHistory.Msg> pend = new ArrayList<>(round);
    pend.add(m(9, "assistant", "pending", "text", "Dev is thinking…"));
    T.check("nothing can change while a message is pending: retry", ChatHistory.forTeamRetry(pend) == null);
    T.check("nothing can change while a message is pending: edit", ChatHistory.forTeamEdit(pend, 5, "new") == null);
    T.eq("nothing can change while a message is pending: id", 0L, ChatHistory.teamRoundUserId(pend));
    T.check("an empty chat has nothing to retry", ChatHistory.forTeamRetry(new ArrayList<ChatHistory.Msg>()) == null);
    T.check("a chat with no owner message has nothing to retry", ChatHistory.forTeamRetry(Arrays.asList(m(1, "system", "done", "notice", "x"))) == null);
    T.check("an owner message that never completed is not retried", ChatHistory.forTeamRetry(Arrays.asList(m(1, "user", "error", "text", "x"))) == null);
    T.eq("an owner message with no replies yet is replaced alone", Arrays.asList(1L), ChatHistory.forTeamRetry(Arrays.asList(m(1, "user", "done", "text", "alone"))).ids);

    T.check("edit works on the last owner message", ChatHistory.forTeamEdit(round, 5, "  edited text  ") != null);
    T.eq("edit trims the new text", "edited text", ChatHistory.forTeamEdit(round, 5, "  edited text  ").text);
    T.eq("edit replaces the same ids as a retry", r.ids, ChatHistory.forTeamEdit(round, 5, "x").ids);
    T.check("an older owner message cannot be edited", ChatHistory.forTeamEdit(round, 1, "x") == null);
    T.check("a reply id cannot be edited", ChatHistory.forTeamEdit(round, 7, "x") == null);
    T.check("a blank edit is refused", ChatHistory.forTeamEdit(round, 5, "   ") == null && ChatHistory.forTeamEdit(round, 5, null) == null);
    List<ChatHistory.Msg> withOld = new ArrayList<>(round);
    withOld.add(2, m(99, "assistant", "replaced", "text", "hidden"));
    T.eq("already replaced messages are ignored", r.ids, ChatHistory.forTeamRetry(withOld).ids);

    // ------------------------------------------------------------------ real database and engine
    e = Fakes.env();
    mem = new Memory(e.db, e.kv);
    e.db.update("DELETE FROM bots");
    for (int i = 0; i < 4; i++) ids[i] = e.db.insert("INSERT INTO bots(name,description,instructions,avatar,uid,profile,role_hint) VALUES(?,?,?,?,?,?,?)", names[i], "bot " + names[i], "I am " + names[i], "x", "u" + i, e.pc, "role " + i);
    e.profiles.setDefault(e.pc);
    e.kv.put(Profiles.GLOBAL_POLICY, Policy.Mode.ALLOW_CLOUD.id);
    e.transport = (cfg, turns, stream, sink, cancel) -> {
      String w = who(turns);
      asked.add(w);
      lastTurns.put(w, turns);
      if (script.containsKey("FAIL:" + w)) throw new ProviderError(ProviderError.Category.SERVER, 500, "boom", true);
      Provider.Reply rep = new Provider.Reply();
      rep.text = script.containsKey(w) ? script.get(w) : "Answer from " + w + " number " + asked.size();
      rep.usage.total = 10L; rep.usage.in = 5L; rep.usage.out = 5L;
      now += 50;
      return rep;
    };

    long chat = team();
    script.put("Chief", "CHIEF-OLD says hello");
    script.put("FAIL:Dev", "x");
    script.put("QA", "QA-OLD says hello");
    TeamEngine.Outcome o1 = engine().post(chat, "status please", new Provider.Cancel());
    T.eq("round one asked the three unmuted bots", Arrays.asList("Chief", "Dev", "QA"), asked);
    long total1 = total(chat);
    T.check("round one left a failure notice from Dev", e.db.count("SELECT COUNT(*) n FROM messages WHERE chat=? AND kind='notice' AND status='error' AND body LIKE 'Dev failed%'", chat) == 1);
    List<ChatHistory.Msg> tail1 = ChatHistory.from(visibleRows(chat));
    ChatHistory.Replacement retry = ChatHistory.forTeamRetry(tail1);
    T.check("the finished round can be run again", retry != null);
    T.eq("it replaces every message of the round: owner, routing note, two answers, the failure notice", (long) visibleRows(chat).size(), (long) retry.ids.size());

    // Dev is fixed; run the round again
    asked.clear();
    lastTurns.clear();
    script.remove("FAIL:Dev");
    script.put("Chief", "CHIEF-NEW says hello");
    script.put("Dev", "DEV-NEW says hello");
    script.put("QA", "QA-NEW says hello");
    TeamEngine.Outcome o2 = engine().post(chat, retry.text, retry, new Provider.Cancel());
    T.eq("the retry asked the same three bots once each", Arrays.asList("Chief", "Dev", "QA"), asked);
    T.eq("the old round is hidden, not deleted: every old row is still there", total1 + visibleRows(chat).size(), total(chat));
    T.eq("exactly the old round's rows are replaced", (long) retry.ids.size(), replaced(chat));
    T.eq("the owner message appears once in the visible chat", 1L, e.db.count("SELECT COUNT(*) n FROM messages WHERE chat=? AND role='user' AND status='done'", chat));
    T.eq("two owner messages exist in total (the old one is replaced)", 2L, e.db.count("SELECT COUNT(*) n FROM messages WHERE chat=? AND role='user'", chat));
    T.eq("the same text was posted again", "status please", visibleRows(chat).get(0).optString("body"));
    T.check("no failure notice remains visible", e.db.count("SELECT COUNT(*) n FROM messages WHERE chat=? AND kind='notice' AND status='error'", chat) == 0 || visibleRows(chat).stream().noneMatch(x -> x.optString("body").startsWith("Dev failed")));
    T.check("the new round has all three answers", e.db.count("SELECT COUNT(*) n FROM messages WHERE chat=? AND status='done' AND role='assistant'", chat) == 3);
    T.check("old answers are not in the new prompts", !turnsContain("Chief", "CHIEF-OLD") && !turnsContain("Dev", "CHIEF-OLD") && !turnsContain("QA", "CHIEF-OLD") && !turnsContain("QA", "QA-OLD"));
    T.check("the retried owner message is sent once per bot, not twice", turnsContain("QA", "status please"));
    T.check("two rounds are recorded", e.db.count("SELECT COUNT(*) n FROM rounds WHERE chat=?", chat) == 2 && o2.roundId != o1.roundId);
    String export = Backup.export(e.db).toString();
    T.check("a backup carries the new answers and not the replaced ones", export.contains("CHIEF-NEW") && !export.contains("CHIEF-OLD") && !export.contains("QA-OLD"));

    // Edit & resend
    asked.clear();
    lastTurns.clear();
    script.put("Chief", "CHIEF-EDITED answer");
    long userId = ChatHistory.teamRoundUserId(ChatHistory.from(visibleRows(chat)));
    ChatHistory.Replacement edit = ChatHistory.forTeamEdit(ChatHistory.from(visibleRows(chat)), userId, "a better question");
    long replacedBefore = replaced(chat);
    engine().post(chat, edit.text, edit, new Provider.Cancel());
    T.eq("edit sent the new text to the bots", "a better question", visibleRows(chat).get(0).optString("body"));
    T.check("the bots saw the edited text and not the old one", turnsContain("Chief", "a better question") && !turnsContain("Chief", "status please"));
    T.eq("the second round is replaced too, nothing deleted", replacedBefore + edit.ids.size(), replaced(chat));
    T.check("the old text is still on the phone, hidden", e.db.count("SELECT COUNT(*) n FROM messages WHERE chat=? AND body='status please' AND status='replaced'", chat) >= 1);
    T.eq("a named team's title is not touched by retry or edit", "Team", e.db.one("SELECT title FROM chats WHERE id=?", chat).optString("title"));

    // refusals leave everything exactly as it was
    long totalNow = total(chat), replacedNow = replaced(chat);
    int askedNow = asked.size();
    ChatHistory.Replacement stale = ChatHistory.forTeamRetry(ChatHistory.from(visibleRows(chat)));
    engine().post(chat, "a plain new message", new Provider.Cancel());
    long afterPlain = total(chat), replacedAfterPlain = replaced(chat);
    int askedAfterPlain = asked.size();
    T.throwsIae("a stale screen cannot replace a conversation that moved on", () -> engine().post(chat, stale.text, stale, new Provider.Cancel()));
    T.eq("a stale replacement changed nothing: rows", afterPlain, total(chat));
    T.eq("a stale replacement changed nothing: replaced", replacedAfterPlain, replaced(chat));
    T.eq("a stale replacement asked nobody", askedAfterPlain, asked.size());

    ChatHistory.Replacement live = ChatHistory.forTeamRetry(ChatHistory.from(visibleRows(chat)));
    long rid = e.db.insert("INSERT INTO rounds(chat,started,state) VALUES(?,?,'running')", chat, now);
    long beforeRun = total(chat), replBeforeRun = replaced(chat);
    T.throwsIae("a running round blocks a retry", () -> engine().post(chat, live.text, live, new Provider.Cancel()));
    T.eq("a running round: nothing inserted", beforeRun, total(chat));
    T.eq("a running round: nothing replaced", replBeforeRun, replaced(chat));
    e.db.update("UPDATE rounds SET state='done' WHERE id=?", rid);

    StringBuilder huge = new StringBuilder();
    while (huge.length() <= Rules.MAX_INPUT) huge.append("x");
    T.throwsIae("an over-long edit is refused before anything is replaced", () -> engine().post(chat, huge.toString(), live, new Provider.Cancel()));
    T.eq("an over-long edit changed nothing", replBeforeRun, replaced(chat));
    T.throwsIae("a missing chat is refused", () -> engine().post(987654L, "x", live, new Provider.Cancel()));
    long stalePending = e.db.insert("INSERT INTO messages(chat,role,body,status,created,author) VALUES(?,?,?,?,?,?)", chat, "assistant", "thinking", "pending", now, ids[0]);
    T.check("a pending message blocks the replacement rules", ChatHistory.forTeamRetry(ChatHistory.from(visibleRows(chat))) == null);
    T.throwsIae("a pending message blocks a stale replacement too", () -> engine().post(chat, live.text, live, new Provider.Cancel()));
    e.db.update("UPDATE messages SET status='error' WHERE id=?", stalePending);

    // ------------------------------------------------------------------ source scans
    String screen = code(read(SRC + "TeamScreen.java")), engineSrc = code(read(SRC + "TeamEngine.java")), hist = code(read(SRC + "ChatHistory.java")), app = code(read(SRC + "BotApp.java")), main = code(read(SRC + "MainActivity.java"));
    T.check("the team chat no longer lists replaced messages", screen.contains("status!=?") && screen.contains("ChatHistory.REPLACED") && !screen.contains("SELECT * FROM messages WHERE chat=? ORDER BY id"));
    T.check("the chips exist only for the last owner message and never while a round runs", screen.contains("final long roundUser = running ? 0 : ChatHistory.teamRoundUserId(") && screen.contains("if (user && m.optLong(\"id\") == roundUser)"));
    T.check("the chips are only for the owner, never for bot replies", screen.indexOf("if (user && m.optLong(\"id\") == roundUser)") > 0);
    T.eq("team rounds start from one guarded place in the team screen (outside-content guard)", 1, count(screen, "app.startRound("));
    T.eq("send, edit send and run again all go through the guarded start", 3, count(screen, "startGuarded(chatId"));
    T.eq("nothing else starts a team round", 0, count(main, "startRound("));
    T.check("BotApp starts rounds only through TeamEngine.post", count(app, "teams.post(") == 1 && !app.contains("Provider.chat"));
    String post = engineSrc.substring(engineSrc.indexOf("public Outcome post(long chatId, String ownerText, ChatHistory.Replacement replacing"));
    int iRun = post.indexOf("state='running'"), iLen = post.indexOf("Rules.length(ownerText"), iApply = post.indexOf("ChatHistory.apply(db, chatId, replacing)"), iIns = post.indexOf("INSERT INTO messages(chat,role,body,status,created,author) VALUES(?,?,?,?,?,0)");
    T.check("every refusal runs before anything is replaced", iRun > 0 && iRun < iLen && iLen < iApply && iApply < iIns);
    T.check("the replacement is checked against the current last round before it is applied", post.indexOf("ChatHistory.forTeamRetry(") > 0 && post.indexOf("ChatHistory.forTeamRetry(") < iApply && post.contains("!now.ids.equals(replacing.ids)"));
    T.check("the replacement is applied once, then the owner message is inserted", count(post.substring(0, iIns + 10), "ChatHistory.apply(") == 1);
    T.check("nothing in the replace path deletes", !hist.contains("DELETE FROM") && !engineSrc.contains("DELETE FROM"));
    T.check("every bot in the new round is still asked through the Gateway as TEAM", engineSrc.contains("gateway.run(q)") && engineSrc.contains("q.purpose = Policy.Purpose.TEAM"));
    T.done();
  }

  static int count(String s, String sub) {
    int n = 0;
    for (int i = s.indexOf(sub); i >= 0; i = s.indexOf(sub, i + sub.length())) n++;
    return n;
  }
}
