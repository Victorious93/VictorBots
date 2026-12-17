import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.victorious.bots.*;
import java.io.*;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

/**
 * Victorious Framework: the older MCP transport (HTTP+SSE, protocol 2024-11-05) as a fallback. A real local server on
 * 127.0.0.1 answers the new transport's POST with 405, serves an event stream on GET whose first event names the POST
 * endpoint, and answers each POST on that stream.
 */
public final class McpLegacyTest {
  /** A small HTTP+SSE MCP server. */
  static final class Legacy {
    final HttpServer http;
    final BlockingQueue<String> push = new LinkedBlockingQueue<>();
    final List<String> posts = Collections.synchronizedList(new ArrayList<>());
    final List<Map<String, List<String>>> postHeaders = Collections.synchronizedList(new ArrayList<>());
    final List<String> getAuth = Collections.synchronizedList(new ArrayList<>());
    volatile String endpoint = "/messages?sessionId=abc123";
    volatile int newStyleStatus = 405, postStatus = 202;
    volatile boolean streamOpen;
    final CountDownLatch streamClosed = new CountDownLatch(1);

    Legacy() throws IOException {
      http = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
      http.setExecutor(Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r);
        t.setDaemon(true);
        return t;
      }));
      http.createContext("/sse", this::sse);
      http.createContext("/messages", this::messages);
      http.start();
    }

    String base(String path) {
      return "http://127.0.0.1:" + http.getAddress().getPort() + path;
    }

    void sse(HttpExchange ex) throws IOException {
      if (ex.getRequestMethod().equals("POST")) {
        drain(ex);
        ex.sendResponseHeaders(newStyleStatus, -1);
        ex.close();
        return;
      }
      getAuth.add(String.valueOf(ex.getRequestHeaders().getFirst("Authorization")));
      ex.getResponseHeaders().add("Content-Type", "text/event-stream");
      ex.sendResponseHeaders(200, 0);
      OutputStream o = ex.getResponseBody();
      streamOpen = true;
      try {
        write(o, ": hello\r\n\r\nevent: endpoint\r\ndata: " + endpoint + "\r\n\r\n");
        while (true) {
          String ev = push.poll(10, TimeUnit.SECONDS);
          if (ev == null || ev.equals("END")) break;
          write(o, ev);
        }
      } catch (InterruptedException | IOException e) {
        // the client went away
      } finally {
        streamOpen = false;
        streamClosed.countDown();
        try {
          ex.close();
        } catch (Exception ignored) {
        }
      }
    }

    static void write(OutputStream o, String s) throws IOException {
      o.write(s.getBytes(StandardCharsets.UTF_8));
      o.flush();
    }

    void messages(HttpExchange ex) throws IOException {
      String body = drain(ex);
      posts.add(ex.getRequestURI().toString() + " " + body);
      postHeaders.add(new HashMap<>(ex.getRequestHeaders()));
      ex.sendResponseHeaders(postStatus, -1);
      ex.close();
      try {
        JSONObject m = new JSONObject(body);
        if (!m.has("id")) return;
        int id = m.getInt("id");
        String method = m.optString("method");
        JSONObject result;
        if (method.equals("initialize")) result = new JSONObject().put("protocolVersion", "2024-11-05").put("capabilities", new JSONObject()).put("serverInfo", new JSONObject().put("name", "old"));
        else if (method.equals("tools/list")) result = new JSONObject().put("tools", new JSONArray().put(new JSONObject().put("name", "echo").put("description", "Echo").put("inputSchema", new JSONObject().put("type", "object"))));
        else if (method.equals("tools/call") && !m.getJSONObject("params").optString("name").equals("nope")) result = new JSONObject().put("content", new JSONArray().put(new JSONObject().put("type", "text").put("text", "echo:" + m.getJSONObject("params").getJSONObject("arguments").optString("say"))));
        else {
          push.add("event: message\ndata: " + new JSONObject().put("jsonrpc", "2.0").put("id", id).put("error", new JSONObject().put("code", -32601).put("message", "no such method")) + "\n\n");
          return;
        }
        // Noise first: a ping request from the server, an unrelated answer, a non-JSON event.
        push.add("event: message\ndata: {\"jsonrpc\":\"2.0\",\"id\":99,\"method\":\"ping\"}\n\n");
        push.add("event: message\ndata: {\"jsonrpc\":\"2.0\",\"id\":" + (id + 1000) + ",\"result\":{}}\n\n");
        push.add("event: other\ndata: not json\n\n");
        String json = new JSONObject().put("jsonrpc", "2.0").put("id", id).put("result", result).toString();
        int cut = json.indexOf(",\"id\""); // split between tokens: data lines are joined with a newline
        push.add("event: message\ndata: " + json.substring(0, cut) + "\ndata: " + json.substring(cut) + "\n\n");
      } catch (JSONException e) {
        throw new IOException(e);
      }
    }

    static String drain(HttpExchange ex) throws IOException {
      ByteArrayOutputStream b = new ByteArrayOutputStream();
      try (InputStream in = ex.getRequestBody()) {
        byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
      }
      return new String(b.toByteArray(), StandardCharsets.UTF_8);
    }
  }

  public static void main(String[] a) {
    int code = 0;
    try {
      run();
    } catch (Throwable t) {
      t.printStackTrace();
      code = 1;
    }
    System.exit(code != 0 ? code : T.failed > 0 ? 1 : 0);
  }

  static void run() throws Exception {
    // ---- event reader
    McpTools.Events ev = reader(": comment\r\nevent: endpoint\r\ndata: /m?s=1\r\n\r\ndata: a\ndata: b\n\nevent: x\rdata: c\r\r\ndata: tail");
    McpTools.Event e1 = ev.next(), e2 = ev.next(), e3 = ev.next(), e4 = ev.next(), e5 = ev.next();
    T.check("endpoint event with CRLF lines and a comment before it", e1 != null && e1.name.equals("endpoint") && e1.data.equals("/m?s=1"));
    T.check("unnamed event is 'message', data lines joined by a newline", e2 != null && e2.name.equals("message") && e2.data.equals("a\nb"));
    T.check("CR-only line ends work", e3 != null && e3.name.equals("x") && e3.data.equals("c"));
    T.check("a last event without a blank line is still read", e4 != null && e4.data.equals("tail"));
    T.check("end of stream gives null", e5 == null);
    StringBuilder big = new StringBuilder("data: ");
    for (int i = 0; i < McpTools.MAX_BYTES + 10; i++) big.append('x');
    T.check("an oversized event is refused", ioFails(() -> reader(big + "\n\n").next()));
    T.check("the stream's total size is bounded", ioFails(() -> {
      McpTools.Events r = new McpTools.EventReader(new ByteArrayInputStream(new byte[5000]), null, 4096);
      while (r.next() != null) {
      }
    }));

    // ---- endpoint address
    String srvUrl = "https://mcp.example.com:8443/sse";
    T.eq("relative endpoint resolves on the server's origin", "https://mcp.example.com:8443/messages?sessionId=1", McpTools.legacyEndpoint(srvUrl, "/messages?sessionId=1"));
    T.eq("absolute endpoint on the same origin is kept", "https://mcp.example.com:8443/m", McpTools.legacyEndpoint(srvUrl, "https://mcp.example.com:8443/m"));
    T.throwsIae("endpoint on another host is refused", () -> McpTools.legacyEndpoint(srvUrl, "https://evil.example/m"));
    T.throwsIae("endpoint on another port is refused", () -> McpTools.legacyEndpoint(srvUrl, "https://mcp.example.com:9999/m"));
    T.throwsIae("endpoint downgraded to http is refused", () -> McpTools.legacyEndpoint(srvUrl, "http://mcp.example.com:8443/m"));
    T.throwsIae("protocol-relative endpoint to another host is refused", () -> McpTools.legacyEndpoint(srvUrl, "//evil.example/m"));
    T.throwsIae("endpoint with user info is refused", () -> McpTools.legacyEndpoint(srvUrl, "https://u:p@mcp.example.com:8443/m"));
    T.throwsIae("endpoint with a fragment is refused", () -> McpTools.legacyEndpoint(srvUrl, "/m#x"));
    T.throwsIae("empty endpoint is refused", () -> McpTools.legacyEndpoint(srvUrl, "  "));
    T.throwsIae("endpoint with spaces or control characters is refused", () -> McpTools.legacyEndpoint(srvUrl, "/m x"));

    // ---- end to end against a real local server
    Legacy srv = new Legacy();
    Fakes.MemKV kv = new Fakes.MemKV();
    McpTools.Server s = McpTools.save(kv, "old", srv.base("/sse"), "");
    McpTools.Client c = new McpTools.Client(s, "tok-1", McpTools.LIVE, McpTools.LIVE_SSE);
    List<JSONObject> tools = c.tools();
    T.check("falls back to the older transport after HTTP 405", c.legacy());
    T.check("tools listed over the event stream", tools.size() == 1 && tools.get(0).optString("name").equals("echo"));
    T.check("token sent on the stream's GET", srv.getAuth.size() == 1 && srv.getAuth.get(0).equals("Bearer tok-1"));
    String init = srv.posts.get(0);
    T.check("initialize posted to the endpoint with the older protocol version", init.startsWith("/messages?sessionId=abc123 ") && init.contains("\"protocolVersion\":\"2024-11-05\""));
    T.check("initialized notification posted to the endpoint", srv.posts.get(1).contains("notifications/initialized"));
    boolean noVersionHeader = true, auth = true;
    for (Map<String, List<String>> h : srv.postHeaders) {
      for (String k : h.keySet()) if (k.equalsIgnoreCase("MCP-Protocol-Version") || k.equalsIgnoreCase("Mcp-Session-Id")) noVersionHeader = false;
      List<String> au = h.get("Authorization");
      if (au == null || !au.get(0).equals("Bearer tok-1")) auth = false;
    }
    T.check("no new-transport headers on the older transport", noVersionHeader);
    T.check("token sent on every POST", auth);
    JSONObject r = c.call("echo", new JSONObject().put("say", "hi"));
    T.check("tool call answered over the stream, past noise events", !r.optBoolean("is_error") && r.optString("text").equals("echo:hi"));
    T.check("unknown method: the server's error is reported", isErr(() -> c.call("nope", new JSONObject())));
    T.check("stream still open before close", srv.streamOpen);
    c.close();
    T.check("close ends the event stream", closedSoon(srv));
    c.close();
    T.check("closing twice is harmless", true);

    // a POST the endpoint refuses
    Legacy srv2 = new Legacy();
    srv2.postStatus = 500;
    McpTools.Client c2 = new McpTools.Client(McpTools.save(kv, "old2", srv2.base("/sse"), ""), "", McpTools.LIVE, McpTools.LIVE_SSE);
    T.check("endpoint answering HTTP 500 is an error", isErr(c2::tools));
    c2.close();

    // an endpoint on another address: nothing is posted there
    Legacy srv3 = new Legacy();
    srv3.endpoint = "http://127.0.0.2:" + srv3.http.getAddress().getPort() + "/messages";
    McpTools.Client c3 = new McpTools.Client(McpTools.save(kv, "old3", srv3.base("/sse"), ""), "", McpTools.LIVE, McpTools.LIVE_SSE);
    T.check("endpoint on another address is refused", isErr(c3::tools) && srv3.posts.isEmpty());
    c3.close();

    // no fallback without the stream opener, or on access refusals
    Legacy srv4 = new Legacy();
    T.check("without an event-stream opener there is no fallback", isErr(() -> new McpTools.Client(McpTools.save(kv, "old4", srv4.base("/sse"), ""), "", McpTools.LIVE).tools()) && srv4.getAuth.isEmpty());
    srv4.newStyleStatus = 401;
    T.check("HTTP 401 does not fall back", isErr(() -> new McpTools.Client(McpTools.save(kv, "old5", srv4.base("/sse"), ""), "", McpTools.LIVE, McpTools.LIVE_SSE).tools()) && srv4.getAuth.isEmpty());
    srv4.newStyleStatus = 429;
    T.check("HTTP 429 does not fall back", isErr(() -> new McpTools.Client(McpTools.save(kv, "old6", srv4.base("/sse"), ""), "", McpTools.LIVE, McpTools.LIVE_SSE).tools()) && srv4.getAuth.isEmpty());

    // a GET that is not an event stream
    T.check("a server with no event stream is an error", isErr(() -> McpTools.LIVE_SSE.open(srv4.base("/messages"), new HashMap<String, String>(), "")));
    T.check("plain http to another machine is refused before connecting", isErr(() -> McpTools.LIVE_SSE.open("http://192.168.1.5/sse", new HashMap<String, String>(), "")));

    // routing closes its clients
    Legacy srv5 = new Legacy();
    McpTools.Server s5 = McpTools.save(kv, "old7", srv5.base("/sse"), "");
    Fakes.MemSecrets sec = new Fakes.MemSecrets();
    McpTools.Routing route = new McpTools.Routing(new NoNext(), kv, sec, McpTools.LIVE, McpTools.LIVE_SSE, Policy.Mode.ALLOW_CLOUD, false, (sv, tl, ar, cn) -> true, null);
    T.check("routing lists the older server's tools", route.tools(s5.connector(), "phone").getJSONArray("tools").length() == 1);
    T.check("routing calls the older server's tool", route.call(s5.connector(), "echo", new JSONObject().put("say", "yo"), "phone").optString("text").equals("echo:yo"));
    route.close();
    T.check("routing close ends the stream", closedSoon(srv5));

    // source checks
    String bot = new String(Files.readAllBytes(Paths.get("app/src/main/java/com/victorious/bots/BotApp.java")), StandardCharsets.UTF_8);
    T.check("chats use the older transport too and close it", bot.contains("try (McpTools.Routing host = new McpTools.Routing(") && bot.contains("McpTools.LIVE, McpTools.LIVE_SSE, mode"));
    String more = new String(Files.readAllBytes(Paths.get("app/src/main/java/com/victorious/bots/MoreScreens.java")), StandardCharsets.UTF_8);
    T.check("tool picker uses the older transport too and closes it", more.contains("try (McpTools.Client client = new McpTools.Client(s, token, McpTools.LIVE, McpTools.LIVE_SSE))"));
    String mcp = new String(Files.readAllBytes(Paths.get("app/src/main/java/com/victorious/bots/McpTools.java")), StandardCharsets.UTF_8);
    int o = mcp.indexOf("static Events openEvents(");
    String open = mcp.substring(o, mcp.indexOf("\n  }\n", o));
    T.check("event stream: no redirects, pin honoured, bounded", open.contains("setInstanceFollowRedirects(false)") && open.contains("Tls.pinnedFactory(pin)") && open.contains("8L * MAX_BYTES"));
    T.done();
  }

  /** The server notices a closed client only when it writes, so keep writing small events for up to 5 s. */
  static boolean closedSoon(Legacy srv) throws InterruptedException {
    for (int i = 0; i < 50; i++) {
      srv.push.add(": keep-alive\n\n");
      if (srv.streamClosed.await(100, TimeUnit.MILLISECONDS)) return true;
    }
    return false;
  }

  static McpTools.Events reader(String s) {
    return new McpTools.EventReader(new ByteArrayInputStream(s.getBytes(StandardCharsets.UTF_8)), null, 1L << 30);
  }

  interface Io {
    void run() throws Exception;
  }

  static boolean ioFails(Io r) {
    try {
      r.run();
      return false;
    } catch (Exception e) {
      return true;
    }
  }

  static boolean isErr(Io r) {
    try {
      r.run();
      return false;
    } catch (Exception e) {
      return e instanceof IllegalStateException || e instanceof IllegalArgumentException;
    }
  }

  static final class NoNext implements ToolLoop.Host {
    public JSONObject tools(String c, String w) {
      throw new IllegalStateException("not expected");
    }

    public JSONObject call(String c, String t, JSONObject a, String w) {
      throw new IllegalStateException("not expected");
    }
  }
}
