package com.victorious.bots;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Bundled presets for the HTTPS (OpenAI-compatible /chat/completions) provider editor. Pure Java, static data only:
 * nothing here touches the network, a database or a key. A preset fills in an API base URL (and a profile name when
 * it is still empty) and offers example model IDs; the owner can still edit every field, and API keys are never part
 * of a preset (they stay Keystore-encrypted in {@code Secrets}).
 *
 * <p>Every base URL below was checked against the provider's own documentation (see {@code source}, checked
 * 14 Dec 2026). Model IDs are only hints taken from those pages (or, for OpenRouter, its public models list); providers
 * rename and retire models, so the UI and docs say so. A provider that could not be verified, or that needs a header
 * or request parameter the app does not support, is left out. There are no local or on-device presets: local models
 * are DroidCommand's job.
 */
public final class ProviderPresets {
  /** Id of the "Custom" entry: no base URL, no models, nothing is filled in. */
  public static final String CUSTOM = "custom";

  /** Shown wherever example model IDs are offered. */
  public static final String MODEL_HINT_NOTICE =
      "Example model IDs are only hints from each provider's docs and can be out of date. Providers rename and retire"
          + " models, so check the provider's own model list (after saving, use Discover models) and type any ID you want.";

  /** Shown with the preset picker. */
  public static final String KEY_NOTICE =
      "A preset only fills in the address (and a name if empty). It never contains or fills in an API key: enter your own below.";

  public static final class Preset {
    public final String id, label, baseUrl, source, note;
    private final List<String> models;

    Preset(String id, String label, String baseUrl, String source, String note, String... models) {
      this.id = id;
      this.label = label;
      this.baseUrl = baseUrl;
      this.source = source;
      this.note = note;
      List<String> m = new ArrayList<>();
      Collections.addAll(m, models);
      this.models = Collections.unmodifiableList(m);
    }

    /** Example model IDs (hints only; may be out of date). Empty for Custom. */
    public List<String> models() {
      return models;
    }

    public boolean isCustom() {
      return CUSTOM.equals(id);
    }
  }

  private static final List<Preset> ALL;

  static {
    List<Preset> l = new ArrayList<>();
    // Base URL: https://platform.openai.com/docs/api-reference/introduction (https://api.openai.com/v1/chat/completions).
    // Models: https://platform.openai.com/docs/models and https://platform.openai.com/docs/quickstart (gpt-6.3-astra, gpt-6.1-terra).
    l.add(new Preset("openai", "OpenAI", "https://api.openai.com/v1", "https://platform.openai.com/docs/api-reference/introduction",
        "OpenAI's newest models are documented for its Responses API; whether a given model accepts Chat Completions is for you to check.",
        "gpt-6.3-astra", "gpt-6.1-terra"));
    // Base URL: https://openrouter.ai/docs/quickstart and https://openrouter.ai/docs/api-reference/chat-completion
    // (https://openrouter.ai/api/v1/chat/completions). Models: the quickstart (~openai/gpt-sol-latest) and
    // https://openrouter.ai/api/v1/models (public list; openai/gpt-6.3-astra, deepseek/deepseek-v4.1-flash-1214).
    // OpenRouter's HTTP-Referer / X-Title headers are documented as optional, so no extra header is needed.
    l.add(new Preset("openrouter", "OpenRouter", "https://openrouter.ai/api/v1", "https://openrouter.ai/docs/quickstart",
        "OpenRouter model IDs look like vendor/model.",
        "openai/gpt-6.3-astra", "deepseek/deepseek-v4.1-flash-1214", "~openai/gpt-sol-latest"));
    // Base URL: https://console.groq.com/docs/openai (base_url https://api.groq.com/openai/v1).
    // Models: https://console.groq.com/docs/models (production table).
    l.add(new Preset("groq", "Groq", "https://api.groq.com/openai/v1", "https://console.groq.com/docs/openai", "",
        "openai/gpt-oss-120b", "llama-3.3-70b-versatile", "llama-3.1-8b-instant"));
    // Base URL: https://docs.mistral.ai/api/endpoint/chat (POST https://api.mistral.ai/v1/chat/completions).
    // Models: the same page and https://docs.mistral.ai/getting-started/models/models_overview/ (the -latest aliases).
    l.add(new Preset("mistral", "Mistral", "https://api.mistral.ai/v1", "https://docs.mistral.ai/api/endpoint/chat", "",
        "mistral-large-latest", "mistral-medium-latest", "mistral-small-latest"));
    // Base URL: https://docs.together.ai/docs/openai-api-compatibility (base_url https://api.together.ai/v1).
    // Models: that page and
    // https://docs.together.ai/docs/serverless-models.
    l.add(new Preset("together", "Together AI", "https://api.together.ai/v1", "https://docs.together.ai/docs/openai-api-compatibility",
        "Together model IDs look like Organisation/Model-Name (capital letters matter).",
        "MiniMaxAI/MiniMax-M3.1-Flash", "deepseek-ai/DeepSeek-V4.1-Flash"));
    // Base URL: https://api-docs.deepseek.com/ (base_url https://api.deepseek.com; the chat endpoint is
    // https://api.deepseek.com/chat/completions, so no /v1). Models: https://api-docs.deepseek.com/quick_start/pricing.
    l.add(new Preset("deepseek", "DeepSeek", "https://api.deepseek.com", "https://api-docs.deepseek.com/", "",
        "deepseek-flash", "deepseek-v4-pro"));
    // Base URL: https://docs.x.ai/docs/api-reference (base_url https://api.x.ai/v1) and the legacy Chat Completions
    // guide https://docs.x.ai/docs/guides/chat-completions. Models: https://docs.x.ai/docs/models (grok-4.7).
    l.add(new Preset("xai", "xAI", "https://api.x.ai/v1", "https://docs.x.ai/docs/guides/chat-completions",
        "xAI documents Chat Completions as deprecated in favour of its Responses API. VictorBots only uses Chat Completions, so it may stop working with newer xAI models.",
        "grok-4.7"));
    // Base URL: https://platform.claude.com/docs/en/api/openai-sdk (base_url https://api.anthropic.com/v1/, the
    // OpenAI SDK compatibility layer of api.anthropic.com; checked 23 Dec 2026). Models: the same page (claude-opus-5-6,
    // claude-sonnet-4-6). The page says temperature below 1 or top_p other than 0.99 is refused by newer Claude models,
    // presence/frequency penalties and reasoning_effort are ignored, and the layer is meant for testing and comparing.
    l.add(new Preset("anthropic", "Anthropic", "https://api.anthropic.com/v1", "https://platform.claude.com/docs/en/api/openai-sdk",
        "This is Anthropic's OpenAI compatibility layer, which Anthropic describes as meant for testing and comparing models."
            + " Leave temperature and top_p blank in Model settings: newer Claude models refuse other values."
            + " Penalties and reasoning effort are ignored there. Discover models may not list anything.",
        "claude-opus-5-6", "claude-sonnet-4-6"));
    // Base URL: https://ai.google.dev/gemini-api/docs/openai (base_url
    // https://generativelanguage.googleapis.com/v1beta/openai/, key sent as Authorization: Bearer; checked 23 Dec 2026).
    // Models: the same page (gemini-3.8-flash). The page documents streaming, image input, reasoning_effort and GET /models.
    l.add(new Preset("gemini", "Google Gemini", "https://generativelanguage.googleapis.com/v1beta/openai", "https://ai.google.dev/gemini-api/docs/openai",
        "Use a Gemini API key from Google AI Studio. Google documents this as its OpenAI compatibility endpoint (in beta).",
        "gemini-3.8-flash"));
    // Base URL: https://inference-docs.cerebras.ai/resources/openai (base_url https://api.cerebras.ai/v1, key as a
    // bearer API key; checked 24 Dec 2026). Models: https://inference-docs.cerebras.ai/models/overview (Shared Inference
    // IDs gpt-oss-120b, qwen-3.8-27b). With Dedicated Inference the model field is your own endpoint ID instead.
    l.add(new Preset("cerebras", "Cerebras", "https://api.cerebras.ai/v1", "https://inference-docs.cerebras.ai/resources/openai",
        "Use an exact Shared Inference model ID. With Dedicated Inference, type your own endpoint ID as the model.",
        "gpt-oss-120b", "qwen-3.8-27b"));
    l.add(new Preset(CUSTOM, "Custom", "", "", "Type the base URL of any HTTPS, OpenAI-compatible server yourself."));
    ALL = Collections.unmodifiableList(l);
  }

  /** Every preset in display order; Custom is last. */
  public static List<Preset> all() {
    return ALL;
  }

  public static Preset byId(String id) {
    if (id == null) return null;
    for (Preset p : ALL) if (p.id.equals(id)) return p;
    return null;
  }

  /** Picker labels, in the same order as {@link #all()}. */
  public static String[] labels() {
    String[] out = new String[ALL.size()];
    for (int i = 0; i < out.length; i++) out[i] = ALL.get(i).label;
    return out;
  }

  /**
   * The preset whose base URL equals the typed one (after the same normalisation the save path uses, so a pasted
   * ".../chat/completions" or a trailing slash still matches), else null. Custom is never returned here.
   */
  public static Preset forBase(String typed) {
    if (typed == null || typed.trim().isEmpty()) return null;
    String norm;
    try {
      norm = Hosts.base(typed);
    } catch (IllegalArgumentException e) {
      return null;
    }
    for (Preset p : ALL) if (!p.isCustom() && p.baseUrl.equals(norm)) return p;
    return null;
  }

  /** What picking a preset puts in the editor. Only the two text fields below are ever touched. */
  public static final class Fill {
    public final String name, base;

    Fill(String name, String base) {
      this.name = name;
      this.base = base;
    }
  }

  /**
   * The new profile name and base URL after picking {@code p}. The base URL is replaced by the preset's; Custom leaves
   * what is typed alone. The name is replaced only when it is empty or is still some preset's own label (an earlier
   * automatic fill), never when the owner typed their own. The model and the key are not part of a fill.
   */
  public static Fill apply(Preset p, String currentName, String currentBase) {
    String name = currentName == null ? "" : currentName;
    String base = currentBase == null ? "" : currentBase;
    if (p == null || p.isCustom()) return new Fill(name, base);
    String t = name.trim();
    boolean auto = t.isEmpty();
    for (Preset q : ALL) if (!q.isCustom() && q.label.equals(t)) auto = true;
    return new Fill(auto ? p.label : name, p.baseUrl);
  }

  /** The line shown under the picker for the matched preset (empty when none). */
  public static String describe(Preset p) {
    if (p == null) return "";
    StringBuilder b = new StringBuilder();
    if (p.isCustom()) b.append(p.note);
    else {
      b.append(p.baseUrl);
      if (!p.models().isEmpty()) b.append("\nExamples: ").append(join(p.models()));
      if (!p.note.isEmpty()) b.append("\n").append(p.note);
      b.append("\nAddress checked against: ").append(p.source);
    }
    return b.toString();
  }

  static String join(List<String> l) {
    StringBuilder b = new StringBuilder();
    for (String s : l) {
      if (b.length() > 0) b.append(", ");
      b.append(s);
    }
    return b.toString();
  }

  private ProviderPresets() {}
}
