import com.victorious.bots.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.*;
import org.json.JSONObject;

/** The confirmation describes only the memory selected for that request, without re-running retrieval. */
public final class MemoryPreviewTest {
  public static void main(String[] args) throws Exception {
    Fakes.Env e = Fakes.env();
    Memory mem = new Memory(e.db, e.kv);
    long a = e.bot;
    long b = e.db.insert("INSERT INTO bots(name,description,instructions,avatar,uid,project) VALUES('Other','d','i','x','uid-preview-b','alpha')");
    e.db.update("UPDATE bots SET project='alpha' WHERE id=?", a);
    long own = mem.add("bot", a, "", "Fictional lilac notebook", "owner", "active", 0, 0, "not-for-preview");
    mem.pin(own, true);
    mem.add("bot", b, "", "Other bot secret", "owner", "active", 0, 0, "");
    mem.add("bot", a, "", "Unaccepted suggestion", "suggested", "suggested", 0, 0, "");
    mem.add("project", 0, "alpha", "Project team prefers blue", "owner", "active", 0, 0, "");
    mem.add("project", 0, "beta", "Different project secret", "owner", "active", 0, 0, "");
    JSONObject bot = e.db.one("SELECT * FROM bots WHERE id=?", a);
    PromptBuilder.Built off = new PromptBuilder(e.db, mem).build(bot, null, e.profiles.get(e.pc), "notebook", null, "");
    String p = Memory.reviewPreview(off.memory);
    T.check("owner sees the selected pinned fact and its scope", p.contains("Fictional lilac notebook") && p.contains("Bot memory") && p.contains("pinned"));
    T.check("sharing off, suggestions and other bot/project facts absent", !p.contains("Project team") && !p.contains("Unaccepted") && !p.contains("Other bot") && !p.contains("Different project"));
    T.check("source labels are not copied into preview", !p.contains("not-for-preview"));
    e.kv.put(Memory.SHARE_KEY, "1");
    PromptBuilder.Built on = new PromptBuilder(e.db, mem).build(bot, null, e.profiles.get(e.pc), "notebook", null, "");
    String shared = Memory.reviewPreview(on.memory);
    T.check("selected project facts are distinguished", shared.contains("Project memory") && shared.contains("Project team prefers blue"));
    T.check("preview agrees with actual system prompt", on.plan.turns.get(0).content.contains("Project team prefers blue") && !on.plan.turns.get(0).content.contains("Other bot secret"));
    T.check("other bot and other project never appear", !shared.contains("Other bot") && !shared.contains("Different project"));
    T.check("empty preview says no approved memory selected", Memory.reviewPreview(Collections.emptyList()).contains("No approved memory selected"));
    long lengthy = mem.add("bot", a, "", "Long " + "x".repeat(200) + " END-OF-FACT\u202e\nFake button", "owner", "active", 0, 0, "");
    mem.pin(lengthy, true);
    String longP = Memory.reviewPreview(mem.retrieve(a, "alpha", "Long", 2000, 3.0));
    T.check("long fact preview explicitly abbreviated", longP.contains("Long ") && longP.contains("…") && !longP.contains("END-OF-FACT"));
    long ctrl = mem.add("bot", a, "", "Line one\nLine two\u202e", "owner", "active", 0, 0, "");
    String control = Memory.reviewPreview(Collections.singletonList(mem.get(ctrl)));
    T.check("untrusted formatting cannot insert a new preview row", control.contains("Line one Line two") && !control.contains("\u202e"));
    for (int i = 0; i < 10; i++) mem.add("bot", a, "", "Fictional small fact " + i, "owner", "active", 0, 0, "");
    String many = Memory.reviewPreview(mem.retrieve(a, "alpha", "fictional", 2000, 3.0));
    T.check("bounded preview states additional items", many.contains("more selected") && many.length() < 1500);
    String main = new String(Files.readAllBytes(Paths.get("app/src/main/java/com/victorious/bots/MainActivity.java")), StandardCharsets.UTF_8);
    T.check("direct confirmation uses the exact built list", main.contains("Memory.reviewPreview(built.memory)"));
    T.check("DroidCommand confirmation uses the list used for its system block", main.contains("Memory.block(selectedMemory)") && main.contains("Memory.reviewPreview(selectedMemory)"));
    T.done();
  }
}
