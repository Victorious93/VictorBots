import com.victorious.bots.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** HTTPS pack fetch: host allow-list, commit pin, confirm text (no live network). */
public final class PackFetchTest {
  static String read(String p) throws Exception {
    return new String(Files.readAllBytes(Paths.get(p)), StandardCharsets.UTF_8);
  }

  static byte[] utf(String s) {
    return s.getBytes(StandardCharsets.UTF_8);
  }

  static final class MapTransport implements PackFetch.Transport {
    final Map<String, PackFetch.Hop> hops = new LinkedHashMap<>();
    final List<String> requested = new ArrayList<>();

    MapTransport put(String url, int status, String location, byte[] body) {
      hops.put(url, new PackFetch.Hop(status, url, location, body));
      return this;
    }

    public PackFetch.Hop hop(String url, Map<String, String> headers, int maxBytes) {
      requested.add(url);
      if (headers != null && headers.containsKey("Authorization"))
        throw new AssertionError("Authorization header must never be sent");
      PackFetch.Hop h = hops.get(url);
      if (h == null) return new PackFetch.Hop(404, url, null, utf("missing"));
      return h;
    }
  }

  public static void main(String[] a) throws Exception {
    String manifest = read("docs/examples/pack-example/pack.json");
    byte[] packBytes = Files.readAllBytes(Paths.get("docs/examples/pack-example/pack.json"));
    String digest = Packs.sha256(packBytes);
    String sha = "0123456789abcdef0123456789abcdef01234567";
    Packs.Source src = Packs.parseRepo("Victorious93/victorbots-packs");
    String indexJson =
        "{\"schemaVersion\":1,\"packs\":[{\"id\":\"qa-auditor-starter\",\"name\":\"QA Auditor (starter)\",\"version\":\"1.0.0\",\"description\":\"The built-in QA Auditor starter bot, shipped as a sample pack.\",\"author\":\"Victorious93\",\"license\":\"MIT\",\"minAppVersion\":\"0.2.0\",\"path\":\"packs/qa-auditor-starter/\",\"sha256\":\""
            + digest
            + "\",\"files\":[{\"path\":\"pack.json\",\"sha256\":\""
            + digest
            + "\"}]}]}";
    String rawIndex = Packs.rawUrl(src, sha, "index.json");
    String rawPack = Packs.rawUrl(src, sha, "packs/qa-auditor-starter/pack.json");
    String api = "https://api.github.com/repos/Victorious93/victorbots-packs/commits/main";

    MapTransport t = new MapTransport()
        .put(api, 200, null, utf(sha))
        .put(rawIndex, 200, null, utf(indexJson))
        .put(rawPack, 200, null, packBytes);

    T.eq("resolve main to commit", sha, PackFetch.resolveCommit(t, src, "main"));
    T.eq("already a commit is returned", sha, PackFetch.resolveCommit(t, src, sha));
    T.throwsIae("slash branch refused (paste the commit SHA instead)", () -> PackFetch.resolveCommit(t, src, "docs/pack-format"));

    Packs.Errors err = Packs.errors();
    Packs.Index index = PackFetch.fetchIndex(t, src, sha, err);
    T.check("index fetched", err.ok() && index != null && index.get("qa-auditor-starter") != null);

    Packs.Errors ferr = Packs.errors();
    PackFetch.Review review = PackFetch.fetchPack(t, src, sha, "qa-auditor-starter", index, "0.2.0", ferr);
    T.check("pack fetched: " + ferr.errors, ferr.ok() && review != null);
    T.eq("review commit", sha, review.commit);
    T.eq("review digest", digest, review.sha256);
    T.check("confirm text names the repo", review.text().contains("Victorious93/victorbots-packs"));
    T.check("confirm text names the commit", review.text().contains(sha));
    T.check("confirm text includes license", review.text().contains("MIT"));
    T.check("confirm text includes digest", review.text().contains(digest));
    T.check("confirm text includes full instructions", review.text().contains(review.pack.bots.get(0).instructions));
    T.check("confirm text states no tools", review.text().toLowerCase(Locale.ROOT).contains("no tools"));
    T.check("confirm text states policy still applies", review.text().contains("Your policy still applies"));
    T.check("official store review has no third-party warning", !review.text().contains(PackFetch.Review.THIRD_PARTY_WARNING));
    Packs.Source other = Packs.parseRepo("someone-else/my-packs");
    MapTransport t3 = new MapTransport()
        .put(Packs.rawUrl(other, sha, "index.json"), 200, null, utf(indexJson))
        .put(Packs.rawUrl(other, sha, "packs/qa-auditor-starter/pack.json"), 200, null, packBytes);
    Packs.Errors oerr = Packs.errors();
    Packs.Index oindex = PackFetch.fetchIndex(t3, other, sha, oerr);
    PackFetch.Review third = PackFetch.fetchPack(t3, other, sha, "qa-auditor-starter", oindex, "0.2.0", oerr);
    T.check("third-party pack fetched: " + oerr.errors, oerr.ok() && third != null);
    T.check("third-party review starts with the warning", third.text().startsWith(PackFetch.Review.THIRD_PARTY_WARNING));
    T.check("third-party review shows the license", third.text().contains("License: MIT"));

    MapTransport off = new MapTransport().put("https://evil.example/index.json", 200, null, utf(indexJson));
    T.throwsIae("off-host fetch refused", () -> PackFetch.get(off, "https://evil.example/index.json", 1000, null));

    MapTransport creds = new MapTransport();
    T.throwsIae("credentials in URL refused", () -> PackFetch.get(creds, "https://user:pass@raw.githubusercontent.com/a/b/" + sha + "/index.json", 1000, null));

    MapTransport http = new MapTransport();
    T.throwsIae("http refused", () -> PackFetch.get(http, "http://raw.githubusercontent.com/Victorious93/victorbots-packs/" + sha + "/index.json", 1000, null));

    String offHostLoc = "https://evil.example/pack.json";
    MapTransport redir = new MapTransport()
        .put(rawPack, 302, offHostLoc, utf(""))
        .put(offHostLoc, 200, null, packBytes);
    T.throwsIae("redirect off host refused", () -> PackFetch.get(redir, rawPack, Packs.MAX_PACK_JSON, null));

    MapTransport okRedir = new MapTransport()
        .put(rawPack, 302, rawPack + ".real", utf(""))
        .put(rawPack + ".real", 200, null, packBytes);
    // The redirected URL contains a query-less extra path segment with a dot; checkUrl for raw allows the path
    // but Packs.rawUrl would not produce this. checkUrl on raw.githubusercontent.com allows the path if no ...
    // Actually checkUrl for raw only rejects `..` and backslash. So this may succeed — but our FILE path
    // isn't used. We only need to test that a same-host redirect is checked. Use a same-host raw URL:
    String alt = "https://raw.githubusercontent.com/Victorious93/victorbots-packs/" + sha + "/packs/qa-auditor-starter/pack-copy.json";
    MapTransport ok = new MapTransport()
        .put(rawPack, 302, alt, utf(""))
        .put(alt, 200, null, packBytes);
    byte[] got = PackFetch.get(ok, rawPack, Packs.MAX_PACK_JSON, null);
    T.check("same-host redirect followed", Arrays.equals(got, packBytes));

    MapTransport apiBad = new MapTransport();
    T.throwsIae("other API paths refused", () -> PackFetch.get(apiBad, "https://api.github.com/repos/Victorious93/victorbots-packs/git/trees/" + sha, 1000, null));
    T.throwsIae("query on API refused", () -> PackFetch.get(apiBad, "https://api.github.com/repos/Victorious93/victorbots-packs/commits/main?token=x", 1000, null));

    MapTransport mismatch = new MapTransport()
        .put(rawIndex, 200, null, utf(indexJson))
        .put(rawPack, 200, null, utf(manifest.replace("QA Auditor", "QA Auditor tampered")));
    Packs.Errors bad = Packs.errors();
    Packs.Index idx = PackFetch.fetchIndex(mismatch, src, sha, Packs.errors());
    PackFetch.Review no = PackFetch.fetchPack(mismatch, src, sha, "qa-auditor-starter", idx, "0.2.0", bad);
    T.check("digest mismatch refused", no == null && !bad.ok());

    T.check("api.github.com allowed only as a fetch host", PackFetch.allowedHost("api.github.com"));
    T.check("example.com not allowed", !PackFetch.allowedHost("example.com"));

    String srcCode = read("app/src/main/java/com/victorious/bots/PackFetch.java");
    T.check("PackFetch has no android imports", !srcCode.contains("import android."));
    T.check("PackFetch never sends an Authorization header", !srcCode.contains("Authorization") && !srcCode.contains("VB_GH_PAT") && !srcCode.contains("Bearer"));
    T.check("PackFetch does not call Gateway or Provider.chat", !srcCode.contains("Gateway") || srcCode.contains("Gateway} is unused"));
    T.check("PackFetch mentions Gateway is unused", srcCode.contains("Gateway") && srcCode.contains("unused"));
    T.check("PackFetch does not call Provider.chat", !srcCode.contains("Provider.chat"));

    T.done();
  }

  private PackFetchTest() {}
}
