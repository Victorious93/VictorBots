import com.victorious.bots.*;
import com.victorious.bots.ModelSettings.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import org.json.*;

/**
 * Victorious Framework: per-bot model settings. Parsing and clamping, storage, the /chat/completions request body
 * (fields absent by default, present when set), export and import, clone, editor draft, migration v9→v10, and source
 * scans that keep them away from DroidCommand. Never run on a device.
 */
public final class ModelSettingsTest {
  static final String SRC = "app/src/main/java/com/victorious/bots/";
  static final String[] KEYS = {"temperature", "top_p", "max_tokens", "presence_penalty", "frequency_penalty"};

  static String read(String p) throws Exception {
    return new String(Files.readAllBytes(Paths.get(p)), StandardCharsets.UTF_8);
  }

  static String code(String s) {
    return s.replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("//[^\\n]*", "");
  }

  static String err(String... texts) {
    try {
      ModelSettings.parse(texts);
      return null;
    } catch (IllegalArgumentException e) {
      return e.getMessage();
    }
  }

  static JSONObject body(ModelSettings s) throws Exception {
    Provider.Cfg c = new Provider.Cfg();
    c.model = "m1";
    if (s != null) c.settings = s;
    List<Rules.Turn> turns = new ArrayList<>();
    turns.add(new Rules.Turn("user", "hi"));
    return Provider.requestJson(c, turns, false);
  }

  public static void main(String[] a) throws Exception {
    // ---- request body: absent by default
    JSONObject plain = body(null);
    boolean none = true;
    for (String k : KEYS) if (plain.has(k)) none = false;
    T.check("no model setting is sent by default", none);
    T.check("default request keeps model and messages", plain.getString("model").equals("m1") && plain.getJSONArray("messages").length() == 1 && !plain.getBoolean("stream"));
    T.check("explicit NONE sends nothing", body(ModelSettings.NONE).length() == plain.length());
    T.check("empty stored value sends nothing", body(ModelSettings.fromJson("")).length() == plain.length());

    // ---- present when set
    ModelSettings.Parsed p = ModelSettings.parse("0.7", "0.9", "1024", "0.5", "-0.5");
    T.check("in-range values need no note", p.notes.isEmpty());
    JSONObject full = body(p.settings);
    T.eq("temperature sent", 0.7, full.getDouble("temperature"));
    T.eq("top_p sent", 0.9, full.getDouble("top_p"));
    T.eq("max_tokens sent as a whole number", "1024", String.valueOf(full.get("max_tokens")));
    T.check("max_tokens is an integer in JSON", full.toString().contains("\"max_tokens\":1024") && !full.toString().contains("1024.0"));
    T.eq("presence_penalty sent", 0.5, full.getDouble("presence_penalty"));
    T.eq("frequency_penalty sent", -0.5, full.getDouble("frequency_penalty"));
    JSONObject one = body(ModelSettings.parse("", "", "256").settings);
    T.check("only the set field is sent", one.has("max_tokens") && !one.has("temperature") && !one.has("top_p") && !one.has("presence_penalty") && !one.has("frequency_penalty"));
    T.check("zero is a real value, not default", body(ModelSettings.parse("0").settings).has("temperature") && body(ModelSettings.parse("0").settings).getDouble("temperature") == 0.0);
    Provider.Cfg rc = new Provider.Cfg();
    rc.model = "m";
    rc.reasoning = "low";
    rc.settings = ModelSettings.parse("1").settings;
    JSONObject both = Provider.requestJson(rc, new ArrayList<Rules.Turn>(Collections.singletonList(new Rules.Turn("user", "x"))), true);
    T.check("reasoning and streaming options unchanged", both.getString("reasoning_effort").equals("low") && both.getBoolean("stream") && both.has("stream_options") && both.getDouble("temperature") == 1.0);

    // ---- clamping and rounding
    ModelSettings.Parsed c = ModelSettings.parse("5", "-1", "999999999", "3", "-3");
    T.eq("temperature clamped to 2", 2.0, c.settings.get(Field.TEMPERATURE));
    T.eq("top_p clamped to 0", 0.0, c.settings.get(Field.TOP_P));
    T.eq("max_tokens clamped to 200000", 200000.0, c.settings.get(Field.MAX_TOKENS));
    T.eq("presence clamped to 2", 2.0, c.settings.get(Field.PRESENCE_PENALTY));
    T.eq("frequency clamped to -2", -2.0, c.settings.get(Field.FREQUENCY_PENALTY));
    T.eq("each clamp is noted", 5, c.notes.size());
    T.check("note says the new value and range", c.notes.get(0).equals("Temperature was set to 2 (allowed: 0 to 2)."));
    JSONObject cb = body(c.settings);
    T.check("clamped values are what is sent", cb.getDouble("temperature") == 2.0 && cb.getLong("max_tokens") == 200000L && cb.getDouble("frequency_penalty") == -2.0);
    T.eq("max_tokens 0 becomes 1", 1.0, ModelSettings.parse("", "", "0").settings.get(Field.MAX_TOKENS));
    ModelSettings.Parsed rnd = ModelSettings.parse("", "", "10.6");
    T.check("whole number rounded with a note", rnd.settings.get(Field.MAX_TOKENS) == 11.0 && rnd.notes.size() == 1 && rnd.notes.get(0).contains("rounded"));
    T.eq("two decimals kept", 0.12, ModelSettings.parse("0.123").settings.get(Field.TEMPERATURE));
    T.eq("half up", 0.13, ModelSettings.parse("0.125").settings.get(Field.TEMPERATURE));
    T.check("blank and spaces are provider default", ModelSettings.parse("", "  ", null).settings.isDefault());
    T.eq("unicode minus accepted", -1.0, ModelSettings.parse("", "", "", "\u22121").settings.get(Field.PRESENCE_PENALTY));
    T.eq("decimal comma accepted", 0.7, ModelSettings.parse("0,7").settings.get(Field.TEMPERATURE));
    T.eq("leading dot accepted", 0.5, ModelSettings.parse(".5").settings.get(Field.TEMPERATURE));

    // ---- invalid text refuses the save
    for (String bad : new String[] {"abc", "1e5", "NaN", "Infinity", "--1", "0x10", "1.2.3", "1 2", "", "+"}) {
      if (bad.isEmpty()) continue;
      String m = err(bad);
      T.check("not a number refused: " + bad, m != null && m.startsWith("Temperature must be a number from 0 to 2"));
    }
    T.check("refusal names the field", err("", "", "lots").startsWith("Max reply tokens must be a number from 1 to 200000"));
    T.check("over-long text refused", err("0.0000000000000000000000001") != null);

    // ---- stored JSON
    T.eq("toJson empty for defaults", "", ModelSettings.NONE.toJson());
    String js = p.settings.toJson();
    ModelSettings back = ModelSettings.fromJson(js);
    T.eq("stored round trip", js, back.toJson());
    T.check("stored JSON holds only set keys", new JSONObject(ModelSettings.parse("0.3").settings.toJson()).length() == 1);
    ModelSettings hostile = ModelSettings.fromJson("{\"temperature\":\"hot\",\"top_p\":true,\"max_tokens\":1e12,\"presence_penalty\":-99,\"x\":1,\"frequency_penalty\":null}");
    T.check("wrong types ignored", hostile.get(Field.TEMPERATURE) == null && hostile.get(Field.TOP_P) == null && hostile.get(Field.FREQUENCY_PENALTY) == null);
    T.check("stored values clamped", hostile.get(Field.MAX_TOKENS) == 200000.0 && hostile.get(Field.PRESENCE_PENALTY) == -2.0);
    T.check("unknown keys dropped", !hostile.toJson().contains("\"x\""));
    T.check("broken JSON is default", ModelSettings.fromJson("{not json").isDefault() && ModelSettings.fromJson("[1]").isDefault() && ModelSettings.fromJson(null).isDefault());
    StringBuilder big = new StringBuilder("{\"temperature\":1,\"pad\":\"");
    for (int i = 0; i < 3000; i++) big.append('x');
    big.append("\"}");
    T.check("over-long stored value is default", ModelSettings.fromJson(big.toString()).isDefault());
    T.eq("summary default", "Provider default", ModelSettings.NONE.summary());
    T.eq("summary set", "temperature 0.7 \u00b7 max_tokens 1024", ModelSettings.parse("0.7", "", "1024").settings.summary());
    T.eq("editor text", "0.7", p.settings.text(Field.TEMPERATURE));
    T.eq("editor text whole", "1024", p.settings.text(Field.MAX_TOKENS));
    T.eq("editor text blank", "", ModelSettings.NONE.text(Field.TOP_P));
    T.eq("with() clears on null", "", p.settings.with(Field.TEMPERATURE, null).with(Field.TOP_P, null).with(Field.MAX_TOKENS, null).with(Field.PRESENCE_PENALTY, null).with(Field.FREQUENCY_PENALTY, null).toJson());
    T.check("with() does not change the original", p.settings.get(Field.TEMPERATURE) == 0.7);

    // ---- database, export, import, clone, migration
    Fakes.Env e = Fakes.env();
    T.check("fresh bots have sampling", e.db.rows("PRAGMA table_info(bots)").stream().anyMatch(r -> r.optString("name").equals("sampling")));
    T.check("existing bot defaults to provider default", ModelSettings.forBot(e.db, e.bot).isDefault());
    T.check("missing bot is default", ModelSettings.forBot(e.db, 999999).isDefault() && ModelSettings.forBot(e.db, 0).isDefault());
    e.db.update("UPDATE bots SET sampling=? WHERE id=?", ModelSettings.parse("0.4", "", "512").settings.toJson(), e.bot);
    T.eq("forBot reads the bot", 0.4, ModelSettings.forBot(e.db, e.bot).get(Field.TEMPERATURE));
    JSONObject exp = Backup.export(e.db);
    JSONObject eb = null;
    for (int i = 0; i < exp.getJSONArray("bots").length(); i++) {
      JSONObject o = exp.getJSONArray("bots").getJSONObject(i);
      if (o.has("sampling")) eb = o;
    }
    T.check("export includes set model settings", eb != null && eb.getJSONObject("sampling").getDouble("temperature") == 0.4 && eb.getJSONObject("sampling").getLong("max_tokens") == 512);
    int withSampling = 0;
    for (int i = 0; i < exp.getJSONArray("bots").length(); i++) if (exp.getJSONArray("bots").getJSONObject(i).has("sampling")) withSampling++;
    T.eq("bots on provider default export no sampling", 1, withSampling);
    // import into a fresh database: values kept; hostile values clamped
    eb.getJSONObject("sampling").put("top_p", 7).put("bogus", "x");
    JdbcDb target = new JdbcDb("jdbc:sqlite::memory:");
    target.exec("PRAGMA foreign_keys=OFF");
    target.tx(() -> { Migrations.upgrade(target, 0); return null; });
    target.exec("PRAGMA foreign_keys=ON");
    Seeds.profiles(target);
    Backup.Preview ap = Backup.apply(target, exp.toString(), Backup.OnConflict.SKIP);
    T.check("import applied", ap.errors.isEmpty());
    JSONObject imp = target.one("SELECT sampling FROM bots WHERE name=?", eb.getString("name"));
    ModelSettings is = ModelSettings.fromJson(imp.optString("sampling"));
    T.check("import keeps settings", is.get(Field.TEMPERATURE) == 0.4 && is.get(Field.MAX_TOKENS) == 512.0);
    T.check("import clamps and drops unknown keys", is.get(Field.TOP_P) == 1.0 && !imp.optString("sampling").contains("bogus"));
    T.check("imported bots without settings stay default", target.count("SELECT COUNT(*) n FROM bots WHERE sampling!=''") == 1);
    long copy = PackLineage.copy(e.db, e.bot, PackLineage.KIND_CLONE);
    T.eq("clone copies model settings", 0.4, ModelSettings.forBot(e.db, copy).get(Field.TEMPERATURE));

    JdbcDb v9 = new JdbcDb("jdbc:sqlite::memory:");
    v9.exec("PRAGMA foreign_keys=OFF");
    v9.tx(() -> { Migrations.run(v9, Migrations.v1()); Migrations.run(v9, Migrations.v2()); Migrations.run(v9, Migrations.v3()); Migrations.run(v9, Migrations.v4()); Migrations.run(v9, Migrations.v5()); Migrations.run(v9, Migrations.v6()); Migrations.run(v9, Migrations.v7()); Migrations.run(v9, Migrations.v8()); Migrations.run(v9, Migrations.v9()); return null; });
    long b9 = v9.insert("INSERT INTO bots(name,description,instructions,avatar,uid,model,dca_model) VALUES('Nine','d','keep v9','x','u9','m9','openai:gpt')");
    v9.tx(() -> { Migrations.upgrade(v9, 9); return null; });
    v9.exec("PRAGMA foreign_keys=ON");
    JSONObject r9 = v9.one("SELECT * FROM bots WHERE id=?", b9);
    T.check("v9 bot kept", r9.optString("instructions").equals("keep v9") && r9.optString("model").equals("m9") && r9.optString("dca_model").equals("openai:gpt"));
    T.eq("v9 bot gains empty sampling (provider default)", "", r9.optString("sampling"));
    T.eq("v10 upgrade and fresh install give bots the same columns", e.db.rows("PRAGMA table_info(bots)").size(), v9.rows("PRAGMA table_info(bots)").size());
    T.check("v10 is a single additive step", Migrations.v10().size() == 1 && Migrations.v10().get(0).equals("ALTER TABLE bots ADD COLUMN sampling TEXT NOT NULL DEFAULT ''"));
    T.eq("schema version", 10, Migrations.VERSION);

    // ---- editor draft
    EditorDraft d = new EditorDraft(5, "n", "d", "a", "i", "p", 0, "m", "", "", "", new String[] {"0.7", "", "99999999", "x", null});
    EditorDraft dr = EditorDraft.fromJson(d.toJson());
    T.check("draft keeps raw setting text", dr != null && dr.sampling[0].equals("0.7") && dr.sampling[2].equals("99999999") && dr.sampling[3].equals("x") && dr.sampling[4].equals(""));
    EditorDraft old = new EditorDraft(5, "n", "d", "a", "i", "p", 0, "m", "", "", "");
    T.check("draft without settings is blank", old.sampling.length == 5 && String.join("", old.sampling).isEmpty());
    T.check("older draft JSON still reads", EditorDraft.fromJson("{\"v\":1,\"bot\":5,\"name\":\"n\"}").sampling[1].equals(""));

    // ---- source scans
    String gw = code(read(SRC + "Gateway.java")), dca = read(SRC + "DcaBridge.java"), main = read(SRC + "MainActivity.java"), prov = code(read(SRC + "Provider.java"));
    T.check("gateway applies the bot's settings to HTTPS requests", gw.contains("cfg.settings = ModelSettings.forBot(db, r.botId);"));
    T.check("gateway refuses DroidCommand before building a provider config", gw.indexOf("Policy.Kind.DROIDCOMMAND") < gw.indexOf("cfg.settings"));
    boolean dcaClean = !dca.contains("ModelSettings") && !dca.contains("sampling");
    for (String k : KEYS) if (dca.contains(k)) dcaClean = false;
    T.check("DroidCommand request never carries model settings", dcaClean);
    T.check("provider builds the body in one place", prov.contains("JSONObject req = requestJson(cfg, turns, stream);") && prov.contains("cfg.settings.applyTo(req)"));
    T.check("editor shows Set by DroidCommand", main.contains("Set by DroidCommand: this bot's provider is DroidCommand, so these values are not sent."));
    T.check("editor parses before saving anything", main.indexOf("ModelSettings.parse(sampTexts.get())") < main.indexOf("long saved = app.store.saveBot(") && main.indexOf("ModelSettings.parse(sampTexts.get())") > 0);
    T.check("editor saves normalized JSON", main.contains("sampling=? WHERE id=?") && main.contains("settings.settings.toJson()"));
    T.check("editor tells about clamping", main.contains("\"Model settings adjusted\""));
    T.check("settings fields are described", main.contains("samp[i].setContentDescription("));
    T.done();
  }
}
