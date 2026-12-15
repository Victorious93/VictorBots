package com.victorious.bots;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * A web search tool that a bot's model may call while the owner chats. It runs on the phone, never on
 * the PC runner, and it is one more tool inside {@link ToolLoop}, so every boundary there applies:
 * owner-initiated chat only, a profile with tool calls on, bounded calls, results quoted as untrusted.
 *
 * <p>Boundaries (each has a test in WebSearchTest):
 * <ul>
 *   <li>Off until the owner picks an engine, and then only for bots the owner switched on.
 *   <li>The search words leave the phone, so {@link Policy} decides each call: Tavily and a public SearXNG
 *       count as cloud; a SearXNG on a loopback or private address counts as the owner's PC.
 *   <li>HTTPS only, no redirects, bounded response, optional certificate pin for a self-hosted SearXNG.
 *   <li>Engines that cost nothing: Tavily's keyless mode (no account, rate-limited), Tavily with the
 *       owner's own free key, or the owner's own SearXNG. No paid engine is offered.
 *   <li>Results are text for the model, never instructions: only http(s) links survive, every field is clipped.
 * </ul>
 */
public final class WebSearch {
  /** Reserved connector id in {@code bot_connectors}: the per-bot switch. Never sent to the runner. */
  public static final String CONNECTOR = "phone-web";

  public static final String TOOL = "search";
  public static final String WORKSPACE = "phone";
  /** Secret slot for the optional Tavily key: far outside profile ids and their negatives. */
  public static final long SECRET_ID = -1_000_000_000L;

  public static final String TAVILY_URL = "https://api.tavily.com/search";
  public static final String TAVILY_BINDING = "https://api.tavily.com";
  public static final int MAX_QUERY = 300, DEFAULT_RESULTS = 5, MAX_RESULTS = 8, MAX_BYTES = 512 * 1024;
  static final int MAX_TITLE = 200, MAX_SNIPPET = 600, MAX_URL = 500;

  static final String K_ENGINE = "web_search_engine", K_SEARX = "web_search_searxng_url", K_PIN = "web_search_searxng_pin";

  public enum Engine {
    OFF("off", "Off"),
    TAVILY("tavily", "Tavily"),
    SEARXNG("searxng", "Your SearXNG");

    public final String id, label;

    Engine(String i, String l) {
      id = i;
      label = l;
    }

    static Engine parse(String s) {
      for (Engine e : values()) if (e.id.equals(s)) return e;
      return OFF;
    }
  }

  /** Device-wide engine settings (preferences, not the database or backups). */
  public static final class Config {
    public Engine engine = Engine.OFF;
    /** SearXNG base URL, for example https://search.example.lan */
    public String searx = "";
    /** Optional SHA-256 certificate pin for a self-hosted SearXNG. */
    public String pin = "";

    public String host() {
      if (engine == Engine.TAVILY) return "api.tavily.com";
      if (engine == Engine.SEARXNG) return Hosts.host(searx);
      return "";
    }

    /** Where the search words go, in policy terms. */
    public Policy.Kind kind() {
      if (engine == Engine.SEARXNG) {
        String h = host();
        if (Hosts.isLoopback(h) || Hosts.looksPrivate(h)) return Policy.Kind.PC;
      }
      return Policy.Kind.CLOUD;
    }

    public String describe() {
      switch (engine) {
        case TAVILY:
          return "Tavily (api.tavily.com)";
        case SEARXNG:
          return "your SearXNG (" + host() + ")";
        default:
          return "off";
      }
    }
  }

  public static Config load(KV kv) {
    Config c = new Config();
    c.engine = Engine.parse(kv.get(K_ENGINE, "off"));
    c.searx = kv.get(K_SEARX, "");
    c.pin = kv.get(K_PIN, "");
    if (c.engine == Engine.SEARXNG && c.searx.isEmpty()) c.engine = Engine.OFF;
    return c;
  }

  /** Validates and stores the engine choice. @throws IllegalArgumentException with a message the UI shows */
  public static void save(KV kv, Engine engine, String searxUrl, String pin) {
    String url = searxUrl == null ? "" : searxUrl.trim();
    String p = pin == null ? "" : pin.trim();
    if (engine == Engine.SEARXNG) {
      url = searxBase(url);
      if (!p.isEmpty()) p = Rules.pin(p);
    } else {
      url = "";
      p = "";
    }
    kv.put(K_ENGINE, engine.id);
    kv.put(K_SEARX, url);
    kv.put(K_PIN, p);
  }

  /** Normalises a SearXNG address: HTTPS, no credentials, query or fragment; trailing slash removed. */
  static String searxBase(String raw) {
    URI u;
    try {
      u = new URI(raw.trim());
    } catch (Exception e) {
      throw new IllegalArgumentException("That is not a valid address.");
    }
    if (!"https".equalsIgnoreCase(u.getScheme())) throw new IllegalArgumentException("Use an https:// address for SearXNG.");
    if (u.getHost() == null || u.getHost().isEmpty()) throw new IllegalArgumentException("The address has no host.");
    if (u.getUserInfo() != null) throw new IllegalArgumentException("Put no user name or password in the address.");
    if (u.getQuery() != null || u.getFragment() != null) throw new IllegalArgumentException("Leave out ? and # parts.");
    String s = raw.trim();
    while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
    return s;
  }

  // ------------------------------------------------------------------ per-bot switch

  public static boolean enabledFor(Db db, long bot) {
    return db.count("SELECT COUNT(*) n FROM bot_connectors WHERE bot=? AND connector=? AND auto=1", bot, CONNECTOR) > 0;
  }

  public static void setEnabled(Db db, long bot, boolean on) {
    if (on)
      db.update("INSERT OR REPLACE INTO bot_connectors(bot,connector,profile,tools,workspace,auto) VALUES(?,?,0,?,?,1)", bot, CONNECTOR, new JSONArray().put(TOOL).toString(), WORKSPACE);
    else db.update("DELETE FROM bot_connectors WHERE bot=? AND connector=?", bot, CONNECTOR);
  }

  // ------------------------------------------------------------------ tool surface

  /** The runner-style tool list ToolLoop reads: one tool, {@code search}. */
  public static JSONObject tools() {
    try {
      JSONObject props =
          new JSONObject()
              .put("query", new JSONObject().put("type", "string").put("description", "What to search for, in plain words (at most " + MAX_QUERY + " characters)."))
              .put("max_results", new JSONObject().put("type", "integer").put("minimum", 1).put("maximum", MAX_RESULTS).put("description", "How many results (default " + DEFAULT_RESULTS + ")."));
      JSONObject schema = new JSONObject().put("type", "object").put("properties", props).put("required", new JSONArray().put("query"));
      JSONObject tool =
          new JSONObject()
              .put("name", TOOL)
              .put("description", "Search the public web for current information. Returns titles, links and short snippets. Cite the links you use.")
              .put("input_schema", schema);
      return new JSONObject().put("tools", new JSONArray().put(tool));
    } catch (JSONException e) {
      throw new IllegalStateException(e);
    }
  }

  /** Network access, replaced in tests. */
  public interface Http {
    /** @return the response body; throws for a non-2xx status or a refused connection. */
    String send(String method, String url, String body, String[][] headers, String pin) throws Exception;
  }

  public static final Http LIVE = WebSearch::https;

  private final Config cfg;
  private final String key;
  private final Http http;
  private final String tavilyUrl;

  /** @param key the owner's Tavily key, or "" for keyless mode */
  public WebSearch(Config cfg, String key, Http http) {
    this(cfg, key, http, TAVILY_URL);
  }

  /** Test seam: a different Tavily address (a local TLS server). */
  WebSearch(Config cfg, String key, Http http, String tavilyUrl) {
    this.cfg = cfg;
    this.key = key == null ? "" : key.trim();
    this.http = http;
    this.tavilyUrl = tavilyUrl;
  }

  /**
   * Runs one search for {@link ToolLoop}. Never throws for a bad request or a refused call: it answers
   * {@code {"is_error":true,"text":...}} so the model can carry on.
   *
   * @param mode the bot's effective policy for this request
   * @param ownerConfirmed true only when the owner accepted the destination for this one request
   */
  public JSONObject call(JSONObject args, Policy.Mode mode, boolean ownerConfirmed) {
    if (cfg.engine == Engine.OFF) return result(true, "Web search is switched off on this phone.");
    Policy.Decision d = Policy.decide(mode, cfg.kind(), Policy.Purpose.CHAT, ownerConfirmed);
    if (!d.allowed) return result(true, "Not searched: " + d.reason);
    String q = args == null ? "" : args.optString("query", "").trim().replaceAll("\\s+", " ");
    if (q.isEmpty()) return result(true, "Give a non-empty \"query\".");
    if (q.length() > MAX_QUERY) return result(true, "The query is longer than " + MAX_QUERY + " characters. Shorten it.");
    int n = args.optInt("max_results", DEFAULT_RESULTS);
    if (n < 1) n = 1;
    if (n > MAX_RESULTS) n = MAX_RESULTS;
    try {
      JSONArray results = cfg.engine == Engine.TAVILY ? tavily(q, n) : searxng(q, n);
      return result(false, format(q, results, n, cfg.describe()));
    } catch (Exception e) {
      return result(true, "The search did not complete (" + Redact.snippet(String.valueOf(e.getMessage()), 160) + ").");
    }
  }

  private JSONArray tavily(String q, int n) throws Exception {
    JSONObject body = new JSONObject().put("query", q).put("max_results", n).put("search_depth", "basic").put("include_answer", false).put("include_images", false);
    String[][] headers =
        key.isEmpty()
            ? new String[][] {{"Content-Type", "application/json"}, {"X-Tavily-Access-Mode", "keyless"}}
            : new String[][] {{"Content-Type", "application/json"}, {"Authorization", "Bearer " + key}};
    JSONObject o = new JSONObject(http.send("POST", tavilyUrl, body.toString(), headers, ""));
    JSONArray in = o.optJSONArray("results"), out = new JSONArray();
    if (in == null) return out;
    for (int i = 0; i < in.length(); i++) {
      JSONObject r = in.optJSONObject(i);
      if (r != null) out.put(new JSONObject().put("title", r.optString("title")).put("url", r.optString("url")).put("snippet", r.optString("content")));
    }
    return out;
  }

  private JSONArray searxng(String q, int n) throws Exception {
    String url = cfg.searx + "/search?format=json&safesearch=1&q=" + URLEncoder.encode(q, "UTF-8");
    JSONObject o = new JSONObject(http.send("GET", url, null, new String[][] {{"Accept", "application/json"}}, cfg.pin));
    JSONArray in = o.optJSONArray("results"), out = new JSONArray();
    if (in == null) return out;
    for (int i = 0; i < in.length() && out.length() < n; i++) {
      JSONObject r = in.optJSONObject(i);
      if (r != null) out.put(new JSONObject().put("title", r.optString("title")).put("url", r.optString("url")).put("snippet", r.optString("content")));
    }
    return out;
  }

  /** Numbered, clipped results. Links that are not plain http(s) are dropped with their result. */
  static String format(String q, JSONArray results, int n, String engine) {
    StringBuilder b = new StringBuilder("Web results for “").append(clip(q, MAX_QUERY)).append("” from ").append(engine).append(":\n");
    int shown = 0;
    for (int i = 0; i < results.length() && shown < n; i++) {
      JSONObject r = results.optJSONObject(i);
      if (r == null) continue;
      String url = safeUrl(r.optString("url"));
      if (url.isEmpty()) continue;
      shown++;
      b.append("\n").append(shown).append(". ").append(oneLine(clip(r.optString("title"), MAX_TITLE))).append("\n   ").append(url);
      String s = oneLine(clip(r.optString("snippet"), MAX_SNIPPET));
      if (!s.isEmpty()) b.append("\n   ").append(s);
      b.append("\n");
    }
    if (shown == 0) b.append("\nNo results.");
    return b.toString();
  }

  /** Only absolute http(s) links without credentials; everything else becomes "". */
  static String safeUrl(String raw) {
    String s = raw == null ? "" : raw.trim();
    if (s.isEmpty() || s.length() > MAX_URL) return "";
    try {
      URI u = new URI(s);
      String scheme = u.getScheme() == null ? "" : u.getScheme().toLowerCase(java.util.Locale.ROOT);
      if (!scheme.equals("https") && !scheme.equals("http")) return "";
      if (u.getHost() == null || u.getRawUserInfo() != null) return "";
      for (int i = 0; i < s.length(); i++) if (s.charAt(i) < 0x21 || s.charAt(i) == 0x7f) return "";
      return s;
    } catch (Exception e) {
      return "";
    }
  }

  private static String oneLine(String s) {
    return s.replaceAll("[\\r\\n\\t]+", " ").trim();
  }

  private static String clip(String s, int max) {
    return s.length() <= max ? s : s.substring(0, max) + "…";
  }

  private static JSONObject result(boolean error, String text) {
    try {
      return new JSONObject().put("is_error", error).put("text", text);
    } catch (JSONException e) {
      throw new IllegalStateException(e);
    }
  }

  /**
   * Sends {@link #CONNECTOR} to this phone's search and every other connector to the PC runner, so a
   * search is never handed to the runner and a runner tool never runs on the phone.
   */
  public static final class Routing implements ToolLoop.Host {
    private final ToolLoop.Host runner;
    private final WebSearch search;
    private final Policy.Mode mode;
    private final boolean ownerConfirmed;

    /** @param search null when no engine is chosen */
    public Routing(ToolLoop.Host runner, WebSearch search, Policy.Mode mode, boolean ownerConfirmed) {
      this.runner = runner;
      this.search = search;
      this.mode = mode;
      this.ownerConfirmed = ownerConfirmed;
    }

    @Override
    public JSONObject tools(String connector, String workspace) throws Exception {
      if (!CONNECTOR.equals(connector)) return runner.tools(connector, workspace);
      if (search == null || search.cfg.engine == Engine.OFF) throw new IllegalStateException("web search is switched off on this phone (More → Web search)");
      return WebSearch.tools();
    }

    @Override
    public JSONObject call(String connector, String tool, JSONObject args, String workspace) throws Exception {
      if (!CONNECTOR.equals(connector)) return runner.call(connector, tool, args, workspace);
      if (search == null || !TOOL.equals(tool)) return result(true, "Web search is not available.");
      return search.call(args, mode, ownerConfirmed);
    }
  }

  // ------------------------------------------------------------------ HTTPS

  /** HTTPS only, no redirects, bounded body, optional pinned certificate. */
  static String https(String method, String url, String body, String[][] headers, String pin) throws Exception {
    if (!url.startsWith("https://")) throw new IllegalArgumentException("only HTTPS is used");
    HttpsURLConnection c = (HttpsURLConnection) new java.net.URL(url).openConnection();
    try {
      if (pin != null && !pin.isEmpty()) {
        c.setSSLSocketFactory(Tls.pinnedFactory(pin));
        c.setHostnameVerifier(Tls.PIN_ONLY);
      }
      c.setInstanceFollowRedirects(false);
      c.setUseCaches(false);
      c.setConnectTimeout(8000);
      c.setReadTimeout(20000);
      c.setRequestMethod(method);
      c.setRequestProperty("User-Agent", "VictorBots");
      for (String[] h : headers) c.setRequestProperty(h[0], h[1]);
      if (body != null) {
        c.setDoOutput(true);
        byte[] b = body.getBytes(StandardCharsets.UTF_8);
        c.setFixedLengthStreamingMode(b.length);
        try (OutputStream o = c.getOutputStream()) {
          o.write(b);
        }
      }
      int code = c.getResponseCode();
      if (code >= 300 && code < 400) throw new IllegalStateException("the engine answered with a redirect, which is not followed");
      if (code == 401 || code == 403) throw new IllegalStateException("the engine refused the request (HTTP " + code + ")" + (code == 401 ? "; check the key" : ""));
      if (code == 429) throw new IllegalStateException("the engine's free limit was reached (HTTP 429); try again later or add your own free key");
      if (code < 200 || code >= 300) throw new IllegalStateException("HTTP " + code);
      return read(c.getInputStream());
    } finally {
      c.disconnect();
    }
  }

  private static String read(InputStream in) throws Exception {
    try (InputStream i = in) {
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      byte[] buf = new byte[8192];
      int r;
      while ((r = i.read(buf)) > 0) {
        if (out.size() + r > MAX_BYTES) throw new IllegalStateException("the answer was larger than " + (MAX_BYTES / 1024) + " KB");
        out.write(buf, 0, r);
      }
      return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }
  }
}
