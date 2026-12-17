package com.victorious.bots;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.*;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Victorious Framework: sign-in for MCP servers that use OAuth (MCP authorization, 2025-06-18): protected-resource
 * metadata (RFC 9728), authorization-server metadata (RFC 8414 / OpenID discovery), dynamic client registration
 * (RFC 7591), authorization code with PKCE S256 in the phone's browser (RFC 8252, private-use redirect scheme), the
 * {@code resource} parameter (RFC 8707), and refresh.
 *
 * <p>Boundaries (each has a test in McpAuthTest):
 * <ul>
 *   <li>Starts only when you tap Sign in. The sign-in page opens in your browser; VictorBots never sees your password.
 *   <li>Every address is https (plain http only to this phone's loopback), no redirects are followed, answers are bounded.
 *       The resource metadata must come from the MCP server's own origin. Each host contacted is checked by your policy.
 *   <li>The server must support PKCE with S256; otherwise sign-in is refused. A random one-time state ties the browser's
 *       answer to the sign-in you started, which expires after 10 minutes.
 *   <li>Tokens are stored encrypted, bound to the server's address and pin, and sent only to the token endpoint and the
 *       MCP server. Changing the server's address or pin, removing it, or signing out deletes them.
 * </ul>
 */
public final class McpAuth {
  /** Redirect address the browser returns to; MainActivity's intent filter takes this scheme. */
  public static final String SCHEME = "com.victorious.bots", REDIRECT = SCHEME + ":/oauth/mcp";
  static final String K_PREFIX = "mcp_oauth_", K_PENDING = "mcp_oauth_pending";
  static final long REFRESH_BASE = -3_000_000_000L, CLIENT_SECRET_BASE = -4_000_000_000L;
  public static final long PENDING_MS = 10 * 60_000L, EARLY_MS = 60_000L;
  static final int MAX_BYTES = 256 * 1024;

  // ------------------------------------------------------------------ network

  /** Network access, replaced in tests. {@code form} true sends application/x-www-form-urlencoded, else JSON. */
  public interface Web {
    McpTools.Response get(String url, String pin) throws Exception;

    McpTools.Response post(String url, String body, boolean form, String pin) throws Exception;
  }

  /** Decides whether a host may be contacted (your policy). Throws IllegalStateException with the reason if not. */
  public interface HostCheck {
    void allow(String host);
  }

  public static final Web LIVE =
      new Web() {
        @Override
        public McpTools.Response get(String url, String pin) throws Exception {
          return send("GET", url, null, false, pin);
        }

        @Override
        public McpTools.Response post(String url, String body, boolean form, String pin) throws Exception {
          return send("POST", url, body, form, pin);
        }
      };

  static McpTools.Response send(String method, String url, String body, boolean form, String pin) throws Exception {
    URI u = new URI(checkUrl(url));
    HttpURLConnection c = (HttpURLConnection) u.toURL().openConnection();
    try {
      if (c instanceof HttpsURLConnection && pin != null && !pin.isEmpty()) {
        ((HttpsURLConnection) c).setSSLSocketFactory(Tls.pinnedFactory(pin));
        ((HttpsURLConnection) c).setHostnameVerifier(Tls.PIN_ONLY);
      }
      c.setInstanceFollowRedirects(false);
      c.setUseCaches(false);
      c.setConnectTimeout(8000);
      c.setReadTimeout(20000);
      c.setRequestMethod(method);
      c.setRequestProperty("Accept", "application/json");
      if (body != null) {
        c.setDoOutput(true);
        c.setRequestProperty("Content-Type", form ? "application/x-www-form-urlencoded" : "application/json");
        byte[] b = body.getBytes(StandardCharsets.UTF_8);
        c.setFixedLengthStreamingMode(b.length);
        try (OutputStream o = c.getOutputStream()) {
          o.write(b);
        }
      }
      McpTools.Response r = new McpTools.Response();
      r.status = c.getResponseCode();
      r.type = c.getContentType() == null ? "" : c.getContentType();
      if (r.status >= 300 && r.status < 400) throw new IllegalStateException("the sign-in server answered with a redirect, which is not followed");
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
      int n;
      while ((n = i.read(buf)) > 0) {
        if (out.size() + n > MAX_BYTES) throw new IllegalStateException("the sign-in server's answer was too large");
        out.write(buf, 0, n);
      }
      return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }
  }

  /** https anywhere, plain http only to this phone; no user info or fragment. Returns the address unchanged. */
  static String checkUrl(String raw) {
    URI u;
    try {
      u = new URI(raw == null ? "" : raw);
    } catch (Exception e) {
      throw new IllegalStateException("the sign-in server gave an address that is not valid");
    }
    String scheme = u.getScheme() == null ? "" : u.getScheme().toLowerCase(Locale.ROOT);
    if (u.getHost() == null || u.getHost().isEmpty()) throw new IllegalStateException("the sign-in server gave an address with no host");
    if (scheme.equals("http")) {
      if (!Hosts.isLoopback(u.getHost())) throw new IllegalStateException("the sign-in server gave a plain http address (" + Redact.snippet(u.getHost(), 60) + "); only https is used");
    } else if (!scheme.equals("https")) throw new IllegalStateException("the sign-in server gave an address that is not https");
    if (u.getRawUserInfo() != null || u.getRawFragment() != null) throw new IllegalStateException("the sign-in server gave an address with a user name or # part");
    return raw;
  }

  // ------------------------------------------------------------------ stored state

  /** What is known about a server's sign-in. Nothing secret: tokens live in {@link Secrets}. */
  public static final class Record {
    public String issuer = "", tokenEndpoint = "", clientId = "", resource = "", scope = "";
    public long expiresAt;

    JSONObject json() throws JSONException {
      return new JSONObject().put("issuer", issuer).put("token_endpoint", tokenEndpoint).put("client_id", clientId).put("resource", resource).put("scope", scope).put("expires_at", expiresAt);
    }

    static Record from(JSONObject o) {
      Record r = new Record();
      r.issuer = o.optString("issuer");
      r.tokenEndpoint = o.optString("token_endpoint");
      r.clientId = o.optString("client_id");
      r.resource = o.optString("resource");
      r.scope = o.optString("scope");
      r.expiresAt = o.optLong("expires_at");
      return r;
    }
  }

  public static Record record(KV kv, McpTools.Server s) {
    try {
      String v = kv.get(K_PREFIX + s.id, "");
      if (v.isEmpty()) return null;
      JSONObject o = new JSONObject(v);
      if (!o.optString("binding").equals(s.binding())) return null; // address or pin changed: the sign-in does not carry over
      return Record.from(o);
    } catch (JSONException e) {
      return null;
    }
  }

  static void saveRecord(KV kv, McpTools.Server s, Record r) {
    try {
      kv.put(K_PREFIX + s.id, r.json().put("binding", s.binding()).toString());
    } catch (JSONException e) {
      throw new IllegalStateException(e);
    }
  }

  static long refreshId(McpTools.Server s) {
    return REFRESH_BASE - s.sid;
  }

  static long clientSecretId(McpTools.Server s) {
    return CLIENT_SECRET_BASE - s.sid;
  }

  /** True when the server has an OAuth sign-in stored for its current address and pin. */
  public static boolean signedIn(KV kv, McpTools.Server s) {
    return record(kv, s) != null;
  }

  /** Deletes the sign-in, its tokens and the client registration for this server. */
  public static void signOut(KV kv, Secrets secrets, McpTools.Server s) {
    kv.put(K_PREFIX + s.id, "");
    secrets.remove(s.secretId());
    secrets.remove(refreshId(s));
    secrets.remove(clientSecretId(s));
  }

  // ------------------------------------------------------------------ discovery and start

  /** The sign-in page to open in the browser. Stores a pending sign-in (state, PKCE verifier) for 10 minutes. */
  public static String begin(KV kv, Secrets secrets, McpTools.Server s, Web web, McpTools.Http mcp, HostCheck check, long now) throws Exception {
    check.allow(s.host());
    // 1. Ask the MCP server without a token; a server that needs a sign-in answers 401 and names its metadata.
    JSONObject init =
        new JSONObject()
            .put("jsonrpc", "2.0")
            .put("id", 1)
            .put("method", "initialize")
            .put("params", new JSONObject().put("protocolVersion", McpTools.PROTOCOL).put("capabilities", new JSONObject()).put("clientInfo", new JSONObject().put("name", "VictorBots").put("version", "0.2.0")));
    Map<String, String> h = new LinkedHashMap<>();
    h.put("Content-Type", "application/json");
    h.put("Accept", "application/json, text/event-stream");
    McpTools.Response first = mcp.send(s.url, init.toString(), h, s.pin);
    if (first.status != 401) throw new IllegalStateException(first.status >= 200 && first.status < 300 ? "this server answers without a sign-in, so none is needed" : "the server did not ask for a sign-in (HTTP " + first.status + ")");
    Map<String, String> challenge = challenge(first.auth);
    // 2. Protected-resource metadata, from the MCP server's own origin.
    List<String> resourceUrls = new ArrayList<>();
    if (challenge.containsKey("resource_metadata")) resourceUrls.add(challenge.get("resource_metadata"));
    resourceUrls.addAll(wellKnown(s.url, "oauth-protected-resource"));
    JSONObject prm = null;
    for (String u : resourceUrls) {
      checkUrl(u);
      if (!sameOrigin(u, s.url)) throw new IllegalStateException("the server's sign-in details point to another address, which is not used");
      prm = json(web.get(u, s.pin));
      if (prm != null) break;
    }
    if (prm == null) throw new IllegalStateException("the server asked for a sign-in but published no sign-in details");
    String resource = prm.optString("resource", s.url);
    if (!sameOrigin(checkUrl(resource), s.url)) throw new IllegalStateException("the server's sign-in details name another resource");
    JSONArray servers = prm.optJSONArray("authorization_servers");
    if (servers == null || servers.length() == 0) throw new IllegalStateException("the server's sign-in details name no sign-in server");
    String issuer = checkUrl(servers.optString(0));
    // 3. Authorization-server metadata.
    check.allow(Hosts.host(issuer));
    JSONObject as = null;
    for (String u : issuerMetadataUrls(issuer)) {
      as = json(web.get(u, ""));
      if (as != null) break;
    }
    if (as == null) throw new IllegalStateException("the sign-in server published no details");
    if (!stripSlash(as.optString("issuer")).equals(stripSlash(issuer))) throw new IllegalStateException("the sign-in server's details are for another issuer");
    String authEndpoint = checkUrl(as.optString("authorization_endpoint"));
    String tokenEndpoint = checkUrl(as.optString("token_endpoint"));
    JSONArray methods = as.optJSONArray("code_challenge_methods_supported");
    boolean s256 = false;
    if (methods != null) for (int i = 0; i < methods.length(); i++) if ("S256".equals(methods.optString(i))) s256 = true;
    if (!s256) throw new IllegalStateException("the sign-in server does not offer PKCE with S256, which VictorBots requires");
    check.allow(Hosts.host(authEndpoint));
    check.allow(Hosts.host(tokenEndpoint));
    // 4. A client id: reuse ours for this issuer, or register one.
    Record old = record(kv, s);
    String clientId = old != null && old.issuer.equals(issuer) && !old.clientId.isEmpty() ? old.clientId : pendingClient(kv, s, issuer);
    if (clientId.isEmpty()) {
      String reg = as.optString("registration_endpoint");
      if (reg.isEmpty()) throw new IllegalStateException("the sign-in server does not let apps register themselves, so VictorBots cannot sign in there");
      checkUrl(reg);
      check.allow(Hosts.host(reg));
      JSONObject body =
          new JSONObject()
              .put("client_name", "VictorBots")
              .put("redirect_uris", new JSONArray().put(REDIRECT))
              .put("grant_types", new JSONArray().put("authorization_code").put("refresh_token"))
              .put("response_types", new JSONArray().put("code"))
              .put("token_endpoint_auth_method", "none");
      McpTools.Response r = web.post(reg, body.toString(), false, "");
      if (r.status < 200 || r.status >= 300) throw new IllegalStateException("the sign-in server refused to register VictorBots (HTTP " + r.status + ")");
      JSONObject o = new JSONObject(r.body);
      clientId = o.optString("client_id");
      String clientSecret = o.optString("client_secret");
      if (!token(clientId, 512)) throw new IllegalStateException("the sign-in server gave an unusable client id");
      if (!clientSecret.isEmpty() && !token(clientSecret, 2048)) throw new IllegalStateException("the sign-in server gave an unusable client secret");
      if (clientSecret.isEmpty()) secrets.remove(clientSecretId(s));
      else secrets.save(clientSecretId(s), s.binding(), clientSecret);
    }
    String scope = challenge.containsKey("scope") ? challenge.get("scope") : "";
    if (scope.isEmpty()) {
      JSONArray sc = prm.optJSONArray("scopes_supported");
      if (sc != null) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < sc.length() && i < 32; i++) b.append(b.length() > 0 ? " " : "").append(sc.optString(i));
        scope = b.toString();
      }
    }
    if (!scope.matches("[\\x21\\x23-\\x5b\\x5d-\\x7e ]{0,1024}")) scope = "";
    // 5. PKCE and state, stored until the browser comes back.
    String verifier = random(48), state = random(24);
    JSONObject p =
        new JSONObject()
            .put("server", s.id)
            .put("url", s.url)
            .put("binding", s.binding())
            .put("state", state)
            .put("verifier", verifier)
            .put("issuer", issuer)
            .put("token_endpoint", tokenEndpoint)
            .put("client_id", clientId)
            .put("resource", resource)
            .put("scope", scope)
            .put("until", now + PENDING_MS);
    kv.put(K_PENDING, p.toString());
    StringBuilder url = new StringBuilder(authEndpoint).append(authEndpoint.contains("?") ? "&" : "?");
    url.append("response_type=code");
    url.append("&client_id=").append(enc(clientId));
    url.append("&redirect_uri=").append(enc(REDIRECT));
    url.append("&code_challenge=").append(challengeOf(verifier));
    url.append("&code_challenge_method=S256");
    url.append("&state=").append(state);
    url.append("&resource=").append(enc(resource));
    if (!scope.isEmpty()) url.append("&scope=").append(enc(scope));
    return url.toString();
  }

  /** A client id from an earlier, unfinished sign-in for the same server and issuer, so we do not register twice. */
  private static String pendingClient(KV kv, McpTools.Server s, String issuer) {
    try {
      JSONObject p = new JSONObject(kv.get(K_PENDING, "{}"));
      if (p.optString("server").equals(s.id) && p.optString("binding").equals(s.binding()) && p.optString("issuer").equals(issuer)) return p.optString("client_id");
    } catch (JSONException ignored) {
      // none
    }
    return "";
  }

  // ------------------------------------------------------------------ the browser's answer

  /** True for an address that is the browser coming back to VictorBots' sign-in. */
  public static boolean isReturn(String uri) {
    return uri != null && (uri.startsWith(REDIRECT + "?") || uri.equals(REDIRECT));
  }

  /**
   * Finishes the sign-in the browser came back from: checks the state, exchanges the code and stores the tokens.
   * Returns the server's short name. The pending sign-in is used up either way.
   */
  public static String finish(KV kv, Secrets secrets, String returned, Web web, HostCheck check, long now) throws Exception {
    if (!isReturn(returned)) throw new IllegalStateException("that is not a sign-in answer");
    Map<String, String> q = query(returned.substring(REDIRECT.length()));
    JSONObject p;
    try {
      p = new JSONObject(kv.get(K_PENDING, "{}"));
    } catch (JSONException e) {
      p = new JSONObject();
    }
    String state = q.containsKey("state") ? q.get("state") : "";
    if (p.optString("state").isEmpty() || !MessageDigest.isEqual(p.optString("state").getBytes(StandardCharsets.UTF_8), state.getBytes(StandardCharsets.UTF_8)))
      throw new IllegalStateException("this sign-in answer does not match a sign-in you started here, so it was ignored");
    kv.put(K_PENDING, "");
    if (now > p.optLong("until")) throw new IllegalStateException("the sign-in took more than 10 minutes; start it again");
    if (q.containsKey("error")) throw new IllegalStateException("the sign-in server said: " + Redact.snippet(q.get("error") + (q.containsKey("error_description") ? " (" + q.get("error_description") + ")" : ""), 160));
    String code = q.containsKey("code") ? q.get("code") : "";
    if (!token(code, 4096)) throw new IllegalStateException("the sign-in answer had no usable code");
    McpTools.Server s = McpTools.server(kv, p.optString("server"));
    if (s == null || !s.binding().equals(p.optString("binding")) || !s.url.equals(p.optString("url"))) throw new IllegalStateException("the server was removed or its address changed during the sign-in");
    String tokenEndpoint = checkUrl(p.optString("token_endpoint"));
    check.allow(Hosts.host(tokenEndpoint));
    String clientSecret = clientSecret(secrets, s);
    StringBuilder body = new StringBuilder("grant_type=authorization_code");
    body.append("&code=").append(enc(code));
    body.append("&redirect_uri=").append(enc(REDIRECT));
    body.append("&client_id=").append(enc(p.optString("client_id")));
    body.append("&code_verifier=").append(enc(p.optString("verifier")));
    body.append("&resource=").append(enc(p.optString("resource")));
    if (!clientSecret.isEmpty()) body.append("&client_secret=").append(enc(clientSecret));
    Record r = new Record();
    r.issuer = p.optString("issuer");
    r.tokenEndpoint = tokenEndpoint;
    r.clientId = p.optString("client_id");
    r.resource = p.optString("resource");
    r.scope = p.optString("scope");
    exchange(secrets, s, r, web.post(tokenEndpoint, body.toString(), true, ""), now);
    saveRecord(kv, s, r);
    return s.id;
  }

  /** Reads a token answer into the stored tokens and the record's expiry. */
  private static void exchange(Secrets secrets, McpTools.Server s, Record r, McpTools.Response res, long now) throws Exception {
    JSONObject o = json(res);
    if (res.status < 200 || res.status >= 300 || o == null) {
      String why = o == null ? "" : o.optString("error");
      throw new IllegalStateException("the sign-in server did not give a token (HTTP " + res.status + (why.isEmpty() ? "" : ", " + Redact.snippet(why, 60)) + ")");
    }
    String access = o.optString("access_token"), type = o.optString("token_type", "Bearer");
    if (!type.equalsIgnoreCase("Bearer")) throw new IllegalStateException("the sign-in server gave a token VictorBots cannot use (" + Redact.snippet(type, 30) + ")");
    if (!token(access, 8192)) throw new IllegalStateException("the sign-in server gave an unusable token");
    long expiresIn = o.optLong("expires_in", 0);
    r.expiresAt = expiresIn > 0 ? now + Math.min(expiresIn, 365L * 24 * 3600) * 1000 : 0;
    secrets.save(s.secretId(), s.binding(), access);
    String refresh = o.optString("refresh_token");
    if (token(refresh, 8192)) secrets.save(refreshId(s), s.binding(), refresh);
    if (o.has("scope") && o.optString("scope").matches("[\\x21\\x23-\\x5b\\x5d-\\x7e ]{0,1024}")) r.scope = o.optString("scope");
  }

  // ------------------------------------------------------------------ using the token

  /**
   * The token to send to this server: the stored bearer token, refreshed first when it is an OAuth token that expires
   * within a minute and a refresh token is stored. "" when there is none. A failed refresh deletes the dead tokens
   * and says to sign in again.
   */
  public static String token(KV kv, Secrets secrets, McpTools.Server s, Web web, HostCheck check, long now) throws Exception {
    String stored;
    try {
      stored = secrets.read(s.secretId(), s.binding());
    } catch (SecurityException e) {
      throw new IllegalStateException("the stored token no longer matches this server's address or pin; enter it again");
    }
    Record r = record(kv, s);
    if (r == null || r.expiresAt == 0 || now < r.expiresAt - EARLY_MS) return stored == null ? "" : stored;
    String refresh;
    try {
      refresh = secrets.read(refreshId(s), s.binding());
    } catch (SecurityException e) {
      refresh = "";
    }
    if (refresh == null || refresh.isEmpty()) throw new IllegalStateException("the sign-in for " + s.id + " has expired; sign in again in More → MCP servers on this phone");
    check.allow(Hosts.host(r.tokenEndpoint));
    StringBuilder body = new StringBuilder("grant_type=refresh_token");
    body.append("&refresh_token=").append(enc(refresh));
    body.append("&client_id=").append(enc(r.clientId));
    body.append("&resource=").append(enc(r.resource));
    String secret = clientSecret(secrets, s);
    if (!secret.isEmpty()) body.append("&client_secret=").append(enc(secret));
    McpTools.Response res = web.post(checkUrl(r.tokenEndpoint), body.toString(), true, "");
    if (res.status == 400 || res.status == 401) {
      secrets.remove(s.secretId());
      secrets.remove(refreshId(s));
      r.expiresAt = 1;
      saveRecord(kv, s, r);
      throw new IllegalStateException("the sign-in for " + s.id + " has expired; sign in again in More → MCP servers on this phone");
    }
    exchange(secrets, s, r, res, now);
    saveRecord(kv, s, r);
    return secrets.read(s.secretId(), s.binding());
  }

  private static String clientSecret(Secrets secrets, McpTools.Server s) {
    try {
      String v = secrets.read(clientSecretId(s), s.binding());
      return v == null ? "" : v;
    } catch (Exception e) {
      return "";
    }
  }

  /** One line for the server's card: whether it is signed in and until when, or that the sign-in expired. */
  public static String status(KV kv, Secrets secrets, McpTools.Server s, long now) {
    Record r = record(kv, s);
    if (r == null) return "";
    boolean refresh = secrets.has(refreshId(s));
    if (!secrets.has(s.secretId()) && !refresh) return "sign-in expired; sign in again";
    if (r.expiresAt == 0 || now < r.expiresAt || refresh) return "signed in with " + Hosts.host(r.issuer);
    return "sign-in expired; sign in again";
  }

  /** A host on this phone or a private address counts as your PC, any other as cloud (as for MCP servers). */
  public static Policy.Kind kindOf(String host) {
    return Hosts.isLoopback(host) || Hosts.looksPrivate(host) ? Policy.Kind.PC : Policy.Kind.CLOUD;
  }

  /** Your policy as a host check, for a request you started. */
  public static HostCheck policy(Policy.Mode mode, boolean ownerConfirmed) {
    return host -> {
      Policy.Decision d = Policy.decide(mode, kindOf(host), Policy.Purpose.CHAT, ownerConfirmed);
      if (!d.allowed) throw new IllegalStateException(d.reason + " (" + host + ")");
    };
  }

  // ------------------------------------------------------------------ helpers

  /** Parameters of a {@code WWW-Authenticate: Bearer ...} challenge, names lower-cased. */
  public static Map<String, String> challenge(String header) {
    Map<String, String> out = new HashMap<>();
    if (header == null) return out;
    String h = header.trim();
    if (!h.regionMatches(true, 0, "Bearer", 0, 6)) return out;
    java.util.regex.Matcher m = java.util.regex.Pattern.compile("([A-Za-z_][A-Za-z0-9_-]*)\\s*=\\s*(\"((?:[^\"\\\\]|\\\\.)*)\"|[^,\\s]+)").matcher(h.substring(6));
    while (m.find()) out.put(m.group(1).toLowerCase(Locale.ROOT), m.group(3) != null ? m.group(3).replaceAll("\\\\(.)", "$1") : m.group(2));
    return out;
  }

  /** {@code /.well-known/<name>} for an address: with the path inserted first, then at the root. */
  public static List<String> wellKnown(String url, String name) {
    List<String> out = new ArrayList<>();
    try {
      URI u = new URI(url);
      String root = u.getScheme() + "://" + u.getRawAuthority();
      String path = u.getRawPath() == null ? "" : stripSlash(u.getRawPath());
      if (!path.isEmpty() && !path.equals("/")) out.add(root + "/.well-known/" + name + path);
      out.add(root + "/.well-known/" + name);
    } catch (Exception e) {
      throw new IllegalStateException("not a valid address");
    }
    return out;
  }

  /** RFC 8414 and OpenID discovery addresses for an issuer, in the order the MCP specification gives. */
  public static List<String> issuerMetadataUrls(String issuer) {
    List<String> out = new ArrayList<>(wellKnown(issuer, "oauth-authorization-server"));
    try {
      URI u = new URI(issuer);
      String root = u.getScheme() + "://" + u.getRawAuthority();
      String path = u.getRawPath() == null ? "" : stripSlash(u.getRawPath());
      if (!path.isEmpty() && !path.equals("/")) {
        out.add(root + "/.well-known/openid-configuration" + path);
        out.add(root + path + "/.well-known/openid-configuration");
      } else out.add(root + "/.well-known/openid-configuration");
    } catch (Exception e) {
      throw new IllegalStateException("not a valid address");
    }
    return out;
  }

  static boolean sameOrigin(String a, String b) {
    try {
      URI x = new URI(a), y = new URI(b);
      return String.valueOf(x.getScheme()).equalsIgnoreCase(String.valueOf(y.getScheme())) && Hosts.origin(a).equalsIgnoreCase(Hosts.origin(b));
    } catch (Exception e) {
      return false;
    }
  }

  private static String stripSlash(String s) {
    String t = s == null ? "" : s;
    while (t.endsWith("/")) t = t.substring(0, t.length() - 1);
    return t;
  }

  /** A JSON object from a 2xx JSON answer, else null. */
  private static JSONObject json(McpTools.Response r) {
    if (r == null || r.status < 200 || r.status >= 300) return null;
    try {
      return new JSONObject(r.body);
    } catch (JSONException e) {
      return null;
    }
  }

  private static boolean token(String s, int max) {
    return s != null && !s.isEmpty() && s.length() <= max && s.matches("[\\x21-\\x7e]+");
  }

  public static String challengeOf(String verifier) {
    try {
      byte[] d = MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII));
      return base64url(d);
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  private static final SecureRandom RANDOM = new SecureRandom();

  public static String random(int bytes) {
    byte[] b = new byte[bytes];
    RANDOM.nextBytes(b);
    return base64url(b);
  }

  private static String base64url(byte[] b) {
    final String abc = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_";
    StringBuilder out = new StringBuilder();
    int i = 0;
    for (; i + 2 < b.length; i += 3) {
      int v = ((b[i] & 0xff) << 16) | ((b[i + 1] & 0xff) << 8) | (b[i + 2] & 0xff);
      out.append(abc.charAt(v >>> 18)).append(abc.charAt((v >>> 12) & 63)).append(abc.charAt((v >>> 6) & 63)).append(abc.charAt(v & 63));
    }
    if (b.length - i == 1) {
      int v = (b[i] & 0xff) << 16;
      out.append(abc.charAt(v >>> 18)).append(abc.charAt((v >>> 12) & 63));
    } else if (b.length - i == 2) {
      int v = ((b[i] & 0xff) << 16) | ((b[i + 1] & 0xff) << 8);
      out.append(abc.charAt(v >>> 18)).append(abc.charAt((v >>> 12) & 63)).append(abc.charAt((v >>> 6) & 63));
    }
    return out.toString();
  }

  static String enc(String s) {
    try {
      return URLEncoder.encode(s == null ? "" : s, "UTF-8").replace("+", "%20");
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  public static Map<String, String> query(String q) {
    Map<String, String> out = new HashMap<>();
    String s = q.startsWith("?") ? q.substring(1) : q;
    int hash = s.indexOf('#');
    if (hash >= 0) s = s.substring(0, hash);
    for (String part : s.split("&")) {
      if (part.isEmpty()) continue;
      int eq = part.indexOf('=');
      try {
        String k = URLDecoder.decode(eq < 0 ? part : part.substring(0, eq), "UTF-8");
        String v = eq < 0 ? "" : URLDecoder.decode(part.substring(eq + 1), "UTF-8");
        if (!out.containsKey(k)) out.put(k, v);
      } catch (Exception ignored) {
        // skip a broken pair
      }
    }
    return out;
  }

  private McpAuth() {}
}
