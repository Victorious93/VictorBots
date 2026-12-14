import com.victorious.bots.CharacterCard;
import com.victorious.bots.CharacterCard.*;
import com.victorious.bots.Rules;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.Base64;
import java.util.zip.CRC32;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Victorious Framework: character card import. Pure-Java checks of the card parser (JSON V1/V2/V3, PNG tEXt/iTXt),
 * hostile inputs, the bot mapping and macros, plus source scans of the import screen. The screen was never run on a
 * device.
 */
public final class CharacterCardTest {
  static final String SRC = "app/src/main/java/com/victorious/bots/";

  static String read(String p) throws Exception {
    return new String(Files.readAllBytes(Paths.get(p)), StandardCharsets.UTF_8);
  }

  static String code(String s) {
    return s.replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("//[^\\n]*", "");
  }

  static String rep(char c, int n) {
    StringBuilder b = new StringBuilder();
    for (int i = 0; i < n; i++) b.append(c);
    return b.toString();
  }

  static byte[] u32(long v) {
    return new byte[] {(byte) (v >>> 24), (byte) (v >>> 16), (byte) (v >>> 8), (byte) v};
  }

  static byte[] chunk(String type, byte[] data) throws Exception {
    ByteArrayOutputStream o = new ByteArrayOutputStream();
    o.write(u32(data.length));
    byte[] t = type.getBytes(StandardCharsets.ISO_8859_1);
    o.write(t);
    o.write(data);
    CRC32 crc = new CRC32();
    crc.update(t);
    crc.update(data);
    o.write(u32(crc.getValue()));
    return o.toByteArray();
  }

  static final byte[] SIG = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n'};

  static byte[] ihdr() throws Exception {
    ByteArrayOutputStream d = new ByteArrayOutputStream();
    d.write(u32(1));
    d.write(u32(1));
    d.write(new byte[] {8, 6, 0, 0, 0});
    return chunk("IHDR", d.toByteArray());
  }

  static byte[] text(String keyword, String value) throws Exception {
    ByteArrayOutputStream d = new ByteArrayOutputStream();
    d.write(keyword.getBytes(StandardCharsets.ISO_8859_1));
    d.write(0);
    d.write(value.getBytes(StandardCharsets.ISO_8859_1));
    return chunk("tEXt", d.toByteArray());
  }

  static byte[] itxt(String keyword, String value, int compressed) throws Exception {
    ByteArrayOutputStream d = new ByteArrayOutputStream();
    d.write(keyword.getBytes(StandardCharsets.ISO_8859_1));
    d.write(new byte[] {0, (byte) compressed, 0, 0, 0});
    d.write(value.getBytes(StandardCharsets.UTF_8));
    return chunk("iTXt", d.toByteArray());
  }

  static byte[] png(byte[]... chunks) throws Exception {
    ByteArrayOutputStream o = new ByteArrayOutputStream();
    o.write(SIG);
    o.write(ihdr());
    for (byte[] c : chunks) o.write(c);
    o.write(chunk("IEND", new byte[0]));
    return o.toByteArray();
  }

  static String b64(String json) {
    return Base64.getEncoder().encodeToString(json.getBytes(StandardCharsets.UTF_8));
  }

  static String err(Thrower t) {
    try {
      t.run();
      return null;
    } catch (CardException e) {
      return e.getMessage();
    } catch (Throwable e) {
      return "UNEXPECTED " + e.getClass().getSimpleName();
    }
  }

  interface Thrower {
    void run() throws Exception;
  }

  static boolean plainError(String m) {
    return m != null && !m.startsWith("UNEXPECTED") && m.length() > 10 && m.length() < 300;
  }

  static JSONObject v2() throws Exception {
    JSONObject d = new JSONObject()
        .put("name", "Captain Nova")
        .put("description", "{{char}} is a starship captain who helps {{user}}.")
        .put("personality", "Brave, dry humour.")
        .put("scenario", "On the bridge of the Victory.")
        .put("first_mes", "Welcome aboard, {{user}}. I am {{char}}.")
        .put("mes_example", "<START>\n{{user}}: Hi\n{{char}}: Report!")
        .put("system_prompt", "Write in short lines. {{original}}")
        .put("post_history_instructions", "Never break character.")
        .put("creator_notes", "A friendly sci-fi captain.")
        .put("tags", new JSONArray().put("sci-fi").put("captain").put("sci-fi"))
        .put("creator", "Don")
        .put("character_version", "1.2")
        .put("alternate_greetings", new JSONArray().put("Hello again, {{user}}."))
        .put("extensions", new JSONObject());
    return new JSONObject().put("spec", "chara_card_v2").put("spec_version", "2.0").put("data", d);
  }

  public static void main(String[] a) throws Exception {
    // ---- V2 JSON
    Card c = CharacterCard.fromJson(v2().toString());
    T.eq("v2 name", c.name, "Captain Nova");
    T.check("v2 fields read", c.personality.equals("Brave, dry humour.") && c.scenario.startsWith("On the bridge") && c.postHistory.equals("Never break character."));
    T.eq("v2 tags de-duplicated", c.tags.size(), 2);
    T.eq("v2 creator", c.creator, "Don");
    T.eq("v2 version", c.version, "1.2");
    T.eq("v2 alternate greetings", c.alternateGreetings.size(), 1);
    BotDraft d = CharacterCard.toBot(c);
    T.eq("draft name", d.name, "Captain Nova");
    T.eq("draft symbol default", d.symbol, CharacterCard.SYMBOL);
    T.check("{{char}} becomes the name", d.instructions.contains("Captain Nova is a starship captain"));
    T.check("{{user}} becomes the user", d.instructions.contains("helps the user") && d.instructions.contains("Welcome aboard, the user."));
    T.check("no macro left", !d.instructions.contains("{{"));
    T.check("{{original}} removed", !d.instructions.toLowerCase().contains("original}}"));
    String ins = d.instructions;
    int sp = ins.indexOf("## System prompt"), ch = ins.indexOf("## Character"), pe = ins.indexOf("## Personality"), sc = ins.indexOf("## Scenario"),
        op = ins.indexOf("## Opening line"), fi = ins.indexOf("## Final instructions"), ex = ins.indexOf("## Example dialogue");
    T.check("labelled sections in order", sp > 0 && sp < ch && ch < pe && pe < sc && sc < op && op < fi && fi < ex);
    T.check("instructions within app limit", ins.length() <= Rules.MAX_INSTRUCTIONS && !d.instructionsCut);
    T.check("description from creator notes and tags", d.description.contains("A friendly sci-fi captain.") && d.description.contains("Tags: sci-fi, captain") && d.description.contains("by Don"));
    T.check("description within 240", d.description.length() <= CharacterCard.DESCRIPTION_MAX);
    T.check("alternate greeting noted", String.join(" ", d.notes).toLowerCase().contains("alternate greeting"));
    String review = CharacterCard.review(c, d);
    T.check("review shows every field", review.contains("NAME") && review.contains("DESCRIPTION") && review.contains("INSTRUCTIONS") && review.contains("CREATOR NOTES")
        && review.contains("ALTERNATE GREETING 1") && review.contains("Captain Nova") && review.contains("Never break character."));
    // ---- V1 flat and aliases
    Card v1 = CharacterCard.fromJson(new JSONObject().put("name", "Old Bob").put("description", "Plain.").put("first_mes", "Yo").toString());
    T.eq("v1 name", v1.name, "Old Bob");
    T.eq("v1 first_mes", v1.firstMes, "Yo");
    Card alias = CharacterCard.fromJson(new JSONObject().put("char_name", "Alias").put("char_persona", "Calm").put("world_scenario", "Room").put("char_greeting", "Hi").put("example_dialogue", "x").toString());
    T.check("v1 aliases", alias.name.equals("Alias") && alias.description.equals("Calm") && alias.scenario.equals("Room") && alias.firstMes.equals("Hi") && alias.mesExample.equals("x"));
    // ---- V3
    JSONObject v3 = v2();
    v3.put("spec", "chara_card_v3").put("spec_version", "3.0");
    v3.getJSONObject("data").put("assets", new JSONArray().put(new JSONObject().put("type", "icon"))).put("group_only_greetings", new JSONArray().put("g"));
    v3.getJSONObject("data").put("character_book", new JSONObject().put("entries", new JSONArray()));
    Card c3 = CharacterCard.fromJson(v3.toString());
    T.eq("v3 name", c3.name, "Captain Nova");
    T.check("v3 leftovers noted", c3.notes.size() >= 2);
    // ---- JSON errors
    T.check("malformed JSON plain error", plainError(err(() -> CharacterCard.fromJson("{\"name\": "))));
    T.check("not an object", plainError(err(() -> CharacterCard.fromJson("[1,2]"))));
    T.check("empty text", plainError(err(() -> CharacterCard.fromJson("   "))));
    T.check("unknown spec rejected", plainError(err(() -> CharacterCard.fromJson("{\"spec\":\"chara_card_v9\",\"data\":{\"name\":\"x\"}}"))));
    T.check("v2 without data rejected", plainError(err(() -> CharacterCard.fromJson("{\"spec\":\"chara_card_v2\"}"))));
    T.check("missing name rejected", plainError(err(() -> CharacterCard.fromJson("{\"spec\":\"chara_card_v2\",\"data\":{\"description\":\"x\"}}"))));
    T.check("blank name rejected", plainError(err(() -> CharacterCard.fromJson("{\"name\":\"  \\u0000 \"}"))));
    T.check("deep nesting rejected", plainError(err(() -> CharacterCard.fromJson(rep('[', 5000) + rep(']', 5000)))));
    T.check("very deep nesting no crash", plainError(err(() -> CharacterCard.fromJson("{\"name\":\"x\",\"a\":" + rep('[', 200000) + "}"))));
    T.check("oversized JSON rejected", plainError(err(() -> CharacterCard.fromJson("{\"name\":\"" + rep('a', CharacterCard.MAX_JSON + 10) + "\"}"))));
    T.check("brackets inside strings don't count as depth", err(() -> CharacterCard.fromJson(new JSONObject().put("name", "B").put("description", rep('[', 500)).toString())) == null);
    // ---- control characters and names
    Card cc = CharacterCard.fromJson(new JSONObject().put("name", "Ev\u0007il\u202e Na\nme").put("description", "a\u0000b\u001bc\tok\nline").toString());
    T.check("control characters stripped from name", !cc.name.matches("(?s).*[\\x00-\\x1f\\u202e].*"));
    T.check("control characters stripped from fields", !cc.description.contains("\u0000") && !cc.description.contains("\u001b"));
    T.check("newlines kept in fields", cc.description.contains("\n"));
    Card ln = CharacterCard.fromJson(new JSONObject().put("name", rep('N', 500)).toString());
    T.check("long name cut to 80", ln.name.length() <= CharacterCard.NAME_MAX);
    // ---- huge fields
    JSONObject huge = new JSONObject().put("name", "Huge").put("description", rep('d', 100_000)).put("personality", rep('p', 20_000)).put("mes_example", rep('e', 20_000));
    for (int i = 0; i < 60; i++) huge.append("tags", "tag" + i + rep('t', 80));
    Card hc = CharacterCard.fromJson(huge.toString());
    T.check("field cut at FIELD_MAX", hc.description.length() <= CharacterCard.FIELD_MAX && !hc.notes.isEmpty());
    T.check("tags limited", hc.tags.size() <= CharacterCard.MAX_TAGS);
    T.check("each tag limited", hc.tags.stream().allMatch(x -> x.length() <= CharacterCard.TAG_MAX));
    BotDraft hd = CharacterCard.toBot(hc);
    T.check("huge card instructions capped at the app limit", hd.instructions.length() <= Rules.MAX_INSTRUCTIONS);
    T.check("truncation flagged", hd.instructionsCut);
    T.check("visible truncation notice in instructions", hd.instructions.contains("[Imported card cut here"));
    T.check("truncation noted for review", String.join(" ", hd.notes).toLowerCase().contains("cut"));
    T.check("huge description within 240", hd.description.length() <= CharacterCard.DESCRIPTION_MAX);
    JSONObject greet = new JSONObject().put("name", "G");
    for (int i = 0; i < 80; i++) greet.append("alternate_greetings", rep('g', 5000));
    Card gc = CharacterCard.fromJson(greet.toString());
    T.check("alternate greetings limited", gc.alternateGreetings.size() <= CharacterCard.MAX_GREETINGS);
    T.check("review stays bounded", CharacterCard.review(gc, CharacterCard.toBot(gc)).length() < 200_000);
    T.check("empty card still makes a description", CharacterCard.toBot(CharacterCard.fromJson("{\"name\":\"E\"}")).description.length() > 0);
    // ---- macros
    T.eq("macro variants", CharacterCard.macros("{{ CHAR }} & {{User}} & <BOT> & <USER>", "Z"), "Z & the user & Z & the user");
    // ---- PNG cards
    String json = v2().toString();
    Card pc = CharacterCard.fromFile(png(text("chara", b64(json))));
    T.eq("png tEXt chara", pc.name, "Captain Nova");
    T.check("isPng", CharacterCard.isPng(png()) && !CharacterCard.isPng("{}".getBytes(StandardCharsets.UTF_8)));
    JSONObject v3n = new JSONObject(json).put("spec", "chara_card_v3");
    v3n.getJSONObject("data").put("name", "Nova Three");
    T.eq("ccv3 preferred over chara", CharacterCard.fromFile(png(text("chara", b64(json)), text("ccv3", b64(v3n.toString())))).name, "Nova Three");
    T.eq("png iTXt chara", CharacterCard.fromFile(png(itxt("chara", b64(json), 0))).name, "Captain Nova");
    T.check("compressed iTXt plain error", plainError(err(() -> CharacterCard.fromFile(png(itxt("chara", "eJw=", 1))))));
    T.check("png without card plain error", plainError(err(() -> CharacterCard.fromFile(png(text("Comment", "hello"))))));
    T.check("png without card mentions chara", String.valueOf(err(() -> CharacterCard.fromFile(png()))).contains("chara"));
    T.check("bad base64 plain error", plainError(err(() -> CharacterCard.fromFile(png(text("chara", "!!!not-base64###"))))));
    T.check("base64 of non-JSON plain error", plainError(err(() -> CharacterCard.fromFile(png(text("chara", b64("hello world")))))));
    T.check("base64 of bad UTF-8 plain error", plainError(err(() -> CharacterCard.fromFile(png(text("chara", Base64.getEncoder().encodeToString(new byte[] {(byte) 0xff, (byte) 0xfe, '{'})))))));
    byte[] full = png(text("chara", b64(json)));
    T.check("truncated png plain error", plainError(err(() -> CharacterCard.fromFile(java.util.Arrays.copyOf(full, full.length - 20)))));
    T.check("truncated mid-chunk plain error", plainError(err(() -> CharacterCard.fromFile(java.util.Arrays.copyOf(full, 40)))));
    T.check("signature only plain error", plainError(err(() -> CharacterCard.fromFile(SIG.clone()))));
    byte[] badSig = full.clone();
    badSig[1] = 'X';
    T.check("bad signature is not taken as PNG", !CharacterCard.isPng(badSig) && plainError(err(() -> CharacterCard.fromFile(badSig))));
    ByteArrayOutputStream liar = new ByteArrayOutputStream();
    liar.write(SIG);
    liar.write(u32(0x7fffffffL));
    liar.write("tEXt".getBytes(StandardCharsets.ISO_8859_1));
    liar.write(new byte[64]);
    T.check("huge chunk length rejected", plainError(err(() -> CharacterCard.fromFile(liar.toByteArray()))));
    ByteArrayOutputStream neg = new ByteArrayOutputStream();
    neg.write(SIG);
    neg.write(u32(0xffffffffL));
    neg.write("tEXt".getBytes(StandardCharsets.ISO_8859_1));
    neg.write(new byte[64]);
    T.check("negative chunk length rejected", plainError(err(() -> CharacterCard.fromFile(neg.toByteArray()))));
    ByteArrayOutputStream past = new ByteArrayOutputStream();
    past.write(SIG);
    past.write(u32(500));
    past.write("tEXt".getBytes(StandardCharsets.ISO_8859_1));
    past.write(new byte[100]);
    T.check("length past end rejected", plainError(err(() -> CharacterCard.fromFile(past.toByteArray()))));
    ByteArrayOutputStream noEnd = new ByteArrayOutputStream();
    noEnd.write(SIG);
    noEnd.write(ihdr());
    noEnd.write(text("chara", b64(json)));
    T.check("no IEND rejected", plainError(err(() -> CharacterCard.fromFile(noEnd.toByteArray()))));
    ByteArrayOutputStream many = new ByteArrayOutputStream();
    many.write(SIG);
    byte[] empty = chunk("abCd", new byte[0]);
    for (int i = 0; i < CharacterCard.MAX_CHUNKS + 10; i++) many.write(empty);
    many.write(chunk("IEND", new byte[0]));
    T.check("too many chunks rejected", plainError(err(() -> CharacterCard.fromFile(many.toByteArray()))));
    ByteArrayOutputStream badType = new ByteArrayOutputStream();
    badType.write(SIG);
    badType.write(chunk("t\u0000Xt", new byte[4]));
    badType.write(chunk("IEND", new byte[0]));
    T.check("bad chunk type rejected", plainError(err(() -> CharacterCard.fromFile(badType.toByteArray()))));
    T.check("tEXt without keyword separator no crash", plainError(err(() -> CharacterCard.fromFile(png(chunk("tEXt", rep('k', 200).getBytes(StandardCharsets.ISO_8859_1)))))));
    T.check("short iTXt no crash", plainError(err(() -> CharacterCard.fromFile(png(chunk("iTXt", "chara\u0000".getBytes(StandardCharsets.ISO_8859_1)))))));
    byte[] afterEnd = png(text("Comment", "x"));
    ByteArrayOutputStream tail = new ByteArrayOutputStream();
    tail.write(afterEnd);
    tail.write(text("chara", b64(json)));
    T.check("chunks after IEND ignored", plainError(err(() -> CharacterCard.fromFile(tail.toByteArray()))));
    byte[] badCrc = full.clone();
    badCrc[badCrc.length - 13] ^= 0x55;
    T.check("bad CRC handled safely", err(() -> CharacterCard.fromFile(badCrc)) == null || plainError(err(() -> CharacterCard.fromFile(badCrc))));
    T.check("oversized file rejected", plainError(err(() -> CharacterCard.fromFile(new byte[CharacterCard.MAX_FILE + 1]))));
    T.check("empty file rejected", plainError(err(() -> CharacterCard.fromFile(new byte[0]))));
    T.eq("json file with BOM", CharacterCard.fromFile(("\uFEFF" + json).getBytes(StandardCharsets.UTF_8)).name, "Captain Nova");
    T.check("binary non-png rejected", plainError(err(() -> CharacterCard.fromFile(new byte[] {(byte) 0xff, (byte) 0xd8, (byte) 0xff, 0, 1}))));
    java.util.Random rnd = new java.util.Random(7);
    boolean fuzzOk = true;
    for (int i = 0; i < 400; i++) {
      byte[] f = full.clone();
      for (int k = 0; k < 6; k++) f[8 + rnd.nextInt(f.length - 8)] = (byte) rnd.nextInt(256);
      String m = err(() -> CharacterCard.fromFile(f));
      if (m != null && m.startsWith("UNEXPECTED")) fuzzOk = false;
      byte[] cut = java.util.Arrays.copyOf(full, rnd.nextInt(full.length));
      String m2 = err(() -> CharacterCard.fromFile(cut));
      if (m2 != null && m2.startsWith("UNEXPECTED")) fuzzOk = false;
    }
    T.check("mutated and cut PNGs never crash", fuzzOk);
    // ---- unique names
    JdbcDb db = new JdbcDb("jdbc:sqlite::memory:");
    db.exec("CREATE TABLE bots(id INTEGER PRIMARY KEY, name TEXT)");
    T.eq("free name kept", CharacterCard.uniqueName(db, "Nova"), "Nova");
    db.insert("INSERT INTO bots(name) VALUES(?)", "Nova");
    T.eq("taken name gets (card)", CharacterCard.uniqueName(db, "Nova"), "Nova (card)");
    db.insert("INSERT INTO bots(name) VALUES(?)", "Nova (card)");
    T.eq("then (card 2)", CharacterCard.uniqueName(db, "Nova"), "Nova (card 2)");
    String longName = rep('L', 80);
    db.insert("INSERT INTO bots(name) VALUES(?)", longName);
    T.check("unique long name within 80", CharacterCard.uniqueName(db, longName).length() <= 80);
    // ---- source scans
    String parser = read(SRC + "CharacterCard.java"), screen = read(SRC + "CardScreen.java"), main = read(SRC + "MainActivity.java");
    String pc2 = code(parser), sc2 = code(screen);
    T.check("parser is pure Java", !parser.contains("android" + "."));
    T.check("no logging of card contents", !pc2.contains("Log.") && !sc2.contains("Log.") && !pc2.contains("System.out") && !pc2.contains("printStackTrace") && !sc2.contains("printStackTrace"));
    T.check("nothing executed", !pc2.contains("Runtime") && !pc2.contains("ProcessBuilder") && !sc2.contains("Runtime") && !sc2.contains("ProcessBuilder") && !sc2.contains("Gateway") && !sc2.contains("DcaExec"));
    T.check("picker is open-document, openable", sc2.contains("ACTION_OPEN_DOCUMENT") && sc2.contains("CATEGORY_OPENABLE"));
    T.check("no lasting or granted access", !sc2.contains("takePersistableUriPermission") && !sc2.contains("FLAG_GRANT_") && !sc2.contains("EXTRA_STREAM") && !code(main).contains("takePersistableUriPermission"));
    T.check("card file read bounded", main.contains("readBoundedBytes(data.getData(), CharacterCard.MAX_FILE)"));
    T.check("bot created only from the Create button", sc2.split("saveBot\\(", -1).length == 2 && sc2.contains("\"Create this bot\", this::create"));
    T.check("onFile does not save", !code(screen.substring(screen.indexOf("void onFile"), screen.indexOf("void onReadFailed"))).contains("save"));
    T.check("avatar is opt-in", sc2.contains("useAvatar = false") && !sc2.contains("useAvatar = true"));
    T.check("avatar goes through the shrinking saver", sc2.contains("saveAvatarBytes(image, id)") && main.contains("void saveAvatarBytes(byte[] bytes, long id)") && main.contains("> 512"));
    T.check("bots list entry", main.contains("\"Import character card…\", () -> go(\"More\", \"cards\", 0)"));
    T.check("bot packs entry", read(SRC + "PackScreens.java").contains("\"Import character card…\", () -> h.go(\"More\", \"cards\", 0)"));
    T.check("more route", read(SRC + "MoreScreens.java").contains("case \"cards\": back(body); cards.render(body); return;"));
    T.check("review text selectable", sc2.contains("CharacterCard.review(card, draft)") && sc2.contains("setTextIsSelectable(true)"));
    T.check("screen English and themed", !sc2.matches("(?s).*0x[Ff][Ff][0-9A-Fa-f]{6}.*") && !sc2.contains("Color.WHITE"));
    T.check("backup still excludes avatars", !code(read(SRC + "Backup.java")).contains("avatar-"));
    T.done();
  }
}
