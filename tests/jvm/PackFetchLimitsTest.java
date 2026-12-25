import com.victorious.bots.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * Pins the PackFetch bounds from AGENTS.md ("HTTPS only, no off-host redirects, bounded size") that PackFetchTest
 * does not reach: the redirect-hop cap and loops, redirect downgrades and malformed redirects, the body-size cap,
 * non-200 answers and a missing answer. Test only; no behaviour change, no live network.
 */
public final class PackFetchLimitsTest {
  static final String SHA = "0123456789abcdef0123456789abcdef01234567";
  static final String BASE = "https://raw.githubusercontent.com/Victorious93/victorbots-packs/" + SHA + "/";

  static byte[] utf(String s) {
    return s.getBytes(StandardCharsets.UTF_8);
  }

  /** Serves canned hops and records every URL it was asked for, so a refused redirect is shown to be never requested. */
  static final class Recorder implements PackFetch.Transport {
    final Map<String, PackFetch.Hop> hops = new LinkedHashMap<>();
    final List<String> requested = new ArrayList<>();
    final List<Map<String, String>> headersSeen = new ArrayList<>();

    Recorder put(String url, int status, String location, byte[] body) {
      hops.put(url, new PackFetch.Hop(status, url, location, body));
      return this;
    }

    public PackFetch.Hop hop(String url, Map<String, String> headers, int maxBytes) {
      requested.add(url);
      headersSeen.add(headers == null ? new HashMap<String, String>() : new HashMap<>(headers));
      return hops.get(url);
    }
  }

  public static void main(String[] a) throws Exception {
    byte[] ok = utf("{\"ok\":true}");
    int max = PackFetch.MAX_REDIRECTS;
    T.check("redirect cap is a small positive number", max >= 1 && max <= 5);

    // A loop is cut off after the cap and never fetched forever.
    String a1 = BASE + "a.json", b1 = BASE + "b.json";
    Recorder loop = new Recorder().put(a1, 302, b1, utf("")).put(b1, 302, a1, utf(""));
    T.throwsIae("redirect loop refused", () -> PackFetch.get(loop, a1, 1000, null));
    T.eq("a loop makes exactly cap+1 requests", max + 1, loop.requested.size());

    // Exactly the cap in redirects still succeeds; one more does not.
    Recorder chainOk = new Recorder();
    for (int i = 0; i < max; i++) chainOk.put(BASE + "h" + i, 302, BASE + "h" + (i + 1), utf(""));
    chainOk.put(BASE + "h" + max, 200, null, ok);
    T.check("cap redirects then 200 is followed", Arrays.equals(ok, PackFetch.get(chainOk, BASE + "h0", 1000, null)));
    T.eq("that took cap+1 requests", max + 1, chainOk.requested.size());

    Recorder chainLong = new Recorder();
    for (int i = 0; i <= max; i++) chainLong.put(BASE + "h" + i, 302, BASE + "h" + (i + 1), utf(""));
    chainLong.put(BASE + "h" + (max + 1), 200, null, ok);
    T.throwsIae("cap+1 redirects refused", () -> PackFetch.get(chainLong, BASE + "h0", 1000, null));
    T.check("the page past the cap was never requested", !chainLong.requested.contains(BASE + "h" + (max + 1)));

    // A redirect that downgrades to http, adds credentials or a query, or has no target is refused unrequested.
    String httpTarget = "http://raw.githubusercontent.com/Victorious93/victorbots-packs/" + SHA + "/x.json";
    Recorder down = new Recorder().put(a1, 301, httpTarget, utf("")).put(httpTarget, 200, null, ok);
    T.throwsIae("https to http redirect refused", () -> PackFetch.get(down, a1, 1000, null));
    T.check("the http URL was never requested", !down.requested.contains(httpTarget));

    String cred = "https://user:pw@raw.githubusercontent.com/Victorious93/victorbots-packs/" + SHA + "/x.json";
    Recorder withCred = new Recorder().put(a1, 302, cred, utf("")).put(cred, 200, null, ok);
    T.throwsIae("redirect with credentials refused", () -> PackFetch.get(withCred, a1, 1000, null));
    T.check("the credentialed URL was never requested", !withCred.requested.contains(cred));

    String query = BASE + "x.json?token=abc";
    Recorder withQuery = new Recorder().put(a1, 302, query, utf("")).put(query, 200, null, ok);
    T.throwsIae("redirect with a query refused", () -> PackFetch.get(withQuery, a1, 1000, null));

    Recorder noLoc = new Recorder().put(a1, 302, null, utf(""));
    T.throwsIae("redirect without a location refused", () -> PackFetch.get(noLoc, a1, 1000, null));
    Recorder emptyLoc = new Recorder().put(a1, 302, "", utf(""));
    T.throwsIae("redirect with an empty location refused", () -> PackFetch.get(emptyLoc, a1, 1000, null));

    // Relative redirects resolve against the current URL and go through the same host and path check.
    String rel = BASE + "rel/ok.json";
    Recorder relOk = new Recorder().put(a1, 302, "rel/ok.json", utf("")).put(rel, 200, null, ok);
    T.check("relative redirect on the same host followed", Arrays.equals(ok, PackFetch.get(relOk, a1, 1000, null)));
    // A relative climb stays on an allowed host but lands on a URL the transport has no answer for: refused, not installed.
    Recorder relUp = new Recorder().put(BASE + "d/a.json", 302, "../../../../../evil/x.json", utf(""));
    T.throwsIae("relative redirect to an unserved path is refused", () -> PackFetch.get(relUp, BASE + "d/a.json", 1000, null));

    // Body size: exactly the cap is fine, one byte more is refused, empty is returned as empty.
    byte[] five = utf("12345");
    Recorder size = new Recorder().put(a1, 200, null, five);
    T.check("body equal to the cap is accepted", Arrays.equals(five, PackFetch.get(size, a1, 5, null)));
    T.throwsIae("body one byte over the cap refused", () -> PackFetch.get(size, a1, 4, null));
    Recorder big = new Recorder().put(a1, 200, null, new byte[Packs.MAX_PACK_JSON + 1]);
    T.throwsIae("pack JSON over MAX_PACK_JSON refused", () -> PackFetch.get(big, a1, Packs.MAX_PACK_JSON, null));
    Recorder empty = new Recorder().put(a1, 200, null, new byte[0]);
    T.eq("empty 200 body returns empty", 0, PackFetch.get(empty, a1, 10, null).length);

    // Anything but 200 after redirects is an error that names the status, never a body to install.
    for (int status : new int[] {204, 400, 401, 403, 404, 429, 500, 503}) {
      Recorder bad = new Recorder().put(a1, status, null, utf("{\"looks\":\"fine\"}"));
      try {
        PackFetch.get(bad, a1, 1000, null);
        T.check("status " + status + " refused", false);
      } catch (IllegalArgumentException e) {
        T.check("status " + status + " refused with the status in the message", e.getMessage().contains("" + status));
      }
    }
    Recorder none = new Recorder();
    try {
      PackFetch.get(none, a1, 1000, null);
      T.check("no response refused", false);
    } catch (IllegalArgumentException e) {
      T.check("no response refused with a plain message", e.getMessage().startsWith("No response"));
    }

    // Headers on every hop, including after a redirect, carry no credentials.
    Recorder hdr = new Recorder().put(a1, 302, b1, utf("")).put(b1, 200, null, ok);
    PackFetch.get(hdr, a1, 1000, null);
    boolean clean = true;
    for (Map<String, String> h : hdr.headersSeen)
      for (String k : h.keySet()) {
        String l = k.toLowerCase(Locale.ROOT);
        if (l.equals("authorization") || l.equals("cookie") || l.equals("proxy-authorization")) clean = false;
      }
    T.check("no Authorization or Cookie header on any hop", clean);
    T.eq("both hops were requested", 2, hdr.requested.size());

    T.done();
  }
}
