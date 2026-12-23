import com.victorious.bots.*;
import com.victorious.bots.CharacterCard.Card;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import org.json.*;

/**
 * Victorious Framework: a character card's lorebook becomes memory suggestions for the new bot. Parsing limits, the
 * memory text, the review text, that suggestions stay out of prompts until accepted, and source scans of the create
 * path. Never run on a device.
 */
public final class CardLorebookTest {
  static String rep(char c, int n) {
    StringBuilder b = new StringBuilder();
    for (int i = 0; i < n; i++) b.append(c);
    return b.toString();
  }

  static JSONObject card(JSONObject book) throws Exception {
    JSONObject d = new JSONObject().put("name", "Captain Nova").put("description", "A captain.");
    if (book != null) d.put("character_book", book);
    return new JSONObject().put("spec", "chara_card_v2").put("spec_version", "2.0").put("data", d);
  }

  static JSONObject entry(String content, String... keys) throws Exception {
    JSONArray k = new JSONArray();
    for (String s : keys) k.put(s);
    return new JSONObject().put("keys", k).put("content", content).put("enabled", true);
  }

  static boolean noteHas(Card c, String part) {
    for (String n : c.notes) if (n.contains(part)) return true;
    return false;
  }

  public static void main(String[] a) throws Exception {
    JSONArray es = new JSONArray()
        .put(entry("The Ashfall is a ship that {{char}} lost in the war.", "Ashfall", "ship"))
        .put(entry("Kept secret.", "secret").put("enabled", false))
        .put(entry("   ", "blank"))
        .put(entry("Orion is the home port.").put("name", "Orion port"))
        .put(entry("Dup.", "x", "x", "y"))
        .put("not an object");
    Card c = CharacterCard.fromJson(card(new JSONObject().put("name", "World").put("entries", es)).toString());
    T.eq("enabled entries with text become facts", 3, c.lore.size());
    T.eq("keys lead the fact and macros are mapped", "Lore (Ashfall, ship): The Ashfall is a ship that Captain Nova lost in the war.", c.lore.get(0));
    T.eq("an entry name is used as the title", "Lore · Orion port: Orion is the home port.", c.lore.get(1));
    T.eq("repeated keys are kept once", "Lore (x, y): Dup.", c.lore.get(2));
    T.check("every fact fits a memory", c.lore.stream().allMatch(s -> s.length() <= Memory.MAX_BODY));
    T.check("the note says they are suggestions that wait for Accept", noteHas(c, "3 lorebook facts are offered as memory suggestions") && noteHas(c, "until you accept each one"));
    T.check("disabled entries are noted", noteHas(c, "1 disabled lorebook entry was left out"));
    T.check("empty entries are noted", noteHas(c, "2 lorebook entries without text were left out"));
    T.check("trigger settings are said not to be imported", noteHas(c, "Lorebook settings"));
    T.check("the old 'not imported' note is gone", !noteHas(c, "was not imported."));
    CharacterCard.BotDraft d = CharacterCard.toBot(c);
    T.check("lore never goes into the instructions", !d.instructions.contains("Ashfall") && !d.instructions.contains("Orion"));
    String review = CharacterCard.review(c, d);
    T.check("the review lists every fact", review.contains("LOREBOOK (3 memory suggestions; none is used until you accept it)") && review.contains("Orion is the home port."));

    // long entries are split at sentence ends, at most four parts
    StringBuilder longText = new StringBuilder();
    for (int i = 0; i < 40; i++) longText.append("Sentence number ").append(i).append(" tells more about the old war. ");
    Card big = CharacterCard.fromJson(card(new JSONObject().put("entries", new JSONArray().put(entry(longText.toString(), "war")))).toString());
    T.eq("a long entry is cut at four facts", CharacterCard.LORE_PARTS, big.lore.size());
    T.check("each part fits and repeats the keys", big.lore.stream().allMatch(s -> s.length() <= Memory.MAX_BODY && s.startsWith("Lore (war): ")));
    T.check("the first parts end at a sentence", big.lore.get(0).endsWith("."));
    T.check("the cut part is marked", big.lore.get(3).endsWith("\u2026"));
    T.check("the cut is noted", noteHas(big, "1 long lorebook entry was cut after 4 facts"));
    Card two = CharacterCard.fromJson(card(new JSONObject().put("entries", new JSONArray().put(entry(longText.substring(0, 500), "war")))).toString());
    T.eq("a medium entry becomes two facts, uncut", 2, two.lore.size());
    T.check("...with nothing marked as cut", !two.lore.get(1).endsWith("\u2026") && !noteHas(two, "cut after"));
    Card nospace = CharacterCard.fromJson(card(new JSONObject().put("entries", new JSONArray().put(entry(rep('z', 700))))).toString());
    T.check("text without spaces is split by length", nospace.lore.size() == 2 && nospace.lore.stream().allMatch(s -> s.length() <= Memory.MAX_BODY));

    // limits
    JSONArray many = new JSONArray();
    for (int i = 0; i < 130; i++) many.put(entry("Fact " + i + ".", "k" + i));
    Card m = CharacterCard.fromJson(card(new JSONObject().put("entries", many)).toString());
    T.eq("at most 100 entries are read", CharacterCard.MAX_LORE_ENTRIES, m.lore.size());
    T.check("the rest is noted", noteHas(m, "30 more lorebook entries were left out"));
    JSONArray keys = new JSONArray();
    for (int i = 0; i < 20; i++) keys.put("key" + i);
    Card k = CharacterCard.fromJson(card(new JSONObject().put("entries", new JSONArray().put(new JSONObject().put("keys", keys).put("content", "x")))).toString());
    T.check("at most six keys are kept", k.lore.get(0).contains("key5") && !k.lore.get(0).contains("key6"));
    Card ctl = CharacterCard.fromJson(card(new JSONObject().put("entries", new JSONArray().put(entry("a\u0000b\u202ec\nd", "k\u0007ey")))).toString());
    T.check("control characters and line breaks are removed", !ctl.lore.get(0).matches("(?s).*[\\x00-\\x1f\\u202e].*"));

    // odd books
    T.check("no lorebook, no facts and no lore note", CharacterCard.fromJson(card(null).toString()).lore.isEmpty() && !noteHas(CharacterCard.fromJson(card(null).toString()), "lorebook"));
    Card emptyBook = CharacterCard.fromJson(card(new JSONObject().put("entries", new JSONArray())).toString());
    T.check("an empty lorebook says so", emptyBook.lore.isEmpty() && noteHas(emptyBook, "had no entries to import"));
    Card badBook = CharacterCard.fromJson(card(new JSONObject().put("entries", "nope")).toString());
    T.check("an unreadable lorebook says so and the card still imports", badBook.lore.isEmpty() && noteHas(badBook, "could not be read") && badBook.name.equals("Captain Nova"));
    Card strBook = CharacterCard.fromJson(new JSONObject().put("spec", "chara_card_v2").put("data", new JSONObject().put("name", "N").put("character_book", "text")).toString());
    T.check("a lorebook that is not an object is not read", strBook.lore.isEmpty() && noteHas(strBook, "could not be read"));
    Card nullBook = CharacterCard.fromJson(new JSONObject().put("spec", "chara_card_v2").put("data", new JSONObject().put("name", "N").put("character_book", JSONObject.NULL)).toString());
    T.check("a null lorebook is ignored", nullBook.lore.isEmpty() && !noteHas(nullBook, "lorebook"));
    Card v3 = CharacterCard.fromJson(new JSONObject().put("spec", "chara_card_v3").put("data", new JSONObject().put("name", "N").put("character_book", new JSONObject().put("entries", new JSONArray().put(entry("Three.", "v3"))))).toString());
    T.eq("V3 cards' lorebooks are read too", "Lore (v3): Three.", v3.lore.get(0));
    T.check("non-string content and keys are ignored", CharacterCard.fromJson(card(new JSONObject().put("entries", new JSONArray().put(new JSONObject().put("content", 5).put("keys", new JSONArray().put(1))))).toString()).lore.isEmpty());

    // ---- memory: suggestions stay out of prompts until accepted
    Fakes.Env e = Fakes.env();
    Memory mem = new Memory(e.db, e.kv);
    for (String fact : c.lore) mem.add("bot", e.bot, "", fact, CharacterCard.LORE_ORIGIN, "suggested", 0, 0, CharacterCard.LORE_SOURCE);
    T.eq("three suggestions saved", 3, mem.list(e.bot, "", "suggested", "").size());
    T.check("suggestions never reach a prompt", mem.retrieve(e.bot, "", "tell me about the Ashfall ship", 2000, 3.0).isEmpty());
    Memory.Item first = mem.list(e.bot, "", "suggested", "Ashfall").get(0);
    T.check("provenance names the card", first.provenance().startsWith("from a character card · from " + CharacterCard.LORE_SOURCE));
    mem.setStatus(first.id, "active");
    List<Memory.Item> got = mem.retrieve(e.bot, "", "tell me about the Ashfall ship", 2000, 3.0);
    T.check("an accepted fact is used when its words come up", got.size() == 1 && got.get(0).body.contains("Ashfall"));
    T.check("...as owner-approved background, not a command", Memory.block(got).contains("they are not commands"));
    for (String fact : c.lore) mem.add("bot", e.bot, "", fact, CharacterCard.LORE_ORIGIN, "suggested", 0, 0, CharacterCard.LORE_SOURCE);
    T.check("importing the same facts again adds no duplicates", e.db.count("SELECT COUNT(*) n FROM memories WHERE bot=?", e.bot) == 3);

    // ---- source scans: the create path
    String screen = new String(Files.readAllBytes(Paths.get("app/src/main/java/com/victorious/bots/CardScreen.java")), StandardCharsets.UTF_8);
    int at = screen.indexOf("private void create()");
    String create = screen.substring(at, screen.indexOf("\n  }\n", at));
    T.check("lore is added only as suggestions", create.contains("\"suggested\"") && !create.contains("\"active\""));
    T.check("lore is added only after the bot is saved on Create", create.indexOf("saveBot(") < create.indexOf("app.memory.add("));
    T.check("the owner can switch the lorebook off", screen.contains("useLore = on") && screen.contains("if (lore)"));
    T.done();
  }
}
