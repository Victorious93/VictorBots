import com.victorious.bots.*;
import com.victorious.bots.ProviderPresets.Preset;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import org.json.JSONObject;

/**
 * Victorious Framework: provider presets for the HTTPS editor. Static bundled data (base URL, example model IDs,
 * verified source), how a preset fills the editor, that no key or model is ever filled, that every preset survives the
 * real save path, and source/doc scans (no network, no local-model presets, HTTPS only, hints labelled as such).
 * Never run against a live provider or on a device.
 */
public final class ProviderPresetTest {
  static final String SRC = "app/src/main/java/com/victorious/bots/";

  static String read(String p) throws Exception {
    return new String(Files.readAllBytes(Paths.get(p)), StandardCharsets.UTF_8);
  }

  static String code(String s) {
    return s.replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("//[^\\n]*", "");
  }

  /** id → full chat endpoint that the provider's own documentation shows (see the code comments in ProviderPresets). */
  static final String[][] DOCUMENTED = {
    {"openai", "https://api.openai.com/v1/chat/completions", "platform.openai.com"},
    {"openrouter", "https://openrouter.ai/api/v1/chat/completions", "openrouter.ai"},
    {"groq", "https://api.groq.com/openai/v1/chat/completions", "console.groq.com"},
    {"mistral", "https://api.mistral.ai/v1/chat/completions", "docs.mistral.ai"},
    {"together", "https://api.together.ai/v1/chat/completions", "docs.together.ai"},
    {"deepseek", "https://api.deepseek.com/chat/completions", "api-docs.deepseek.com"},
    {"xai", "https://api.x.ai/v1/chat/completions", "docs.x.ai"},
    {"anthropic", "https://api.anthropic.com/v1/chat/completions", "platform.claude.com"},
    {"gemini", "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions", "ai.google.dev"},
    {"cerebras", "https://api.cerebras.ai/v1/chat/completions", "inference-docs.cerebras.ai"},
  };

  public static void main(String[] a) throws Exception {
    List<Preset> all = ProviderPresets.all();
    String presets = read(SRC + "ProviderPresets.java");
    String presetsCode = code(presets);
    StringBuilder cb = new StringBuilder();
    for (String line : presets.split("\n")) if (line.trim().startsWith("//") || line.trim().startsWith("*")) cb.append(line).append('\n');
    String comments = cb.toString();

    // ---- the list
    List<String> want = Arrays.asList("openai", "openrouter", "groq", "mistral", "together", "deepseek", "xai", "anthropic", "gemini", "cerebras", "custom");
    List<String> got = new ArrayList<>();
    for (Preset p : all) got.add(p.id);
    T.eq("the preset list, in order, Custom last", want, got);
    T.eq("labels follow the list", all.size(), ProviderPresets.labels().length);
    T.eq("first label", "OpenAI", ProviderPresets.labels()[0]);
    T.eq("Custom label last", "Custom", ProviderPresets.labels()[all.size() - 1]);
    T.check("ids are unique", new HashSet<>(got).size() == got.size());
    Set<String> labels = new HashSet<>();
    for (Preset p : all) labels.add(p.label.toLowerCase(Locale.ROOT));
    T.check("labels are unique ignoring case", labels.size() == all.size());
    T.check("ids are lower case with no spaces", got.stream().allMatch(s -> s.matches("[a-z]+")));
    T.eq("byId finds a preset", "Groq", ProviderPresets.byId("groq").label);
    T.check("byId unknown/null is null", ProviderPresets.byId("nope") == null && ProviderPresets.byId(null) == null);
    T.check("the list cannot be changed", throwsUnsupported(() -> all.add(null)));
    T.check("a model list cannot be changed", throwsUnsupported(() -> all.get(0).models().add("x")));
    for (Preset p : all) T.check(p.label + ": label is plain English text", p.label.matches("[A-Za-z0-9 ]{3,20}"));

    // ---- Custom
    Preset custom = ProviderPresets.byId(ProviderPresets.CUSTOM);
    T.check("Custom is custom, with no base URL, models or source", custom.isCustom() && custom.baseUrl.isEmpty() && custom.models().isEmpty() && custom.source.isEmpty());
    T.check("only Custom is custom", all.stream().filter(Preset::isCustom).count() == 1);

    // ---- every real preset: HTTPS, normalised, documented endpoint, hints, source
    Map<String, String[]> doc = new HashMap<>();
    for (String[] d : DOCUMENTED) doc.put(d[0], d);
    for (Preset p : all) {
      if (p.isCustom()) continue;
      String n = p.id;
      String[] d = doc.get(p.id);
      T.check(n + ": has a documented endpoint in this test", d != null);
      T.check(n + ": base URL is https", p.baseUrl.startsWith("https://"));
      T.eq(n + ": base URL is already normalised (Hosts.base is a no-op)", p.baseUrl, Hosts.base(p.baseUrl));
      T.check(n + ": no trailing slash, query, fragment or credentials", !p.baseUrl.endsWith("/") && !p.baseUrl.contains("?") && !p.baseUrl.contains("#") && !p.baseUrl.contains("@"));
      T.check(n + ": default port", !p.baseUrl.substring(8).split("/")[0].contains(":"));
      T.check(n + ": not a loopback or private address", !Hosts.isLoopback(Hosts.host(p.baseUrl)) && !Hosts.pcHint(p.baseUrl).contains("on a phone means this phone") && Hosts.host(p.baseUrl).contains(".") && !Hosts.host(p.baseUrl).matches("[0-9.]+"));
      if (d != null) {
        T.eq(n + ": chat endpoint equals the one in the provider's docs", d[1], Hosts.chatUrl(p.baseUrl));
        T.eq(n + ": models URL is base + /models", p.baseUrl + "/models", Hosts.modelsUrl(p.baseUrl));
        T.check(n + ": source is on the provider's docs host", p.source.startsWith("https://" + d[2] + "/"));
      }
      T.check(n + ": source URL has no query or credentials", p.source.startsWith("https://") && !p.source.contains("?") && !p.source.contains("@"));
      T.check(n + ": source URL is written in a code comment", comments.contains(p.source));
      T.check(n + ": the base URL's host is named in a code comment", comments.contains(Hosts.host(p.baseUrl)));
      T.check(n + ": 1 to 4 example models", p.models().size() >= 1 && p.models().size() <= 4);
      Set<String> seen = new HashSet<>();
      for (String m : p.models()) {
        T.check(n + ": model '" + m + "' is a plain id", m.matches("[A-Za-z0-9._:/~\\-]{2,80}"));
        T.check(n + ": model '" + m + "' fits the profile limit", m.length() <= 160);
        T.check(n + ": model '" + m + "' is not repeated", seen.add(m));
        T.check(n + ": model '" + m + "' looks nothing like a key", !m.matches("(?i).*(sk-|key|token|secret|bearer).*"));
      }
    }
    T.eq("ten documented providers plus Custom", DOCUMENTED.length + 1, all.size());

    // ---- special notes are present where the docs say something users must know
    T.check("xAI says Chat Completions is deprecated there", ProviderPresets.byId("xai").note.toLowerCase(Locale.ROOT).contains("deprecated"));
    T.check("OpenAI says new models are documented for Responses", ProviderPresets.byId("openai").note.contains("Responses"));
    T.check("DeepSeek has no /v1 (its docs use the bare host)", ProviderPresets.byId("deepseek").baseUrl.equals("https://api.deepseek.com"));
    T.check("Groq keeps its /openai/v1 path", ProviderPresets.byId("groq").baseUrl.endsWith("/openai/v1"));
    String claude = ProviderPresets.byId("anthropic").note;
    T.check("Anthropic says to leave temperature and top_p blank", claude.contains("temperature") && claude.contains("top_p") && claude.contains("blank"));
    T.check("Anthropic says its layer is meant for testing", claude.contains("testing"));
    T.check("Anthropic warns Discover models may list nothing", claude.contains("Discover models"));
    T.check("Gemini keeps its /v1beta/openai path", ProviderPresets.byId("gemini").baseUrl.endsWith("/v1beta/openai"));
    T.eq("a pasted Gemini endpoint with a trailing slash matches", "gemini", ProviderPresets.forBase("https://generativelanguage.googleapis.com/v1beta/openai/").id);
    T.eq("Anthropic's documented base (with slash) matches", "anthropic", ProviderPresets.forBase("https://api.anthropic.com/v1/").id);
    T.check("Together uses api.together.ai", ProviderPresets.byId("together").baseUrl.contains("api.together.ai"));

    // ---- matching a typed base URL to a preset
    T.eq("exact base matches", "openai", ProviderPresets.forBase("https://api.openai.com/v1").id);
    T.eq("a pasted chat endpoint matches", "openai", ProviderPresets.forBase("https://api.openai.com/v1/chat/completions").id);
    T.eq("trailing slash matches", "mistral", ProviderPresets.forBase("https://api.mistral.ai/v1/").id);
    T.eq("host case and spaces are normalised", "groq", ProviderPresets.forBase("  HTTPS://API.GROQ.COM/openai/v1  ").id);
    T.eq("DeepSeek bare host matches", "deepseek", ProviderPresets.forBase("https://api.deepseek.com/").id);
    for (Preset p : all) if (!p.isCustom()) T.eq(p.id + ": its own base maps back to it", p.id, ProviderPresets.forBase(p.baseUrl).id);
    T.check("http is never a match", ProviderPresets.forBase("http://api.openai.com/v1") == null);
    T.check("another path on the host is not a match", ProviderPresets.forBase("https://api.openai.com/v2") == null && ProviderPresets.forBase("https://api.openai.com") == null);
    T.check("a look-alike host is not a match", ProviderPresets.forBase("https://api.openai.com.evil.example/v1") == null && ProviderPresets.forBase("https://evil.example/api.openai.com/v1") == null);
    T.check("credentials in the URL are not a match", ProviderPresets.forBase("https://user:pw@api.openai.com/v1") == null);
    T.check("a query is not a match", ProviderPresets.forBase("https://api.openai.com/v1?x=1") == null);
    T.check("another port is not a match", ProviderPresets.forBase("https://api.openai.com:8443/v1") == null);
    T.check("empty, blank, null and garbage are not a match", ProviderPresets.forBase("") == null && ProviderPresets.forBase("   ") == null && ProviderPresets.forBase(null) == null && ProviderPresets.forBase("not a url") == null);
    T.check("a PC address is not a match", ProviderPresets.forBase("https://192.168.1.20:8443/v1") == null);

    // ---- what picking a preset fills in
    ProviderPresets.Fill f = ProviderPresets.apply(ProviderPresets.byId("openai"), "", "");
    T.check("empty name and base get the preset's", f.name.equals("OpenAI") && f.base.equals("https://api.openai.com/v1"));
    f = ProviderPresets.apply(ProviderPresets.byId("groq"), "   ", "");
    T.eq("a blank name counts as empty", "Groq", f.name);
    f = ProviderPresets.apply(ProviderPresets.byId("groq"), "My fast one", "");
    T.check("a name the owner typed is kept", f.name.equals("My fast one") && f.base.equals("https://api.groq.com/openai/v1"));
    f = ProviderPresets.apply(ProviderPresets.byId("mistral"), "OpenAI", "https://api.openai.com/v1");
    T.check("a name that is still an earlier preset's label follows the new preset", f.name.equals("Mistral") && f.base.equals("https://api.mistral.ai/v1"));
    f = ProviderPresets.apply(ProviderPresets.byId("xai"), "Work", "https://example.org/v1");
    T.eq("a typed address is replaced by the picked preset's", "https://api.x.ai/v1", f.base);
    f = ProviderPresets.apply(custom, "Work", "https://example.org/v1");
    T.check("Custom leaves name and address alone", f.name.equals("Work") && f.base.equals("https://example.org/v1"));
    f = ProviderPresets.apply(custom, "", "");
    T.check("Custom on empty fields stays empty", f.name.isEmpty() && f.base.isEmpty());
    f = ProviderPresets.apply(null, "A", "https://a.example/v1");
    T.check("no preset changes nothing", f.name.equals("A") && f.base.equals("https://a.example/v1"));
    f = ProviderPresets.apply(ProviderPresets.byId("openai"), null, null);
    T.check("null fields are treated as empty", f.name.equals("OpenAI") && f.base.equals("https://api.openai.com/v1"));
    List<String> fillFields = new ArrayList<>();
    for (Field fd : ProviderPresets.Fill.class.getDeclaredFields()) fillFields.add(fd.getName());
    Collections.sort(fillFields);
    T.eq("a fill can only carry a name and a base URL (never a key or model)", Arrays.asList("base", "name"), fillFields);
    List<String> presetFields = new ArrayList<>();
    for (Field fd : Preset.class.getDeclaredFields()) presetFields.add(fd.getName());
    Collections.sort(presetFields);
    T.eq("a preset has no key, header or parameter fields", Arrays.asList("baseUrl", "id", "label", "models", "note", "source"), presetFields);

    // ---- the real save path
    Fakes.Env e = Fakes.env();
    for (Preset p : all) {
      if (p.isCustom()) continue;
      JSONObject caps = new JSONObject().put("streaming", true).put("billing", "metered");
      long id = e.profiles.save(0, p.label, Policy.Kind.CLOUD, p.baseUrl, p.models().get(0), "", caps);
      Profile saved = e.profiles.get(id);
      T.eq(p.id + ": saves as a cloud profile with the preset's base", p.baseUrl, saved.base);
      T.eq(p.id + ": the example model is kept as typed", p.models().get(0), saved.model);
      T.check(p.id + ": no key is stored by saving a preset", !e.secrets.has(id));
      T.check(p.id + ": kind is CLOUD", saved.kind == Policy.Kind.CLOUD);
    }
    long blank = e.profiles.save(0, "Blank model", Policy.Kind.CLOUD, ProviderPresets.byId("mistral").baseUrl, "", "", new JSONObject());
    T.eq("a preset can be saved without any model (nothing is forced)", "", e.profiles.get(blank).model);
    long edited = e.profiles.save(0, "Edited", Policy.Kind.CLOUD, "https://api.openai.com/v1/chat/completions", "my-own-model", "", new JSONObject());
    T.eq("a preset address can still be edited (pasted endpoint is trimmed)", "https://api.openai.com/v1", e.profiles.get(edited).base);
    T.eq("a typed model id is kept", "my-own-model", e.profiles.get(edited).model);
    T.eq("an edited profile still maps back to its preset", "openai", ProviderPresets.forBase(e.profiles.get(edited).base).id);

    // a key stored for one provider is never carried to another by switching presets
    long k = e.profiles.save(0, "Switcher", Policy.Kind.CLOUD, ProviderPresets.byId("openai").baseUrl, "", "", new JSONObject());
    e.secrets.save(k, Profile.binding(Policy.Kind.CLOUD, ProviderPresets.byId("openai").baseUrl, ""), "test-key-not-real");
    T.check("a key entered by the owner is stored for the profile", e.secrets.has(k));
    e.profiles.save(k, "Switcher", Policy.Kind.CLOUD, ProviderPresets.byId("openrouter").baseUrl, "", "", new JSONObject());
    T.check("switching preset to another host drops the old key", !e.secrets.has(k));
    long k2 = e.profiles.save(0, "Same host", Policy.Kind.CLOUD, ProviderPresets.byId("groq").baseUrl, "", "", new JSONObject());
    e.secrets.save(k2, Profile.binding(Policy.Kind.CLOUD, ProviderPresets.byId("groq").baseUrl, ""), "test-key-not-real");
    e.profiles.save(k2, "Same host", Policy.Kind.CLOUD, "https://api.groq.com/openai/v1/", "", "", new JSONObject());
    T.check("re-saving the same preset host keeps the key", e.secrets.has(k2));

    // a preset is plain HTTPS: nothing else can be saved through the preset path
    T.throwsIae("http version of a preset address is refused on save", () -> e.profiles.save(0, "Plain", Policy.Kind.CLOUD, "http://api.openai.com/v1", "", "", new JSONObject()));

    // ---- descriptions shown under the picker
    for (Preset p : all) {
      String d = ProviderPresets.describe(p);
      if (p.isCustom()) T.check("Custom description is the hint to type a URL", d.contains("Type the base URL"));
      else T.check(p.id + ": description names the address, the examples and the source", d.contains(p.baseUrl) && d.contains(p.models().get(0)) && d.contains(p.source));
    }
    T.eq("no description without a preset", "", ProviderPresets.describe(null));
    T.check("model hint notice says hints can be out of date", ProviderPresets.MODEL_HINT_NOTICE.contains("out of date") && ProviderPresets.MODEL_HINT_NOTICE.contains("hints"));
    T.check("key notice says presets never contain or fill a key", ProviderPresets.KEY_NOTICE.contains("never contains or fills in an API key"));

    // ---- source scans
    T.check("ProviderPresets is pure Java: no android, net, io or reflection imports", !presetsCode.contains("import android.") && !presetsCode.contains("java.net.") && !presetsCode.contains("java.io.") && !presetsCode.contains("java.lang.reflect"));
    T.check("ProviderPresets never reads the network, a database or a secret", !presetsCode.contains("Secrets") && !presetsCode.contains("Db ") && !presetsCode.contains("Provider.") && !presetsCode.contains("HttpURLConnection") && !presetsCode.contains("openConnection"));
    T.check("ProviderPresets has no http:// literal", !presetsCode.contains("\"http://"));
    String lower = presetsCode.toLowerCase(Locale.ROOT);
    for (String bad : new String[] {"localhost", "127.0.0.1", "192.168.", "ollama", "gguf", "lm studio", "llamacpp", "llama.cpp", "on-device", "on device", "vllm"})
      T.check("no local or on-device preset: '" + bad + "'", !lower.contains(bad));
    T.check("no api-key looking strings", !presetsCode.matches("(?s).*\\bsk-[A-Za-z0-9]{8,}.*") && !presetsCode.contains("Bearer ") && !presetsCode.contains("Authorization"));
    T.check("no extra header or parameter support is smuggled in", !lower.contains("x-title") && !lower.contains("http-referer") && !lower.contains("extra_body") && !lower.contains("api-version"));
    String screen = read(SRC + "ProvidersScreen.java");
    int at = screen.indexOf("private void addPresetPicker");
    int end = screen.indexOf("/** The optional VictorLinux preset", at);
    String picker = at < 0 || end < 0 ? "" : code(screen.substring(at, end));
    T.check("the picker method exists", !picker.isEmpty());
    T.check("the picker is added only for cloud profiles, not PC or VictorLinux", screen.contains("if (kind == Policy.Kind.CLOUD) addPresetPicker(f, name, base, model);") && screen.split("addPresetPicker\\(f,", -1).length == 2);
    T.check("the picker never touches keys, secrets, the network or the database", !picker.contains("secrets") && !picker.contains("Secrets") && !picker.contains("runAsync") && !picker.contains("app.") && !picker.contains("Provider.") && !picker.contains("Gateway"));
    T.check("the picker never sets the key field or the model automatically", !picker.contains("key.") && picker.contains("model.setText(items[w])") && picker.split("model\\.setText", -1).length == 2);
    T.check("the picker offers hints with the out-of-date notice", picker.contains("MODEL_HINT_NOTICE") && picker.contains("KEY_NOTICE") && picker.contains("may be out of date"));
    T.check("the picker does not call the model list or presets over the network", !picker.contains("discover(") && !picker.contains("http"));
    T.check("the VictorLinux editor has no preset picker", !code(screen.substring(screen.indexOf("private void editVictorLinux"))).contains("ProviderPresets"));
    for (String f2 : new String[] {"DcaBridge", "DcaModels", "Gateway", "Provider", "Hosts", "Profiles", "Backup", "Migrations"}) {
      T.check(f2 + " does not use presets (they are an editor convenience only)", !read(SRC + f2 + ".java").contains("ProviderPresets"));
    }
    T.check("ArtifactShare rules hold: no provider or stream in the presets", !presetsCode.contains("FileProvider") && !presetsCode.contains("EXTRA_STREAM") && !presetsCode.contains("getUriForFile"));

    // ---- docs
    String readme = read("README.md"), features = read("docs/FEATURES.md"), manual = read("MANUAL.md"), changelog = read("CHANGELOG.md"), pdoc = read("docs/PROVIDER_PRESETS.md");
    T.check("README lists provider presets and the hint caveat", readme.contains("Provider presets") && readme.contains("PROVIDER_PRESETS.md"));
    T.check("FEATURES lists provider presets", features.contains("Provider presets"));
    T.check("MANUAL explains the preset picker and that hints go stale", manual.contains("Preset") && manual.contains("out of date"));
    T.check("CHANGELOG records provider presets with no schema change", changelog.contains("provider presets") && changelog.contains("no schema change"));
    for (Preset p : all) {
      if (p.isCustom()) continue;
      T.check(p.id + ": docs table has the base URL", pdoc.contains("`" + p.baseUrl + "`"));
      T.check(p.id + ": docs table has the verified source", pdoc.contains(p.source));
      for (String m : p.models()) T.check(p.id + ": docs table has model " + m, pdoc.contains("`" + m + "`"));
    }
    T.check("docs say hints can be out of date and keys are never filled", pdoc.contains("out of date") && pdoc.contains("never"));
    T.check("docs say what was left out", pdoc.contains("Left out"));
    String all2 = (readme + features + manual + changelog + pdoc).toLowerCase(Locale.ROOT);
    T.check("docs claim no live-provider or device verification", pdoc.contains("never run against a live provider") || pdoc.contains("no live provider"));
    T.check("no sample key in the docs", !all2.matches("(?s).*\\bsk-[a-z0-9]{12,}.*"));

    T.done();
  }

  interface R {
    void run();
  }

  static boolean throwsUnsupported(R r) {
    try {
      r.run();
      return false;
    } catch (UnsupportedOperationException e) {
      return true;
    }
  }
}
