import com.victorious.bots.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.*;
import org.json.*;

/** Per-bot DroidCommand model choice (roadmap 8b, steps 6-7), built against droidcommand-AI PR #397 (unmerged). */
public final class DcaModelsTest {
  static String S(String s, int n) {
    StringBuilder b = new StringBuilder();
    for (int i = 0; i < n; i++) b.append(s);
    return b.toString();
  }

  static String read(String p) throws Exception {
    return new String(Files.readAllBytes(Paths.get(p)), StandardCharsets.UTF_8);
  }

  static final String GOOD = "{\"v\":1,\"ok\":true,\"models\":[{\"id\":\"local:abc\",\"label\":\"Tiny\",\"provider\":\"local\"},{\"id\":\"openai:gpt-4o-mini\",\"label\":\"gpt-4o-mini (OpenAI)\",\"provider\":\"openai\"}],\"default_id\":\"openai:gpt-4o-mini\"}";

  public static void main(String[] a) throws Exception {
    // ---- request ----
    T.eq("list request is exactly v1 task models", "{\"v\":1,\"task\":\"models\"}", new JSONObject(DcaModels.listRequest()).toString().replace("\"task\":\"models\",\"v\":1", "\"v\":1,\"task\":\"models\""));
    JSONObject lr = new JSONObject(DcaModels.listRequest());
    T.check("list request has no prompt, context or pairing", lr.length() == 2 && lr.getInt("v") == 1 && lr.getString("task").equals("models"));

    // ---- list codec ----
    DcaModels.Listing l = DcaModels.parseList(GOOD);
    T.check("good list is supported", l.supported);
    T.eq("two models", 2, l.models.size());
    T.eq("ids kept exactly", "openai:gpt-4o-mini", l.models.get(1).id);
    T.eq("label kept", "Tiny", l.models.get(0).label);
    T.eq("provider kept", "openai", l.models.get(1).provider);
    T.eq("default id kept", "openai:gpt-4o-mini", l.defaultId);
    T.check("default_id is optional", DcaModels.parseList("{\"v\":1,\"ok\":true,\"models\":[{\"id\":\"x:y\",\"label\":\"L\",\"provider\":\"x\"}]}").defaultId == null);
    T.check("default_id not in the list is ignored", DcaModels.parseList("{\"v\":1,\"ok\":true,\"models\":[{\"id\":\"x:y\",\"label\":\"L\",\"provider\":\"x\"}],\"default_id\":\"z\"}").defaultId == null);
    T.check("default_id of the wrong type is ignored", DcaModels.parseList("{\"v\":1,\"ok\":true,\"models\":[{\"id\":\"x:y\",\"label\":\"L\",\"provider\":\"x\"}],\"default_id\":5}").defaultId == null);
    T.eq("missing label falls back to the id", "x:y", DcaModels.parseList("{\"v\":1,\"ok\":true,\"models\":[{\"id\":\"x:y\"}]}").models.get(0).label);
    T.eq("slash ids are fine and exact", "openrouter:openrouter/free", DcaModels.parseList("{\"v\":1,\"ok\":true,\"models\":[{\"id\":\"openrouter:openrouter/free\",\"label\":\"F\",\"provider\":\"openrouter\"}]}").models.get(0).id);

    // every fallback shape means "not supported", never an exception
    String[] older = {null, "", "not json", "[]", "{}", "{\"v\":2,\"ok\":true,\"models\":[]}", "{\"v\":1,\"ok\":\"yes\",\"models\":[]}",
        "{\"v\":1,\"ok\":false,\"error\":\"bad_request\"}",
        "{\"v\":1,\"ok\":true,\"text\":\"I ignored task models and answered\"}",
        "{\"v\":1,\"ok\":true,\"models\":\"x\"}"};
    for (String o : older) {
      DcaModels.Listing x = DcaModels.parseList(o);
      T.check("older or odd reply is not supported: " + o, !x.supported && x.models.isEmpty() && !x.note.isEmpty());
    }
    DcaModels.Listing none = DcaModels.parseList("{\"v\":1,\"ok\":true,\"models\":[]}");
    T.check("no models is not supported and says so", !none.supported && none.note.contains("no models"));
    T.check("only invalid entries means no models", !DcaModels.parseList("{\"v\":1,\"ok\":true,\"models\":[5,{\"id\":3},{\"id\":\"\"},null]}").supported);

    // bounds
    T.check("oversized reply refused", !DcaModels.parseList("{\"v\":1,\"ok\":true,\"models\":[],\"pad\":\"" + S("x", DcaModels.MAX_REPLY_CHARS) + "\"}").supported);
    JSONArray many = new JSONArray();
    for (int i = 0; i < 200; i++) many.put(new JSONObject().put("id", "p:m" + i).put("label", "M" + i).put("provider", "p"));
    DcaModels.Listing capped = DcaModels.parseList(new JSONObject().put("v", 1).put("ok", true).put("models", many).toString());
    T.eq("model count capped", DcaModels.MAX_MODELS, capped.models.size());
    T.check("cap is reported", capped.truncated);
    T.eq("first models kept in order", "p:m0", capped.models.get(0).id);
    String id160 = S("a", 160), id161 = S("a", 161);
    DcaModels.Listing lim = DcaModels.parseList("{\"v\":1,\"ok\":true,\"models\":[{\"id\":\"" + id160 + "\",\"label\":\"ok\"},{\"id\":\"" + id161 + "\",\"label\":\"too long\"}]}");
    T.eq("id of 160 accepted, 161 dropped", 1, lim.models.size());
    T.check("validId bounds", DcaModels.validId(id160) && !DcaModels.validId(id161) && !DcaModels.validId("") && !DcaModels.validId(null));
    T.check("ids with control characters refused", !DcaModels.validId("a\nb") && !DcaModels.validId("a\u0000b") && !DcaModels.validId("a\u007fb"));
    T.check("ids are not trimmed or rewritten", DcaModels.validId(" spaced ") && DcaModels.parseList("{\"v\":1,\"ok\":true,\"models\":[{\"id\":\" spaced \",\"label\":\"s\"}]}").models.get(0).id.equals(" spaced "));
    T.eq("label is cut to its limit", DcaModels.MAX_LABEL, DcaModels.parseList("{\"v\":1,\"ok\":true,\"models\":[{\"id\":\"a\",\"label\":\"" + S("L", 500) + "\"}]}").models.get(0).label.length());
    T.eq("provider is cut to its limit", DcaModels.MAX_PROVIDER, DcaModels.parseList("{\"v\":1,\"ok\":true,\"models\":[{\"id\":\"a\",\"label\":\"x\",\"provider\":\"" + S("P", 500) + "\"}]}").models.get(0).provider.length());
    T.eq("control characters and bidi marks in labels become plain text", "a b c", DcaModels.parseList("{\"v\":1,\"ok\":true,\"models\":[{\"id\":\"a\",\"label\":\"a\\n\\u202eb\\u0000  c\"}]}").models.get(0).label);
    T.eq("duplicate ids kept once", 1, DcaModels.parseList("{\"v\":1,\"ok\":true,\"models\":[{\"id\":\"a\",\"label\":\"1\"},{\"id\":\"a\",\"label\":\"2\"}]}").models.size());
    T.check("extra fields (keys, endpoints) are never read into a model", !DcaModels.cacheFrom(DcaModels.parseList("{\"v\":1,\"ok\":true,\"models\":[{\"id\":\"a\",\"label\":\"x\",\"api_key\":\"SECRET\",\"endpoint\":\"https://e\"}]}"), 1L).toJson().contains("SECRET"));

    // ---- cache ----
    DcaModels.Cache c = DcaModels.cacheFrom(l, 1234L);
    T.eq("cache keeps the load time", 1234L, c.loadedAt);
    DcaModels.Cache c2 = DcaModels.cacheFromJson(c.toJson());
    T.eq("cache round trips ids", 2, c2.models.size());
    T.eq("cache round trips time", 1234L, c2.loadedAt);
    T.eq("cache round trips default", "openai:gpt-4o-mini", c2.defaultId);
    T.eq("label from cache when known", "Tiny", c2.labelOrId("local:abc"));
    T.eq("raw id when unknown", "gone:x", c2.labelOrId("gone:x"));
    for (String bad : new String[] {null, "", "x", "{}", "{\"models\":5}", S("x", DcaModels.MAX_REPLY_CHARS + 1)})
      T.check("damaged cache is empty: " + (bad == null ? "null" : bad.length() > 20 ? "huge" : bad), DcaModels.cacheFromJson(bad).models.isEmpty());
    T.check("an unsupported listing caches nothing", DcaModels.cacheFrom(DcaModels.parseList(null), 5L).models.isEmpty());
    T.eq("picker line for default", "DroidCommand default", DcaModels.choiceLabel("", c));
    T.eq("picker line for a cached model", "Tiny", DcaModels.choiceLabel("local:abc", c));
    T.eq("picker line for a saved but unlisted model", "gone:x (not in the last list)", DcaModels.choiceLabel("gone:x", c));

    // ---- assist reply ----
    DcaModels.Assist ok = DcaModels.parseAssist("{\"v\":1,\"ok\":true,\"text\":\"hi\",\"model_used\":\"local:abc\"}");
    T.check("success carries text and model_used", ok.kind == DcaModels.Kind.OK && ok.text.equals("hi") && ok.modelUsed.equals("local:abc"));
    DcaModels.Assist noUsed = DcaModels.parseAssist("{\"v\":1,\"ok\":true,\"text\":\"hi\"}");
    T.check("missing model_used is fine and null", noUsed.kind == DcaModels.Kind.OK && noUsed.modelUsed == null);
    T.check("bad model_used is ignored", DcaModels.parseAssist("{\"v\":1,\"ok\":true,\"text\":\"hi\",\"model_used\":7}").modelUsed == null);
    T.check("oversized model_used is ignored", DcaModels.parseAssist("{\"v\":1,\"ok\":true,\"text\":\"hi\",\"model_used\":\"" + id161 + "\"}").modelUsed == null);
    T.check("control-character model_used is ignored", DcaModels.parseAssist("{\"v\":1,\"ok\":true,\"text\":\"hi\",\"model_used\":\"a\\nb\"}").modelUsed == null);
    DcaModels.Assist unk = DcaModels.parseAssist("{\"v\":1,\"ok\":false,\"error\":\"unknown_model\",\"models_hint\":\"call task models\"}");
    T.check("unknown_model is its own kind with a clear message", unk.kind == DcaModels.Kind.UNKNOWN_MODEL && unk.message.contains("Nothing was sent to a different model") && unk.message.contains("Reload") && unk.text == null);
    DcaModels.Assist pol = DcaModels.parseAssist("{\"v\":1,\"ok\":false,\"error\":\"model_selection_disabled_by_policy\"}");
    T.check("policy refusal is its own kind and offers clearing", pol.kind == DcaModels.Kind.POLICY && pol.message.contains("routing policy") && pol.message.contains("Clear the choice"));
    DcaModels.Assist other = DcaModels.parseAssist("{\"v\":1,\"ok\":false,\"error\":\"anything else\"}");
    T.check("other errors keep the old message", other.kind == DcaModels.Kind.FAILED && other.message.contains("Check its provider configuration"));
    T.eq("not json is bad", DcaModels.Kind.BAD, DcaModels.parseAssist("nope").kind);
    T.eq("null is bad", DcaModels.Kind.BAD, DcaModels.parseAssist(null).kind);
    T.eq("wrong version is bad", DcaModels.Kind.BAD, DcaModels.parseAssist("{\"v\":2,\"ok\":true,\"text\":\"x\"}").kind);
    T.eq("empty text is bad", DcaModels.Kind.BAD, DcaModels.parseAssist("{\"v\":1,\"ok\":true,\"text\":\"\"}").kind);
    T.eq("oversized is bad", DcaModels.Kind.BAD, DcaModels.parseAssist(S("x", 600001)).kind);
    T.check("an old DroidCommand reply (text only) still works", DcaModels.parseAssist("{\"v\":1,\"ok\":true,\"text\":\"fine\"}").kind == DcaModels.Kind.OK);

    // ---- header text ----
    T.eq("no choice, no reply", "DroidCommand chose the model", DcaModels.headerPart("", null, c));
    T.eq("null choice, no reply", "DroidCommand chose the model", DcaModels.headerPart(null, null, c));
    T.eq("choice but nothing answered yet is only requested", "Model requested: Tiny", DcaModels.headerPart("local:abc", null, c));
    T.eq("requested id unknown to the cache shows the raw id", "Model requested: gone:x", DcaModels.headerPart("gone:x", null, c));
    T.eq("model_used with a cached label", "Model used: Tiny", DcaModels.headerPart("local:abc", new DcaModels.Last("local:abc", "local:abc"), c));
    T.eq("model_used not in the cache shows the raw id", "Model used: other:id", DcaModels.headerPart("", new DcaModels.Last("", "other:id"), c));
    T.eq("a default-path reply that reports its model", "Model used: gpt-4o-mini (OpenAI)", DcaModels.headerPart("", new DcaModels.Last("", "openai:gpt-4o-mini"), c));
    T.eq("a reply without model_used (older or routed) says DroidCommand chose", "DroidCommand chose the model", DcaModels.headerPart("", new DcaModels.Last("", null), c));
    T.eq("a bot with a choice whose reply had no model_used still does not claim it", "Model requested: Tiny", DcaModels.headerPart("local:abc", new DcaModels.Last("local:abc", null), c));
    T.eq("after the choice changed the old reply is not claimed", "Model requested: gpt-4o-mini (OpenAI)", DcaModels.headerPart("openai:gpt-4o-mini", new DcaModels.Last("local:abc", "local:abc"), c));
    T.eq("after the choice was cleared the old reply is not claimed", "DroidCommand chose the model", DcaModels.headerPart("", new DcaModels.Last("local:abc", "local:abc"), c));
    T.eq("empty cache still names the raw id", "Model used: local:abc", DcaModels.headerPart("", new DcaModels.Last("", "local:abc"), DcaModels.Cache.empty()));

    // Gateway header keeps the old wording and takes the model part for DroidCommand chats.
    Gateway.Plan plan = new Gateway.Plan();
    plan.profile = new Profile(1, "DroidCommand AI", Policy.Kind.DROIDCOMMAND, "", "", "", new JSONObject(), new JSONObject());
    plan.model = "";
    plan.mode = Policy.Mode.ALLOW_CLOUD;
    T.eq("chat header with the fallback wording", "DroidCommand AI · DroidCommand chose the model · Cloud allowed", plan.header(DcaModels.CHOSE));
    T.eq("chat header with a used model", "DroidCommand AI · Model used: Tiny · Cloud allowed", plan.header("Model used: Tiny"));
    T.eq("the default header is unchanged", "DroidCommand AI · no model set · Cloud allowed", plan.header());

    // ---- last reply lookup from stored messages ----
    Fakes.Env e = Fakes.env();
    long chat = e.db.insert("INSERT INTO chats(bot,title,created,uid) VALUES(?,?,?,?)", e.bot, "t", 1L, S("c", 32));
    T.check("no replies, no record", DcaModels.last(e.db, chat) == null && DcaModels.last(e.db, 0) == null);
    e.db.insert("INSERT INTO messages(chat,role,body,status,created,meta) VALUES(?,?,?,?,?,?)", chat, "assistant", "r1", "done", 2L, DcaModels.replyMeta("local:abc", "local:abc"));
    DcaModels.Last last = DcaModels.last(e.db, chat);
    T.check("newest reply record read back", last != null && last.asked.equals("local:abc") && last.used.equals("local:abc"));
    e.db.insert("INSERT INTO messages(chat,role,body,status,created,meta) VALUES(?,?,?,?,?,?)", chat, "assistant", "r2", "done", 3L, DcaModels.replyMeta("", null));
    last = DcaModels.last(e.db, chat);
    T.check("a later reply without model_used wins", last != null && last.used == null && last.asked.isEmpty());
    e.db.insert("INSERT INTO messages(chat,role,body,status,created,meta) VALUES(?,?,?,?,?,?)", chat, "assistant", "http", "done", 4L, "{\"model_requested\":\"gpt\"}");
    e.db.insert("INSERT INTO messages(chat,role,body,status,created,meta) VALUES(?,?,?,?,?,?)", chat, "system", "err", "error", 5L, "{\"dca\":1,\"dca_used\":\"x\"}");
    last = DcaModels.last(e.db, chat);
    T.check("HTTP replies and error rows are not DroidCommand records", last != null && last.used == null);

    // ---- per-bot storage, export and import carry ids only ----
    e.db.update("UPDATE bots SET dca_model=? WHERE id=?", "openai:gpt-4o-mini", e.bot);
    String json = Backup.export(e.db).toString();
    JSONObject root = new JSONObject(json);
    boolean found = false;
    for (int i = 0; i < root.getJSONArray("bots").length(); i++) found |= "openai:gpt-4o-mini".equals(root.getJSONArray("bots").getJSONObject(i).optString("dca_model"));
    T.check("export carries the model id", found);
    T.check("export carries no label, provider list or cache", !json.contains("gpt-4o-mini (OpenAI)") && !json.contains("dca_models_cache"));
    JdbcDb target = BackupTest.fresh();
    Backup.Preview ap = Backup.apply(target, json, Backup.OnConflict.SKIP);
    T.check("import ok: " + ap.errors, ap.ok());
    T.eq("model id restored", 1L, target.count("SELECT COUNT(*) n FROM bots WHERE dca_model='openai:gpt-4o-mini'"));
    JSONObject evil = new JSONObject(json);
    evil.getJSONArray("bots").getJSONObject(0).put("dca_model", "bad\nid");
    JdbcDb target2 = BackupTest.fresh();
    Backup.Preview ap2 = Backup.apply(target2, evil.toString(), Backup.OnConflict.SKIP);
    T.check("invalid model id in a backup is dropped, not stored", ap2.ok() && target2.count("SELECT COUNT(*) n FROM bots WHERE dca_model LIKE '%bad%'") == 0);
    JSONObject longId = new JSONObject(json);
    longId.getJSONArray("bots").getJSONObject(0).put("dca_model", id161);
    T.check("over-long model id in a backup is refused", !Backup.preview(BackupTest.fresh(), longId.toString()).ok());
    JSONObject old = new JSONObject(json);
    for (int i = 0; i < old.getJSONArray("bots").length(); i++) old.getJSONArray("bots").getJSONObject(i).remove("dca_model");
    T.check("a backup from before this field imports with the default", Backup.apply(BackupTest.fresh(), old.toString(), Backup.OnConflict.SKIP).ok());

    // ---- source guards: android-only code cannot run on the JVM, so check what it must and must not do ----
    String bridge = read("app/src/main/java/com/victorious/bots/DcaBridge.java");
    T.check("model is added to the request only when set", bridge.contains("if (model != null && !model.isEmpty())") && bridge.contains(".put(\"model\", model)"));
    T.check("the old one-argument request sends no model", bridge.contains("return request(turns, null);"));
    T.check("the models request comes from the pure codec", bridge.contains("DcaModels.listRequest()"));
    String main = read("app/src/main/java/com/victorious/bots/MainActivity.java");
    T.check("loading models is only started from the owner's button", main.contains("\"Load models from DroidCommand\", () -> loadDcaModels(") && main.split("loadDcaModels\\(").length - 1 == 3);
    T.check("load and send both respect the one-request-at-a-time rule", main.contains("if (dcaBusy()) throw new IllegalStateException(\"A DroidCommand request is already pending.") && main.split("dcaBusy\\(\\)").length - 1 >= 3);
    // dcaBusy() now passes every marker to ConnectWizard.busy (ConnectWizardTest proves a job id alone counts as busy).
    T.check("the job path is also counted as busy", main.contains("ConnectWizard.busy(prefs.getLong(\"dca_reply\", 0), prefs.getLong(\"dca_exec_job\", 0),"));
    T.check("unknown_model and policy offer a fix", main.contains("offerDcaModelFix(a.kind)") && main.contains("Reload models from DroidCommand") && main.contains("Clear the choice"));
    T.check("no automatic retry after unknown_model", !main.substring(main.indexOf("DcaModels.Assist a = DcaBridge.reply(data)"), main.indexOf("DcaModels.Assist a = DcaBridge.reply(data)") + 1800).contains("startActivityForResult"));
    T.check("the cache holds no key or token", !DcaModels.cacheFrom(l, 1L).toJson().toLowerCase().contains("key"));
    T.done();
  }
}
