import com.victorious.bots.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

/** Bot-editor draft: unsaved edits survive the DroidCommand "Load models" round trip and activity recreation. */
public final class EditorDraftTest {
  static String read(String p) throws Exception {
    return new String(Files.readAllBytes(Paths.get(p)), StandardCharsets.UTF_8);
  }

  static String S(char c, int n) {
    StringBuilder b = new StringBuilder();
    for (int i = 0; i < n; i++) b.append(c);
    return b.toString();
  }

  public static void main(String[] a) throws Exception {
    EditorDraft d = new EditorDraft(7, "Scout", "Finds things", "★", "Be brief.\nUse lists.", "proj-x", 3, "gpt-x", "openai:gpt-4o-mini", "pc_preferred", "high");

    // ---- round trip keeps every field ----
    EditorDraft r = EditorDraft.fromJson(d.toJson());
    T.check("round trip parses", r != null);
    T.eq("bot", 7L, r.bot);
    T.eq("name", "Scout", r.name);
    T.eq("description", "Finds things", r.description);
    T.eq("avatar symbol", "★", r.avatar);
    T.eq("instructions keep newlines", "Be brief.\nUse lists.", r.instructions);
    T.eq("project", "proj-x", r.project);
    T.eq("provider id", 3L, r.profile);
    T.eq("model override", "gpt-x", r.model);
    T.eq("DroidCommand model", "openai:gpt-4o-mini", r.safeDcaModel());
    T.eq("policy", "pc_preferred", r.safePolicy());
    T.eq("policy row", 2, r.policyIndex());
    T.eq("reasoning", "high", r.reasoning);
    T.eq("second round trip is identical", d.toJson(), r.toJson());

    // ---- text that is awkward for JSON survives ----
    EditorDraft odd = new EditorDraft(0, "Qu\"ote \\ back", "tab\there", "🙂", "line1\r\nline2 \u2028 \u0000 end", "", 0, "", "", "", "");
    EditorDraft o2 = EditorDraft.fromJson(odd.toJson());
    T.eq("quotes and backslashes", "Qu\"ote \\ back", o2.name);
    T.eq("emoji symbol", "🙂", o2.avatar);
    T.eq("control and separator characters", "line1\r\nline2 \u2028 \u0000 end", o2.instructions);
    T.check("a not-yet-created bot draft is for bot 0 only", o2.isFor(0) && !o2.isFor(7));

    // ---- a draft only applies to its own bot ----
    T.check("forBot matches", EditorDraft.forBot(d.toJson(), 7) != null);
    T.check("forBot refuses another bot", EditorDraft.forBot(d.toJson(), 8) == null);
    T.check("forBot refuses a new-bot draft for an existing bot", EditorDraft.forBot(odd.toJson(), 7) == null);

    // ---- never trusted: bad input is null, never an exception ----
    String[] bad = {null, "", "not json", "[]", "{}", "{\"v\":2,\"bot\":1}", "{\"v\":1}", S('{', 50), "{\"v\":1,\"bot\":1,\"pad\":\"" + S('x', EditorDraft.MAX_JSON) + "\"}"};
    for (String s : bad) T.check("bad draft is null: " + (s == null ? "null" : s.length() > 40 ? s.substring(0, 40) + "…" : s), EditorDraft.fromJson(s) == null);
    EditorDraft sparse = EditorDraft.fromJson("{\"v\":1,\"bot\":4,\"name\":\"Only name\"}");
    T.check("missing fields become empty strings", sparse != null && sparse.description.isEmpty() && sparse.instructions.isEmpty() && sparse.profile == 0);

    // ---- bounds ----
    EditorDraft big = new EditorDraft(1, S('n', 50_000), "", "", S('i', 50_000), "", 0, "", "", "", "");
    T.eq("name is bounded", EditorDraft.MAX_FIELD, big.name.length());
    T.eq("instructions are bounded", EditorDraft.MAX_FIELD, big.instructions.length());
    T.check("a maximal draft still fits the JSON bound", big.toJson().length() < EditorDraft.MAX_JSON);
    EditorDraft nulls = new EditorDraft(1, null, null, null, null, null, -5, null, null, null, null);
    T.check("nulls become empty and a negative provider becomes inherit", nulls.name.isEmpty() && nulls.profile == 0 && nulls.toJson().length() > 0);

    // ---- restore choices are validated, never guessed ----
    T.eq("unknown policy falls back to inherit", "", new EditorDraft(1, "", "", "", "", "", 0, "", "", "root_only", "").safePolicy());
    T.eq("unknown policy row is 0", 0, new EditorDraft(1, "", "", "", "", "", 0, "", "", "root_only", "").policyIndex());
    T.eq("every known policy has its own row", 1, new EditorDraft(1, "", "", "", "", "", 0, "", "", "pc_only", "").policyIndex());
    T.eq("invalid DroidCommand model id (control char) becomes the default", "", new EditorDraft(1, "", "", "", "", "", 0, "", "a\nb", "", "").safeDcaModel());
    T.eq("overlong DroidCommand model id becomes the default", "", new EditorDraft(1, "", "", "", "", "", 0, "", S('m', DcaModels.MAX_ID + 1), "", "").safeDcaModel());
    T.eq("a model id missing from the cached list is still kept", "local:gone", new EditorDraft(1, "", "", "", "", "", 0, "", "local:gone", "", "").safeDcaModel());
    long[] ids = {10, 20, 30};
    T.eq("provider 0 is inherit", 0, new EditorDraft(1, "", "", "", "", "", 0, "", "", "", "").providerRow(ids));
    T.eq("provider row is 1 + index", 2, new EditorDraft(1, "", "", "", "", "", 20, "", "", "", "").providerRow(ids));
    T.eq("a deleted provider falls back to inherit", 0, new EditorDraft(1, "", "", "", "", "", 99, "", "", "", "").providerRow(ids));
    T.eq("no providers at all falls back to inherit", 0, new EditorDraft(1, "", "", "", "", "", 20, "", "", "", "").providerRow(new long[0]));
    T.eq("provider survives a reordered list", 3, new EditorDraft(1, "", "", "", "", "", 10, "", "", "", "").providerRow(new long[] {30, 20, 10}));
    T.check("policy list starts with inherit", EditorDraft.POLICIES.length == 3 && EditorDraft.POLICIES[0].isEmpty());

    // ---- nothing secret is kept ----
    String js = d.toJson().toLowerCase();
    T.check("draft JSON has no credential field", !js.contains("token") && !js.contains("secret") && !js.contains("api_key") && !js.contains("password"));

    // ---- source scans: the wiring that makes it work ----
    String src = read("app/src/main/java/com/victorious/bots/MainActivity.java");
    T.check("loading models stores the draft before leaving", src.contains("putString(\"dca_models_draft\"") && src.indexOf("putString(\"dca_models_draft\"") < src.indexOf("startActivityForResult(request, DCA_MODELS)"));
    T.check("the draft is written synchronously (commit) before the other app opens", src.contains("pe.commit()"));
    T.check("the result handler reads the draft back for the same bot", src.contains("EditorDraft.forBot(prefs.getString(\"dca_models_draft\"") && src.contains("reopenEditor(editBot, keep)"));
    T.check("the error path also reopens the editor with the draft", src.contains("if (editBot != 0) reopenEditor(editBot, keep);"));
    T.check("activity recreation saves and restores the open editor", src.contains("b.putString(\"editorDraft\"") && src.contains("EditorDraft.fromJson(state.getString(\"editorDraft\"))") && src.contains("reopenEditor(d.bot, d)"));
    T.check("a stale editor is dismissed instead of stacked", src.contains("never stack a second editor"));
    T.check("a saved bot clears the leftover draft", src.contains("prefs.edit().remove(\"dca_models_draft\").apply();\n      render();"));
    T.check("the old 'edits are not kept' warning is gone", !src.contains("Unsaved edits in this form are not kept"));
    T.check("the editor says edits are kept", src.contains("Your edits in this form are kept and come back when you return."));
    T.check("a still-open editor keeps its live fields on every result path", src.contains("EditorDraft live = editorSource.get();") && src.contains("if (live != null && live.isFor(editBot)) keep = live;"));
    T.check("every editor field feeds the draft", src.contains("new EditorDraft(id, name.getText()") && src.contains("reasoning.getText().toString(), sampTexts.get());"));

    T.done();
  }
}
