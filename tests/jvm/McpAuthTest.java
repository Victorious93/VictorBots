import com.victorious.bots.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import org.json.*;

/** Victorious Framework: OAuth sign-in for phone-side MCP servers (McpAuth), against scripted fake servers. */
public final class McpAuthTest {
  /** Scripted network: answers by exact URL; records every request. */
  static final class Net implements McpAuth.Web, McpTools.Http {
    final Map<String, McpTools.Response> gets = new HashMap<>(), posts = new HashMap<>();
    final List<String> log = new ArrayList<>();
    final List<String> bodies = new ArrayList<>();

    void get(String url, int status, String body) {
      gets.put(url, resp(status, body, ""));
    }

    void post(String url, int status, String body) {
      posts.put(url, resp(status, body, ""));
    }

    static McpTools.Response resp(int status, String body, String auth) {
      McpTools.Response r = new McpTools.Response();
      r.status = status;
      r.type = "application/json";
      r.body = body;
      r.auth = auth;
      return r;
    }

    @Override
    public McpTools.Response get(String url, String pin) {
      log.add("GET " + url + (pin.isEmpty() ? "" : " pin"));
      McpTools.Response r = gets.get(url);
      return r != null ? r : resp(404, "", "");
    }

    @Override
    public McpTools.Response post(String url, String body, boolean form, String pin) {
      log.add("POST " + url + (form ? " form" : " json"));
      bodies.add(body);
      McpTools.Response r = posts.get(url);
      return r != null ? r : resp(404, "", "");
    }

    McpTools.Response mcpAnswer = resp(401, "", "Bearer error=\"invalid_token\", resource_metadata=\"https://mcp.example.com/.well-known/oauth-protected-resource/mcp\", scope=\"notes.read notes.write\"");
    final List<Map<String, String>> mcpHeaders = new ArrayList<>();

    @Override
    public McpTools.Response send(String url, String body, Map<String, String> headers, String pin) {
      log.add("MCP " + url);
      mcpHeaders.add(new HashMap<>(headers));
      return mcpAnswer;
    }
  }

  static final String MCP = "https://mcp.example.com/mcp", ISSUER = "https://auth.example.com", PRM = "https://mcp.example.com/.well-known/oauth-protected-resource/mcp";

  static Net happy() throws JSONException {
    Net n = new Net();
    n.get(PRM, 200, new JSONObject().put("resource", MCP).put("authorization_servers", new JSONArray().put(ISSUER)).toString());
    n.get(ISSUER + "/.well-known/oauth-authorization-server", 200, asMeta().toString());
    n.post(ISSUER + "/register", 201, new JSONObject().put("client_id", "client-123").toString());
    n.post(ISSUER + "/token", 200, new JSONObject().put("access_token", "AT-1").put("token_type", "bearer").put("expires_in", 3600).put("refresh_token", "RT-1").toString());
    return n;
  }

  static JSONObject asMeta() throws JSONException {
    return new JSONObject()
        .put("issuer", ISSUER)
        .put("authorization_endpoint", ISSUER + "/authorize")
        .put("token_endpoint", ISSUER + "/token")
        .put("registration_endpoint", ISSUER + "/register")
        .put("code_challenge_methods_supported", new JSONArray().put("plain").put("S256"));
  }

  static final McpAuth.HostCheck ANY = host -> {};

  public static void main(String[] a) throws Exception {
    // ---- helpers
    Map<String, String> ch = McpAuth.challenge("Bearer realm=\"x\", resource_metadata=\"https://h/.well-known/oauth-protected-resource\", scope=\"a b\", error=invalid_token");
    T.check("challenge: quoted and bare values", ch.get("resource_metadata").equals("https://h/.well-known/oauth-protected-resource") && ch.get("scope").equals("a b") && ch.get("error").equals("invalid_token"));
    T.check("challenge: escaped quote", McpAuth.challenge("Bearer realm=\"a\\\"b\"").get("realm").equals("a\"b"));
    T.check("challenge: not Bearer gives nothing", McpAuth.challenge("Basic realm=\"x\"").isEmpty() && McpAuth.challenge(null).isEmpty());
    T.eq("well-known with a path, then root", Arrays.asList("https://h/.well-known/oauth-protected-resource/mcp", "https://h/.well-known/oauth-protected-resource"), McpAuth.wellKnown("https://h/mcp", "oauth-protected-resource"));
    T.eq("issuer metadata order (no path)", Arrays.asList("https://a/.well-known/oauth-authorization-server", "https://a/.well-known/openid-configuration"), McpAuth.issuerMetadataUrls("https://a"));
    T.eq("issuer metadata order (path)", Arrays.asList("https://a/.well-known/oauth-authorization-server/t1", "https://a/.well-known/oauth-authorization-server", "https://a/.well-known/openid-configuration/t1", "https://a/t1/.well-known/openid-configuration"), McpAuth.issuerMetadataUrls("https://a/t1"));
    T.eq("PKCE S256 challenge (computed independently)", "Xh8vXTHFHl6kAp1r-VmEnxY01H1RN998s0-yGHpR7g4", McpAuth.challengeOf("dBjftJeZ4CVP-mJ92K9ZiEXdwkGtEz3_hzfiE7XUxs4"));
    String r1 = McpAuth.random(48), r2 = McpAuth.random(48);
    T.check("verifier: 64 unreserved characters, different each time", r1.length() == 64 && r1.matches("[A-Za-z0-9_-]+") && !r1.equals(r2));
    T.check("return address recognised", McpAuth.isReturn(McpAuth.REDIRECT + "?code=x&state=y") && !McpAuth.isReturn("com.victorious.bots:/other?code=x") && !McpAuth.isReturn("https://evil/oauth/mcp?code=x"));

    // ---- begin: the happy path
    Fakes.MemKV kv = new Fakes.MemKV();
    Fakes.MemSecrets sec = new Fakes.MemSecrets();
    McpTools.Server s = McpTools.save(kv, "notes", MCP, "");
    Net n = happy();
    List<String> checked = new ArrayList<>();
    String url = McpAuth.begin(kv, sec, s, n, n, checked::add, 1_000);
    Map<String, String> q = McpAuth.query(url.substring(url.indexOf('?')));
    T.check("opens the authorization endpoint", url.startsWith(ISSUER + "/authorize?"));
    T.eq("response_type=code", "code", q.get("response_type"));
    T.eq("client id from registration", "client-123", q.get("client_id"));
    T.eq("redirect is the app's private scheme", McpAuth.REDIRECT, q.get("redirect_uri"));
    T.eq("S256", "S256", q.get("code_challenge_method"));
    T.eq("resource parameter is the MCP server", MCP, q.get("resource"));
    T.eq("scope from the server's challenge", "notes.read notes.write", q.get("scope"));
    JSONObject pending = new JSONObject(kv.get("mcp_oauth_pending", "{}"));
    T.eq("challenge matches the stored verifier", McpAuth.challengeOf(pending.getString("verifier")), q.get("code_challenge"));
    T.eq("state stored", pending.getString("state"), q.get("state"));
    T.check("first request to the MCP server carries no token", !n.mcpHeaders.get(0).containsKey("Authorization"));
    T.check("registration asks for a public client with our redirect", n.bodies.get(0).contains("\"token_endpoint_auth_method\":\"none\"") && new JSONObject(n.bodies.get(0)).getJSONArray("redirect_uris").getString(0).equals(McpAuth.REDIRECT));
    T.check("every host contacted went through the policy check", checked.containsAll(Arrays.asList("mcp.example.com", "auth.example.com")));
    T.check("resource metadata read from the address the server named", n.log.contains("GET " + PRM));

    // ---- finish
    String back = McpAuth.REDIRECT + "?code=AUTH-CODE&state=" + q.get("state");
    String bad = McpAuth.REDIRECT + "?code=AUTH-CODE&state=nope";
    T.check("wrong state is ignored and changes nothing", fails(() -> McpAuth.finish(kv, sec, bad, n, ANY, 2_000)) && !kv.get("mcp_oauth_pending", "").isEmpty() && !sec.has(s.secretId()));
    T.eq("finish returns the server", "notes", McpAuth.finish(kv, sec, back, n, ANY, 2_000));
    String tokenBody = n.bodies.get(n.bodies.size() - 1);
    Map<String, String> tb = McpAuth.query(tokenBody);
    T.check("token request: code, verifier, redirect, client, resource", tb.get("grant_type").equals("authorization_code") && tb.get("code").equals("AUTH-CODE") && tb.get("code_verifier").equals(pending.getString("verifier")) && tb.get("redirect_uri").equals(McpAuth.REDIRECT) && tb.get("client_id").equals("client-123") && tb.get("resource").equals(MCP));
    T.check("token request is a form post to the token endpoint", n.log.get(n.log.size() - 1).equals("POST " + ISSUER + "/token form"));
    T.eq("access token stored, bound to the server", "AT-1", sec.read(s.secretId(), s.binding()));
    T.check("refresh token stored", sec.has(-3_000_000_000L - s.sid));
    T.check("signed in", McpAuth.signedIn(kv, s) && McpAuth.status(kv, sec, s, 2_000).equals("signed in with auth.example.com"));
    T.check("pending sign-in used up: replaying the answer fails", fails(() -> McpAuth.finish(kv, sec, back, n, ANY, 2_500)));

    // ---- token use and refresh
    T.eq("fresh token used as is", "AT-1", McpAuth.token(kv, sec, s, n, ANY, 10_000));
    int before = n.bodies.size();
    n.post(ISSUER + "/token", 200, new JSONObject().put("access_token", "AT-2").put("token_type", "Bearer").put("expires_in", 3600).put("refresh_token", "RT-2").toString());
    long late = 2_000 + 3600_000 - 30_000;
    T.eq("near expiry the token is refreshed", "AT-2", McpAuth.token(kv, sec, s, n, ANY, late));
    Map<String, String> rb = McpAuth.query(n.bodies.get(before));
    T.check("refresh request: grant, refresh token, client, resource", rb.get("grant_type").equals("refresh_token") && rb.get("refresh_token").equals("RT-1") && rb.get("client_id").equals("client-123") && rb.get("resource").equals(MCP));
    T.eq("rotated refresh token kept", "RT-2", sec.read(-3_000_000_000L - s.sid, s.binding()));
    n.post(ISSUER + "/token", 400, "{\"error\":\"invalid_grant\"}");
    T.check("a refused refresh says to sign in again", failsWith(() -> McpAuth.token(kv, sec, s, n, ANY, late + 3600_000), "sign in again"));
    T.check("and deletes the dead tokens", !sec.has(s.secretId()) && !sec.has(-3_000_000_000L - s.sid) && McpAuth.status(kv, sec, s, late + 3600_000).contains("expired"));

    // ---- second sign-in reuses the client id
    n.bodies.clear();
    n.log.clear();
    String again = McpAuth.begin(kv, sec, s, n, n, ANY, 5_000_000);
    T.check("signing in again reuses the registered client", McpAuth.query(again.substring(again.indexOf('?'))).get("client_id").equals("client-123") && !n.log.contains("POST " + ISSUER + "/register json"));

    // ---- refusals during begin
    T.check("server that needs no sign-in", failsWith(() -> {
      Net x = happy();
      x.mcpAnswer = Net.resp(200, "{}", "");
      McpAuth.begin(new Fakes.MemKV(), sec, s, x, x, ANY, 0);
    }, "without a sign-in"));
    T.check("no S256 support is refused", failsWith(() -> {
      Net x = happy();
      JSONObject m = asMeta();
      m.put("code_challenge_methods_supported", new JSONArray().put("plain"));
      x.get(ISSUER + "/.well-known/oauth-authorization-server", 200, m.toString());
      McpAuth.begin(new Fakes.MemKV(), sec, s, x, x, ANY, 0);
    }, "S256"));
    T.check("missing PKCE list is refused", failsWith(() -> {
      Net x = happy();
      JSONObject m = asMeta();
      m.remove("code_challenge_methods_supported");
      x.get(ISSUER + "/.well-known/oauth-authorization-server", 200, m.toString());
      McpAuth.begin(new Fakes.MemKV(), sec, s, x, x, ANY, 0);
    }, "S256"));
    T.check("metadata for another issuer is refused", failsWith(() -> {
      Net x = happy();
      x.get(ISSUER + "/.well-known/oauth-authorization-server", 200, asMeta().put("issuer", "https://evil.example").toString());
      McpAuth.begin(new Fakes.MemKV(), sec, s, x, x, ANY, 0);
    }, "another issuer"));
    T.check("resource metadata on another origin is refused before it is fetched", failsWith(() -> {
      Net x = happy();
      x.mcpAnswer = Net.resp(401, "", "Bearer resource_metadata=\"https://evil.example/.well-known/oauth-protected-resource\"");
      McpAuth.begin(new Fakes.MemKV(), sec, s, x, x, ANY, 0);
      if (x.log.contains("GET https://evil.example/.well-known/oauth-protected-resource")) throw new AssertionError();
    }, "another address"));
    T.check("plain http sign-in server is refused", failsWith(() -> {
      Net x = happy();
      x.get(PRM, 200, new JSONObject().put("resource", MCP).put("authorization_servers", new JSONArray().put("http://auth.example.com")).toString());
      McpAuth.begin(new Fakes.MemKV(), sec, s, x, x, ANY, 0);
    }, "plain http"));
    T.check("http token endpoint is refused", failsWith(() -> {
      Net x = happy();
      x.get(ISSUER + "/.well-known/oauth-authorization-server", 200, asMeta().put("token_endpoint", "http://auth.example.com/token").toString());
      McpAuth.begin(new Fakes.MemKV(), sec, s, x, x, ANY, 0);
    }, "plain http"));
    T.check("no registration endpoint is refused plainly", failsWith(() -> {
      Net x = happy();
      JSONObject m = asMeta();
      m.remove("registration_endpoint");
      x.get(ISSUER + "/.well-known/oauth-authorization-server", 200, m.toString());
      McpAuth.begin(new Fakes.MemKV(), new Fakes.MemSecrets(), McpTools.save(new Fakes.MemKV(), "x", MCP, ""), x, x, ANY, 0);
    }, "register"));
    T.check("policy refusal stops before any request to that host", failsWith(() -> {
      Net x = happy();
      McpAuth.begin(new Fakes.MemKV(), sec, s, x, x, host -> { if (host.equals("auth.example.com")) throw new IllegalStateException("cloud not allowed"); }, 0);
      for (String l : x.log) if (l.contains("auth.example.com")) throw new AssertionError("contacted " + l);
    }, "cloud not allowed"));
    T.check("PC-only policy refuses a cloud sign-in server", failsWith(() -> {
      Net x = happy();
      McpAuth.begin(new Fakes.MemKV(), sec, McpTools.save(new Fakes.MemKV(), "home", "https://192.168.1.20/mcp", ""), x, xHome(), McpAuth.policy(Policy.Mode.PC_ONLY, true), 0);
    }, ""));
    T.check("well-known fallback when the challenge names no metadata", ok(() -> {
      Net x = happy();
      x.mcpAnswer = Net.resp(401, "", "Bearer");
      McpAuth.begin(new Fakes.MemKV(), new Fakes.MemSecrets(), s, x, x, ANY, 0);
    }));

    // ---- refusals during finish
    Fakes.MemKV kv2 = new Fakes.MemKV();
    Fakes.MemSecrets sec2 = new Fakes.MemSecrets();
    McpTools.Server s2 = McpTools.save(kv2, "notes", MCP, "");
    Net n2 = happy();
    String u2 = McpAuth.begin(kv2, sec2, s2, n2, n2, ANY, 0);
    String st2 = McpAuth.query(u2.substring(u2.indexOf('?'))).get("state");
    T.check("an answer after 10 minutes is refused", failsWith(() -> McpAuth.finish(kv2, sec2, McpAuth.REDIRECT + "?code=c&state=" + st2, n2, ANY, McpAuth.PENDING_MS + 1), "10 minutes"));
    u2 = McpAuth.begin(kv2, sec2, s2, n2, n2, ANY, 0);
    String st3 = McpAuth.query(u2.substring(u2.indexOf('?'))).get("state");
    T.check("the server's error is reported", failsWith(() -> McpAuth.finish(kv2, sec2, McpAuth.REDIRECT + "?error=access_denied&state=" + st3, n2, ANY, 1), "access_denied"));
    u2 = McpAuth.begin(kv2, sec2, s2, n2, n2, ANY, 0);
    String st4 = McpAuth.query(u2.substring(u2.indexOf('?'))).get("state");
    McpTools.save(kv2, "notes", "https://mcp2.example.com/mcp", "");
    T.check("address changed during the sign-in: refused", failsWith(() -> McpAuth.finish(kv2, sec2, McpAuth.REDIRECT + "?code=c&state=" + st4, n2, ANY, 1), "address changed"));
    McpTools.save(kv2, "notes", MCP, "");
    u2 = McpAuth.begin(kv2, sec2, s2, n2, n2, ANY, 0);
    String st5 = McpAuth.query(u2.substring(u2.indexOf('?'))).get("state");
    n2.post(ISSUER + "/token", 200, new JSONObject().put("access_token", "AT").put("token_type", "mac").toString());
    T.check("a non-Bearer token is refused", failsWith(() -> McpAuth.finish(kv2, sec2, McpAuth.REDIRECT + "?code=c&state=" + st5, n2, ANY, 1), "cannot use") && !sec2.has(s2.secretId()));

    // ---- sign-out and removal
    McpAuth.signOut(kv, sec, s);
    T.check("sign-out deletes the record and tokens", !McpAuth.signedIn(kv, s) && !sec.has(s.secretId()));
    Fakes.MemKV kv3 = new Fakes.MemKV();
    Fakes.MemSecrets sec3 = new Fakes.MemSecrets();
    McpTools.Server s3 = McpTools.save(kv3, "n3", MCP, "");
    Net n3 = happy();
    String u3 = McpAuth.begin(kv3, sec3, s3, n3, n3, ANY, 0);
    McpAuth.finish(kv3, sec3, McpAuth.REDIRECT + "?code=c&state=" + McpAuth.query(u3.substring(u3.indexOf('?'))).get("state"), n3, ANY, 1);
    JdbcDb db = new JdbcDb("jdbc:sqlite::memory:");
    db.tx(() -> { Migrations.upgrade(db, 0); return null; });
    McpTools.remove(kv3, db, sec3, "n3");
    T.check("removing the server deletes its sign-in", !sec3.has(s3.secretId()) && !sec3.has(-3_000_000_000L - s3.sid) && kv3.get("mcp_oauth_n3", "").isEmpty());
    McpTools.Server s4 = McpTools.save(kv3, "n4", MCP, "");
    kv3.put("mcp_oauth_n4", new JSONObject().put("binding", "https|https://old:443").put("issuer", ISSUER).toString());
    T.check("a sign-in for an old address or pin does not carry over", !McpAuth.signedIn(kv3, s4));

    // ---- a 401 that asks for a sign-in is explained
    Net x = happy();
    T.check("MCP client explains a sign-in is needed", failsWith(() -> new McpTools.Client(s, "", x).tools(), "needs a sign-in"));

    // ---- source checks
    String man = read("app/src/main/AndroidManifest.xml"), main = read("app/src/main/java/com/victorious/bots/MainActivity.java");
    T.check("return filter is on MainActivity, browsable, our scheme", man.matches("(?s).*<activity android:name=\"\\.MainActivity\".*android.intent.action.VIEW.*android.intent.category.BROWSABLE.*android:scheme=\"com.victorious.bots\".*</activity>.*<activity android:name=\"\\.ShareActivity\".*"));
    T.eq("still exactly three exported components", 3, man.split("android:exported=\"true\"", -1).length - 1);
    T.check("MainActivity hands only sign-in answers on", main.contains("if (!McpAuth.isReturn(uri)) return;") && main.contains("handleSignInReturn(in);"));
    String bot = read("app/src/main/java/com/victorious/bots/BotApp.java");
    T.check("chats refresh OAuth tokens under the chat's policy", bot.contains("host.withTokens(s -> McpAuth.token(kv, secrets, s, McpAuth.LIVE, McpAuth.policy(mode, confirmed),"));
    String auth = read("app/src/main/java/com/victorious/bots/McpAuth.java");
    T.check("no redirects, bounded answers, no logging", auth.contains("setInstanceFollowRedirects(false)") && auth.contains("MAX_BYTES") && !auth.contains("Log.") && !auth.contains("printStackTrace"));
    T.done();
  }

  /** A home server whose sign-in server is in the cloud. */
  static Net xHome() throws JSONException {
    Net x = happy();
    x.mcpAnswer = Net.resp(401, "", "Bearer resource_metadata=\"https://192.168.1.20/.well-known/oauth-protected-resource\"");
    return x;
  }

  static String read(String p) throws Exception {
    return new String(Files.readAllBytes(Paths.get(p)), StandardCharsets.UTF_8);
  }

  interface Run {
    void run() throws Exception;
  }

  static boolean fails(Run r) {
    try {
      r.run();
      return false;
    } catch (Exception e) {
      return true;
    }
  }

  static boolean failsWith(Run r, String part) {
    try {
      r.run();
      System.out.println("  no error");
      return false;
    } catch (Exception e) {
      if (!String.valueOf(e.getMessage()).contains(part)) System.out.println("  got: " + e.getMessage());
      return String.valueOf(e.getMessage()).contains(part);
    }
  }

  static boolean ok(Run r) {
    try {
      r.run();
      return true;
    } catch (Exception e) {
      System.out.println("  got: " + e);
      return false;
    }
  }
}
