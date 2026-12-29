import com.victorious.bots.*;

public final class ReplyPracticeTest {
  public static void main(String[] args) throws Exception {
    Fakes.Env e = Fakes.env();
    Memory memory = new Memory(e.db, e.kv);
    long other = e.db.insert("INSERT INTO bots(name,description,instructions,avatar,uid) VALUES('C','d','i','x','other-uid')");
    long chat = e.db.insert("INSERT INTO chats(bot,title,created,uid) VALUES(?,?,?,?)", e.bot, "Here", 1L, "thread-uid");
    ReplyPractice p = new ReplyPractice(e.db, e.bot, chat);
    String prompt = p.question();
    long before = e.db.count("SELECT count(*) n FROM messages");
    T.eq("off does nothing", 0L, p.finish(e.db, memory, "test only", false));
    T.eq("no owner memories yet", 0L, e.db.count("SELECT count(*) n FROM memories"));
    long id = p.finish(e.db, memory, "just chilling lol wbu", true);
    Memory.Item item = memory.get(id);
    T.check("only the owner's answer", item.body.contains("just chilling") && !item.body.contains(prompt));
    T.eq("correct scope", "bot", item.scope);
    T.eq("owner provenance", "owner", item.origin);
    T.eq("only for chosen bot", e.bot, item.botId);
    T.eq("available in later prompts", 1, memory.retrieve(e.bot, "", "hi", 400, 4.0).size());
    T.eq("not shared with another bot", 0, memory.retrieve(other, "", "hi", 400, 4.0).size());
    T.eq("same wording saved once", id, p.finish(e.db, memory, " JUST chilling lol WBU ", true));
    p.next();
    T.check("different fictional prompt", !p.question().equals(prompt));
    T.eq("next reply can be skipped", 0L, p.finish(e.db, memory, "not learned", false));
    for (String text : new String[]{"   ", "password is hello", "code 543211", "https://example.com", "x".repeat(301)})
      T.throwsIae("invalid or sensitive example", () -> p.finish(e.db, memory, text, true));
    T.throwsIae("unrelated bot cannot open", () -> new ReplyPractice(e.db, other, chat));
    e.db.update("UPDATE chats SET uid='replacement' WHERE id=?", chat);
    T.throwsIae("stale dialog fails", () -> p.finish(e.db, memory, "another reply", true));
    T.eq("no extra examples", 1L, e.db.count("SELECT count(*) n FROM memories"));
    T.eq("no new turns", before, e.db.count("SELECT count(*) n FROM messages"));
    memory.forget(id);
    T.eq("deleting the memory stops retrieval", 0, memory.retrieve(e.bot, "", "hi", 400, 4.0).size());
    T.done();
  }
}
