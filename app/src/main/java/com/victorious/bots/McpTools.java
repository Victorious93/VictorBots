package com.victorious.bots;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.*;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * MCP servers the phone itself talks to (Streamable HTTP transport, JSON-RPC 2.0, and the older HTTP+SSE
 * transport of protocol 2024-11-05 as a fallback), so a bot's model can
 * use their tools during a chat you started, without the PC runner. Every call still runs inside
 * {@link ToolLoop}: owner-initiated chat only, a profile with tool calls on, bounded, results quoted as untrusted.
 *
 * <p>Boundaries (each has a test in McpToolsTest):
 * <ul>
 *   <li>You add each server by hand; nothing is discovered or installed. HTTPS, or plain HTTP only to this
 *       phone's own loopback address (for example a server in Termux). No redirects, bounded answers,
 *       optional certificate pin, optional bearer token stored encrypted and bound to the server's origin.
 *   <li>Per bot you choose which tools exist for it. Every chosen tool asks you before each call, showing the
 *       exact arguments, unless the server marks it read-only <em>and</em> you chose "without asking".
 *       A call nobody confirms (screen closed, no answer, Stop) does not run.
 *   <li>Policy decides every call: a server on a loopback or private address counts as your PC, any other as cloud.
 * </ul>
 */
public final class McpTools {
  /** Connector ids in {@code bot_connectors} are this prefix plus the server id. Never sent to the runner. */
  public static final String PREFIX = "phone-mcp-";
  public static final String WORKSPACE = "phone";
  /** Workspace suffix listing tools that run without asking: "phone;noask=a,b". */
  static final String NOASK = ";noask=";
  public static final String PROTOCOL = "2025-06-18", LEGACY_PROTOCOL = "2024-11-05";
  public static final int MAX_SERVERS = 12, MAX_TOOLS = 64, MAX_BYTES = 1024 * 1024, MAX_PAGES = 4;
  static final long SECRET_BASE = -2_000_000_000L;
  static final String K_SERVERS = "mcp_servers";

  /** One server the owner added. */
  public static final class Server {
    public String id = "", url = "", pin = "";
    public long sid;

    public String host() {
      return Hosts.host(url);
    }

    public Policy.Kind kind() {
      String h = host();
      return Hosts.isLoopback(h) || Hosts.looksPrivate(h) ? Policy.Kind.PC : Policy.Kind.CLOUD;
    }

    public String connector() {
      return PREFIX + id;
    }

    public long secretId() {
      return SECRET_BASE - sid;
    }

    public String binding() {
      String scheme = url.regionMatches(true, 0, "http:", 0, 5) ? "http" : "https";
      return scheme + "|" + Hosts.origin(url) + (pin.isEmpty() ? "" : "|" + pin);
    }

    JSONObject json() throws JSONException {
      return new JSONObject().put("id", id).put("url", url).put("pin", pin).put("sid", sid);
    }
  }

  // ------------------------------------------------------------------ settings

  public static List<Server> servers(KV kv) {
    List<Server> out = new ArrayList<>();
    try {
      JSONArray a = new JSONArray(kv.get(K_SERVERS, "[]"));
      for (int i = 0; i < a.length(); i++) {
        JSONObject o = a.optJSONObject(i);
        if (o == null) continue;
        Server s = new Server();
        s.id = o.optString("id");
        s.url = o.optString("url");
        s.pin = o.optString("pin");
        s.sid = o.optLong("sid");
        if (s.id.matches("[a-z0-9-]{1,16}") && !s.url.isEmpty() && s.sid > 0) out.add(s);
      }
    } catch (JSONException e) {
      // unreadable list: no servers
    }
    return out;
  }

  public static Server server(KV kv, String id) {
    for (Server s : servers(kv)) if (s.id.equals(id)) return s;
    return null;
  }

  /** Adds or replaces a server. @throws IllegalArgumentException with a message the UI shows */
  public static Server save(KV kv, String id, String url, String pin) {
    String i = id == null ? "" : id.trim().toLowerCase(Locale.ROOT);
    if (!i.matches("[a-z0-9-]{1,16}")) throw new IllegalArgumentException("Give the server a short name: lower-case letters, digits and -, at most 16.");
    String u = checkUrl(url == null ? "" : url.trim());
    String p = pin == null || pin.trim().isEmpty() ? "" : Rules.pin(pin.trim());
    List<Server> all = servers(kv);
    Server s = null;
    long max = 0;
    for (Server x : all) {
      max = Math.max(max, x.sid);
      if (x.id.equals(i)) s = x;
    }
    if (s == null) {
      if (all.size() >= MAX_SERVERS) throw new IllegalArgumentException("At most " + MAX_SERVERS + " servers.");
      s = new Server();
      s.id = i;
      s.sid = max + 1;
      all.add(s);
    }
    s.url = u;
    s.pin = p;
    write(kv, all);
    return s;
  }

  /** Removes the server, its stored token and every bot's permission to use it. */
  public static void remove(KV kv, Db db, Secrets secrets, String id) {
    List<Server> all = servers(kv);
    for (Iterator<Server> it = all.iterator(); it.hasNext(); ) {
      Server s = it.next();
      if (s.id.equals(id)) {
        McpAuth.signOut(kv, secrets, s);
        secrets.remove(s.secretId());
        db.update("DELETE FROM bot_connectors WHERE connector=?", s.connector());
        it.remove();
      }
    }
    write(kv, all);
  }

  private static void write(KV kv, List<Server> all) {
    JSONArray a = new JSONArray();
    try {
      for (Server s : all) a.put(s.json());
    } catch (JSONException e) {
      throw new IllegalStateException(e);
    }
    kv.put(K_SERVERS, a.toString());
  }

  /** HTTPS anywhere; plain HTTP only to this phone's loopback. No credentials, query or fragment. */
  static String checkUrl(String raw) {
    URI u;
    try {
      u = new URI(raw);
    } catch (Exception e) {
      throw new IllegalArgumentException("That is not a valid address.");
    }
    String scheme = u.getScheme() == null ? "" : u.getScheme().toLowerCase(Locale.ROOT);
    if (u.getHost() == null || u.getHost().isEmpty()) throw new IllegalArgumentException("The address has no host.");
    if (scheme.equals("http")) {
      if (!Hosts.isLoopback(u.getHost())) throw new IllegalArgumentException("Plain http:// is allowed only for this phone itself (127.0.0.1 or localhost). Use https:// for other machines.");
    } else if (!scheme.equals("https")) throw new IllegalArgumentException("Use an https:// address.");
    if (u.getRawUserInfo() != null) throw new IllegalArgumentException("Put no user name or password in the address; add a token instead.");
    if (u.getFragment() != null) throw new IllegalArgumentException("Leave out the # part.");
    return raw;
  }

  // ------------------------------------------------------------------ per-bot choices

  /** One bot's permission to use one server. */
  public static final class Grant {
    public final Set<String> tools = new LinkedHashSet<>();
    public final Set<String> noAsk = new LinkedHashSet<>();
  }

  public static Grant grant(Db db, long bot, Server s) {
    Grant g = new Grant();
    JSONObject r = db.one("SELECT tools,workspace FROM bot_connectors WHERE bot=? AND connector=?", bot, s.connector());
    if (r == null) return g;
    try {
      JSONArray t = new JSONArray(r.optString("tools"));
      for (int i = 0; i < t.length(); i++) g.tools.add(t.optString(i));
    } catch (JSONException e) {
      return new Grant();
    }
    g.noAsk.addAll(noAsk(r.optString("workspace")));
    g.noAsk.retainAll(g.tools);
    return g;
  }

  /**
   * Stores which tools the bot may use and which of them run without asking. A tool runs without asking only
   * when the server listed it as read-only; anything else is silently kept on "ask".
   *
   * @param readOnly tool names the server marked read-only when the owner chose
   */
  public static void setGrant(Db db, long bot, Server s, Collection<String> tools, Collection<String> noAsk, Set<String> readOnly) {
    if (tools.isEmpty()) {
      db.update("DELETE FROM bot_connectors WHERE bot=? AND connector=?", bot, s.connector());
      return;
    }
    JSONArray t = new JSONArray();
    for (String x : tools) if (x.matches("[A-Za-z0-9_-]{1,36}")) t.put(x);
    StringBuilder w = new StringBuilder(WORKSPACE);
    List<String> quiet = new ArrayList<>();
    for (String x : noAsk) if (tools.contains(x) && readOnly.contains(x) && x.matches("[A-Za-z0-9_-]{1,36}")) quiet.add(x);
    if (!quiet.isEmpty()) w.append(NOASK).append(String.join(",", quiet));
    db.update("INSERT OR REPLACE INTO bot_connectors(bot,connector,profile,tools,workspace,auto) VALUES(?,?,0,?,?,1)", bot, s.connector(), t.toString(), w.toString());
  }

  static Set<String> noAsk(String workspace) {
    Set<String> out = new HashSet<>();
    int k = workspace == null ? -1 : workspace.indexOf(NOASK);
    if (k < 0) return out;
    for (String x : workspace.substring(k + NOASK.length()).split(",")) if (!x.isEmpty()) out.add(x);
    return out;
  }

  // ------------------------------------------------------------------ client

  /** Network access, replaced in tests. Returns status, content type, session header and body. */
  public interface Http {
    Response send(String url, String body, Map<String, String> headers, String pin) throws Exception;
  }

  public static final class Response {
    public int status;
    public String type = "", session = "", body = "", auth = "";
  }

  public static final Http LIVE = McpTools::post;

  /** The older HTTP+SSE transport's long-lived event stream, replaced in tests. */
  public interface Sse {
    Events open(String url, Map<String, String> headers, String pin) throws Exception;
  }

  /** Server-sent events in arrival order. {@link #next} returns null when the stream ends. */
  public interface Events extends Closeable {
    Event next() throws IOException;
  }

  public static final class Event {
    public final String name, data;

    public Event(String name, String data) {
      this.name = name;
      this.data = data;
    }
  }

  public static final Sse LIVE_SSE = McpTools::openEvents;

  /** Why the new transport's start failed in a way that means "try the older transport". */
  private static final class Fallback extends Exception {
    Fallback(int status) {
      super("HTTP " + status);
    }
  }

  /**
   * One server's session for one chat request. Not thread-safe; ToolLoop calls it from one thread. Close it when the
   * request ends: with the older transport it holds an open event stream.
   */
  public static final class Client implements Closeable {
    private final Server server;
    private final String token;
    private final Http http;
    private final Sse sse;
    private String session = "", version = PROTOCOL, endpoint = "";
    private Events events;
    private boolean ready;
    private int nextId = 1;

    /** Streamable HTTP only. */
    public Client(Server server, String token, Http http) {
      this(server, token, http, null);
    }

    /**
     * Streamable HTTP first; when {@code sse} is set and the server answers the first POST with a 4xx other than
     * 401, 403 or 429, the older HTTP+SSE transport, as the MCP specification's compatibility section describes.
     */
    public Client(Server server, String token, Http http, Sse sse) {
      this.server = server;
      this.token = token == null ? "" : token;
      this.http = http;
      this.sse = sse;
    }

    /** True once the older HTTP+SSE transport is in use. */
    public boolean legacy() {
      return events != null;
    }

    private void start() throws Exception {
      if (ready) return;
      JSONObject init;
      try {
        init = rpc("initialize", initParams(PROTOCOL));
      } catch (Fallback f) {
        openLegacy();
        init = rpc("initialize", initParams(LEGACY_PROTOCOL));
      }
      String v = init.optString("protocolVersion", version);
      if (v.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")) version = v;
      notifyInitialized();
      ready = true;
    }

    private static JSONObject initParams(String protocol) throws JSONException {
      return new JSONObject()
          .put("protocolVersion", protocol)
          .put("capabilities", new JSONObject())
          .put("clientInfo", new JSONObject().put("name", "VictorBots").put("version", "0.2.0"));
    }

    /** GETs the server address for its event stream and waits for the {@code endpoint} event naming where to POST. */
    private void openLegacy() throws Exception {
      version = LEGACY_PROTOCOL;
      Map<String, String> h = new LinkedHashMap<>();
      h.put("Accept", "text/event-stream");
      if (!token.isEmpty()) h.put("Authorization", "Bearer " + token);
      events = sse.open(server.url, h, server.pin);
      for (int i = 0; i < 16; i++) {
        Event e = events.next();
        if (e == null) break;
        if (e.name.equals("endpoint")) {
          endpoint = legacyEndpoint(server.url, e.data);
          return;
        }
      }
      close();
      throw new IllegalStateException("the server does not speak MCP over HTTP (no endpoint event)");
    }

    @Override
    public void close() {
      Events e = events;
      if (e == null) return;
      try {
        e.close();
      } catch (IOException ignored) {
        // closing a finished stream
      }
    }

    /** {@code tools/list}: name, description, input schema and the server's read-only hint. */
    public List<JSONObject> tools() throws Exception {
      start();
      List<JSONObject> out = new ArrayList<>();
      String cursor = null;
      for (int page = 0; page < MAX_PAGES && out.size() < MAX_TOOLS; page++) {
        JSONObject params = new JSONObject();
        if (cursor != null) params.put("cursor", cursor);
        JSONObject r = rpc("tools/list", params);
        JSONArray a = r.optJSONArray("tools");
        if (a != null)
          for (int i = 0; i < a.length() && out.size() < MAX_TOOLS; i++) {
            JSONObject t = a.optJSONObject(i);
            if (t != null && t.optString("name").matches("[A-Za-z0-9_-]{1,36}")) out.add(t);
          }
        cursor = r.optString("nextCursor", "");
        if (cursor.isEmpty()) break;
      }
      return out;
    }

    /** {@code tools/call}: returns {"is_error","text"} with every content item turned into text. */
    public JSONObject call(String tool, JSONObject args) throws Exception {
      start();
      JSONObject r = rpc("tools/call", new JSONObject().put("name", tool).put("arguments", args == null ? new JSONObject() : args));
      return new JSONObject().put("is_error", r.optBoolean("isError")).put("text", contentText(r));
    }

    private void notifyInitialized() throws Exception {
      JSONObject msg = new JSONObject().put("jsonrpc", "2.0").put("method", "notifications/initialized");
      Response res = http.send(legacy() ? endpoint : server.url, msg.toString(), headers(), server.pin);
      if (res.status >= 300) throw new IllegalStateException("the server refused the start (HTTP " + res.status + ")");
    }

    private JSONObject rpc(String method, JSONObject params) throws Exception {
      int id = nextId++;
      JSONObject msg = new JSONObject().put("jsonrpc", "2.0").put("id", id).put("method", method).put("params", params);
      if (legacy()) return unwrap(legacyRpc(id, msg), id);
      Response res = http.send(server.url, msg.toString(), headers(), server.pin);
      if (res.status == 401 && McpAuth.challenge(res.auth).containsKey("resource_metadata"))
        throw new IllegalStateException("the server needs a sign-in: tap Sign in for " + server.id + " in More → MCP servers on this phone");
      if (res.status == 401 || res.status == 403) throw new IllegalStateException("the server refused access (HTTP " + res.status + "); check its token");
      if (!ready && sse != null && method.equals("initialize") && res.status >= 400 && res.status < 500 && res.status != 429) throw new Fallback(res.status);
      if (res.status == 404 && !session.isEmpty()) throw new IllegalStateException("the server ended the session (HTTP 404)");
      if (res.status < 200 || res.status >= 300) throw new IllegalStateException("HTTP " + res.status);
      if (!res.session.isEmpty() && session.isEmpty()) {
        if (!res.session.matches("[\\x21-\\x7e]{1,200}")) throw new IllegalStateException("the server sent an unusable session id");
        session = res.session;
      }
      JSONObject reply = res.type.toLowerCase(Locale.ROOT).startsWith("text/event-stream") ? fromEvents(res.body, id) : new JSONObject(res.body);
      return unwrap(reply, id);
    }

    /** Older transport: POST to the endpoint (any 2xx, usually 202), then the answer arrives as a {@code message} event. */
    private JSONObject legacyRpc(int id, JSONObject msg) throws Exception {
      Response res = http.send(endpoint, msg.toString(), headers(), server.pin);
      if (res.status == 401 || res.status == 403) throw new IllegalStateException("the server refused access (HTTP " + res.status + "); check its token");
      if (res.status < 200 || res.status >= 300) throw new IllegalStateException("HTTP " + res.status);
      for (int seen = 0; seen < 256; seen++) {
        Event e = events.next();
        if (e == null) break;
        if (!e.name.equals("message")) continue;
        try {
          JSONObject o = new JSONObject(e.data);
          if (o.optInt("id", -1) == id && (o.has("result") || o.has("error"))) return o;
        } catch (JSONException ignored) {
          // not JSON: skip this event
        }
      }
      throw new IllegalStateException("the server's event stream ended without an answer");
    }

    private JSONObject unwrap(JSONObject reply, int id) {
      if (reply.optInt("id", -1) != id) throw new IllegalStateException("the server's answer did not match the request");
      JSONObject err = reply.optJSONObject("error");
      if (err != null) throw new IllegalStateException("the server answered with an error: " + Redact.snippet(err.optString("message"), 160));
      JSONObject result = reply.optJSONObject("result");
      if (result == null) throw new IllegalStateException("the server's answer had no result");
      return result;
    }

    private Map<String, String> headers() {
      Map<String, String> h = new LinkedHashMap<>();
      h.put("Content-Type", "application/json");
      h.put("Accept", "application/json, text/event-stream");
      if (!legacy() && (ready || !session.isEmpty())) h.put("MCP-Protocol-Version", version);
      if (!session.isEmpty()) h.put("Mcp-Session-Id", session);
      if (!token.isEmpty()) h.put("Authorization", "Bearer " + token);
      return h;
    }
  }

  /** The JSON-RPC response with {@code id} among server-sent events; other messages are ignored. */
  static JSONObject fromEvents(String body, int id) throws JSONException {
    StringBuilder data = new StringBuilder();
    for (String line : (body + "\n\n").replace("\r\n", "\n").split("\n", -1)) {
      if (line.startsWith("data:")) {
        if (data.length() > 0) data.append('\n');
        data.append(line.substring(5).startsWith(" ") ? line.substring(6) : line.substring(5));
      } else if (line.isEmpty() && data.length() > 0) {
        String d = data.toString();
        data.setLength(0);
        try {
          JSONObject o = new JSONObject(d);
          if (o.optInt("id", -1) == id && (o.has("result") || o.has("error"))) return o;
        } catch (JSONException ignored) {
          // not JSON: skip this event
        }
      }
    }
    throw new IllegalStateException("the server's event stream ended without an answer");
  }

  /**
   * The older transport's POST address from its {@code endpoint} event: a relative or absolute address that must
   * stay on the server's own origin (same scheme, host and port), with no user info or fragment. Anything else is
   * refused, so a server cannot send the phone's calls, or its token, somewhere else.
   */
  public static String legacyEndpoint(String serverUrl, String data) {
    String d = data == null ? "" : data.trim();
    if (d.isEmpty() || d.length() > 2048 || !d.matches("[\\x21-\\x7e]+")) throw new IllegalStateException("the server's endpoint event is unusable");
    URI base, u;
    try {
      base = new URI(serverUrl);
      u = base.resolve(new URI(d));
    } catch (Exception e) {
      throw new IllegalStateException("the server's endpoint event is not an address");
    }
    if (u.getRawUserInfo() != null || u.getRawFragment() != null) throw new IllegalStateException("the server's endpoint has a user name or # part");
    if (!Hosts.origin(u.toString()).equalsIgnoreCase(Hosts.origin(serverUrl)) || !String.valueOf(u.getScheme()).equalsIgnoreCase(base.getScheme()))
      throw new IllegalStateException("the server's endpoint points to another address (" + Redact.snippet(String.valueOf(u.getHost()), 60) + "), which is not used");
    return u.toString();
  }

  /** Reads server-sent events from a stream: {@code event:} and {@code data:} lines, comments skipped, bounded. */
  public static final class EventReader implements Events {
    private final InputStream in;
    private final Closeable onClose;
    private long total;
    private final long maxTotal;

    public EventReader(InputStream in, Closeable onClose, long maxTotal) {
      this.in = in;
      this.onClose = onClose;
      this.maxTotal = maxTotal;
    }

    @Override
    public Event next() throws IOException {
      String name = "message";
      StringBuilder data = null;
      while (true) {
        String line = line();
        if (line == null) return data == null ? null : new Event(name, data.toString());
        if (line.isEmpty()) {
          if (data != null) return new Event(name, data.toString());
          name = "message";
          continue;
        }
        if (line.startsWith(":")) continue;
        int c = line.indexOf(':');
        String field = c < 0 ? line : line.substring(0, c);
        String value = c < 0 ? "" : line.substring(c + 1).startsWith(" ") ? line.substring(c + 2) : line.substring(c + 1);
        if (field.equals("event")) name = value.isEmpty() ? "message" : value;
        else if (field.equals("data")) {
          if (data == null) data = new StringBuilder();
          else data.append('\n');
          if (data.length() + value.length() > MAX_BYTES) throw new IOException("an event was larger than " + (MAX_BYTES / 1024) + " KB");
          data.append(value);
        }
      }
    }

    /** One line without its end (LF, CR or CRLF); null at the end of the stream. */
    private String line() throws IOException {
      ByteArrayOutputStream b = new ByteArrayOutputStream();
      while (true) {
        int ch = in.read();
        if (ch < 0) return b.size() == 0 ? null : b.toString("UTF-8");
        if (++total > maxTotal) throw new IOException("the event stream was larger than " + (maxTotal / 1024) + " KB");
        if (ch == '\n') return b.toString("UTF-8");
        if (ch == '\r') {
          in.mark(1);
          int n = in.read();
          if (n != '\n' && n >= 0) in.reset();
          return b.toString("UTF-8");
        }
        if (b.size() >= MAX_BYTES) throw new IOException("an event line was larger than " + (MAX_BYTES / 1024) + " KB");
        b.write(ch);
      }
    }

    @Override
    public void close() throws IOException {
      try {
        in.close();
      } finally {
        if (onClose != null) onClose.close();
      }
    }
  }

  /** GET for the older transport's event stream: same rules as {@link #post}, 30 s per read, 8 MB in all. */
  static Events openEvents(String url, Map<String, String> headers, String pin) throws Exception {
    URI u = new URI(url);
    boolean plain = "http".equalsIgnoreCase(u.getScheme());
    if (plain && !Hosts.isLoopback(u.getHost())) throw new IllegalArgumentException("plain http only to this phone");
    if (!plain && !"https".equalsIgnoreCase(u.getScheme())) throw new IllegalArgumentException("only https");
    HttpURLConnection c = (HttpURLConnection) u.toURL().openConnection();
    boolean ok = false;
    try {
      if (c instanceof HttpsURLConnection && pin != null && !pin.isEmpty()) {
        ((HttpsURLConnection) c).setSSLSocketFactory(Tls.pinnedFactory(pin));
        ((HttpsURLConnection) c).setHostnameVerifier(Tls.PIN_ONLY);
      }
      c.setInstanceFollowRedirects(false);
      c.setUseCaches(false);
      c.setConnectTimeout(8000);
      c.setReadTimeout(30000);
      c.setRequestMethod("GET");
      for (Map.Entry<String, String> h : headers.entrySet()) c.setRequestProperty(h.getKey(), h.getValue());
      int status = c.getResponseCode();
      if (status == 401 || status == 403) throw new IllegalStateException("the server refused access (HTTP " + status + "); check its token");
      if (status >= 300 && status < 400) throw new IllegalStateException("the server answered with a redirect, which is not followed");
      String type = c.getContentType() == null ? "" : c.getContentType().toLowerCase(Locale.ROOT);
      if (status != 200 || !type.startsWith("text/event-stream")) throw new IllegalStateException("the server does not speak MCP over HTTP (HTTP " + status + ")");
      Events e = new EventReader(new java.io.BufferedInputStream(c.getInputStream()), c::disconnect, 8L * MAX_BYTES);
      ok = true;
      return e;
    } finally {
      if (!ok) c.disconnect();
    }
  }

  /** Text for the model: text items as written, other items named but not passed on. */
  static String contentText(JSONObject result) {
    StringBuilder b = new StringBuilder();
    JSONArray content = result.optJSONArray("content");
    if (content != null)
      for (int i = 0; i < content.length(); i++) {
        JSONObject c = content.optJSONObject(i);
        if (c == null) continue;
        String type = c.optString("type");
        if (b.length() > 0) b.append('\n');
        if (type.equals("text")) b.append(c.optString("text"));
        else if (type.equals("resource")) {
          JSONObject r = c.optJSONObject("resource");
          b.append(r != null && r.has("text") ? r.optString("text") : "[a file was returned; VictorBots does not pass files on]");
        } else b.append("[").append(type.isEmpty() ? "unknown" : type.replaceAll("[^a-z_]", "")).append(" content omitted]");
      }
    if (b.length() == 0 && result.has("structuredContent")) b.append(String.valueOf(result.opt("structuredContent")));
    return b.toString();
  }

  /** POST with no redirects, bounded body, pin when set. HTTP only to loopback (checked again here). */
  static Response post(String url, String body, Map<String, String> headers, String pin) throws Exception {
    URI u = new URI(url);
    boolean plain = "http".equalsIgnoreCase(u.getScheme());
    if (plain && !Hosts.isLoopback(u.getHost())) throw new IllegalArgumentException("plain http only to this phone");
    if (!plain && !"https".equalsIgnoreCase(u.getScheme())) throw new IllegalArgumentException("only https");
    HttpURLConnection c = (HttpURLConnection) u.toURL().openConnection();
    try {
      if (c instanceof HttpsURLConnection && pin != null && !pin.isEmpty()) {
        ((HttpsURLConnection) c).setSSLSocketFactory(Tls.pinnedFactory(pin));
        ((HttpsURLConnection) c).setHostnameVerifier(Tls.PIN_ONLY);
      }
      c.setInstanceFollowRedirects(false);
      c.setUseCaches(false);
      c.setConnectTimeout(8000);
      c.setReadTimeout(30000);
      c.setRequestMethod("POST");
      c.setDoOutput(true);
      for (Map.Entry<String, String> h : headers.entrySet()) c.setRequestProperty(h.getKey(), h.getValue());
      byte[] b = body.getBytes(StandardCharsets.UTF_8);
      c.setFixedLengthStreamingMode(b.length);
      try (OutputStream o = c.getOutputStream()) {
        o.write(b);
      }
      Response r = new Response();
      r.status = c.getResponseCode();
      r.type = c.getContentType() == null ? "" : c.getContentType();
      String sid = c.getHeaderField("Mcp-Session-Id");
      r.session = sid == null ? "" : sid.trim();
      String www = c.getHeaderField("WWW-Authenticate");
      r.auth = www == null ? "" : www;
      if (r.status >= 300 && r.status < 400) throw new IllegalStateException("the server answered with a redirect, which is not followed");
      InputStream in = r.status >= 400 ? c.getErrorStream() : c.getInputStream();
      r.body = in == null ? "" : read(in);
      return r;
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

  // ------------------------------------------------------------------ routing

  /** The token to send to a server ("" for none). */
  public interface TokenSource {
    String token(Server s) throws Exception;
  }

  /** Asks the owner, on screen, whether one tool call may run. Must answer false when nobody can see it. */
  public interface Confirm {
    boolean allow(String server, String tool, String argsJson, Provider.Cancel cancel);
  }

  /**
   * Sends {@code phone-mcp-*} connectors to the phone's MCP client and everything else to {@code next}
   * (web search, then the PC runner).
   */
  public static final class Routing implements ToolLoop.Host, Closeable {
    private final ToolLoop.Host next;
    private final KV kv;
    private final Secrets secrets;
    private final Http http;
    private final Sse sse;
    private final Policy.Mode mode;
    private final boolean ownerConfirmed;
    private final Confirm confirm;
    private final Provider.Cancel cancel;
    private final Map<String, Client> clients = new HashMap<>();
    private final Map<String, Set<String>> readOnly = new HashMap<>();
    private TokenSource tokens;

    public Routing(ToolLoop.Host next, KV kv, Secrets secrets, Http http, Policy.Mode mode, boolean ownerConfirmed, Confirm confirm, Provider.Cancel cancel) {
      this(next, kv, secrets, http, null, mode, ownerConfirmed, confirm, cancel);
    }

    /** With {@code sse} set, servers on the older HTTP+SSE transport work too. Close it when the request ends. */
    public Routing(ToolLoop.Host next, KV kv, Secrets secrets, Http http, Sse sse, Policy.Mode mode, boolean ownerConfirmed, Confirm confirm, Provider.Cancel cancel) {
      this.next = next;
      this.kv = kv;
      this.secrets = secrets;
      this.http = http;
      this.sse = sse;
      this.mode = mode;
      this.ownerConfirmed = ownerConfirmed;
      this.confirm = confirm;
      this.cancel = cancel;
    }

    private Server server(String connector) {
      Server s = McpTools.server(kv, connector.substring(PREFIX.length()));
      if (s == null) throw new IllegalStateException("this MCP server was removed");
      return s;
    }

    /** Where tokens come from: by default the stored bearer token; BotApp passes one that refreshes OAuth sign-ins. */
    public Routing withTokens(TokenSource t) {
      tokens = t;
      return this;
    }

    private Client client(Server s) throws Exception {
      Client c = clients.get(s.id);
      if (c == null) {
        String token;
        if (tokens != null) token = tokens.token(s);
        else
          try {
            token = secrets.read(s.secretId(), s.binding());
          } catch (SecurityException e) {
            throw new IllegalStateException("the stored token no longer matches this server's address or pin; enter it again");
          }
        c = new Client(s, token, http, sse);
        clients.put(s.id, c);
      }
      return c;
    }

    private Policy.Decision decide(Server s) {
      return Policy.decide(mode, s.kind(), Policy.Purpose.CHAT, ownerConfirmed);
    }

    @Override
    public JSONObject tools(String connector, String workspace) throws Exception {
      if (!connector.startsWith(PREFIX)) return next.tools(connector, workspace);
      Server s = server(connector);
      Policy.Decision d = decide(s);
      if (!d.allowed) throw new IllegalStateException(d.reason);
      JSONArray out = new JSONArray();
      Set<String> ro = new HashSet<>();
      for (JSONObject t : client(s).tools()) {
        JSONObject ann = t.optJSONObject("annotations");
        if (ann != null && ann.optBoolean("readOnlyHint", false)) ro.add(t.optString("name"));
        JSONObject schema = t.optJSONObject("inputSchema");
        out.put(new JSONObject().put("name", t.optString("name")).put("description", t.optString("description")).put("input_schema", schema == null ? new JSONObject().put("type", "object") : schema));
      }
      readOnly.put(s.id, ro);
      return new JSONObject().put("tools", out);
    }

    @Override
    public JSONObject call(String connector, String tool, JSONObject args, String workspace) throws Exception {
      if (!connector.startsWith(PREFIX)) return next.call(connector, tool, args, workspace);
      Server s = server(connector);
      Policy.Decision d = decide(s);
      if (!d.allowed) return result(true, "Not run: " + d.reason);
      Set<String> ro = readOnly.containsKey(s.id) ? readOnly.get(s.id) : new HashSet<String>();
      boolean quiet = noAsk(workspace).contains(tool) && ro.contains(tool);
      if (!quiet) {
        String shown = args == null ? "{}" : args.toString(2);
        if (confirm == null || !confirm.allow(s.id, tool, shown, cancel)) return result(true, "Not run: the owner did not allow this call. Do not retry it; say what you would have done instead.");
      }
      return client(s).call(tool, args);
    }

    /** Ends every open event stream (older transport). Safe to call more than once. */
    @Override
    public void close() {
      for (Client c : clients.values()) c.close();
      clients.clear();
    }
  }

  static JSONObject result(boolean error, String text) {
    try {
      return new JSONObject().put("is_error", error).put("text", text);
    } catch (JSONException e) {
      throw new IllegalStateException(e);
    }
  }

  private McpTools() {}
}
