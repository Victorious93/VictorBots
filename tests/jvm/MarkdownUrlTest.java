import com.victorious.bots.*;

/** Markdown.safeUrl, hostOf and the mismatch flag: edge cases beyond MarkdownTest (ports, IPv6, authority ends). */
public final class MarkdownUrlTest {
  static boolean flagged(String md) {
    for (Markdown.Block b : Markdown.parse(md)) for (Markdown.Span s : b.spans) if (s.mismatch) return true;
    return false;
  }

  static boolean linked(String md, String url) {
    for (Markdown.Block b : Markdown.parse(md)) for (Markdown.Span s : b.spans) if (url.equals(s.url)) return true;
    return false;
  }

  public static void main(String[] args) throws Exception {
    // ---- ports
    T.check("port 1 is allowed", Markdown.safeUrl("https://example.com:1/") != null);
    T.check("port 65535 is allowed", Markdown.safeUrl("https://example.com:65535/") != null);
    T.check("port 0 is refused", Markdown.safeUrl("https://example.com:0/") == null);
    T.check("port 65536 is refused", Markdown.safeUrl("https://example.com:65536/") == null);
    T.check("six-digit port is refused", Markdown.safeUrl("https://example.com:000080/") == null);
    T.check("signed port is refused", Markdown.safeUrl("https://example.com:+80/") == null);
    T.check("port after a path is just path text", Markdown.safeUrl("https://example.com/a:99999") != null);

    // ---- IPv6 literals
    T.check("ipv6 without a port", Markdown.safeUrl("https://[2001:db8::1]/x") != null);
    T.check("ipv6 with a port", Markdown.safeUrl("https://[2001:db8::1]:8443/x") != null);
    T.check("ipv6 missing the closing bracket is refused", Markdown.safeUrl("https://[::1/x") == null);
    T.check("ipv6 with text after the bracket is refused", Markdown.safeUrl("https://[::1]x/") == null);
    T.check("ipv6 with an empty port is refused", Markdown.safeUrl("https://[::1]:/") == null);
    T.check("ipv6 with port 0 is refused", Markdown.safeUrl("https://[::1]:0/") == null);
    T.eq("hostOf ipv6 keeps the brackets and drops the port", "[2001:db8::1]", Markdown.hostOf("https://[2001:DB8::1]:8443/x"));

    // ---- where the authority ends
    T.check("query directly after the host", Markdown.safeUrl("https://example.com?x=1") != null);
    T.check("fragment directly after the host", Markdown.safeUrl("https://example.com#f") != null);
    T.eq("hostOf stops at a query", "example.com", Markdown.hostOf("https://example.com?x=@evil.example"));
    T.eq("hostOf stops at a fragment", "example.com", Markdown.hostOf("https://example.com#@evil.example"));
    T.check("an @ after the path is not credentials", Markdown.safeUrl("https://example.com/user@host") != null);
    T.check("an @ in the query is not credentials", Markdown.safeUrl("https://example.com/?to=a@b") != null);
    T.check("an @ before the first slash is refused", Markdown.safeUrl("https://example.com:80@evil.example/") == null);
    T.check("trailing dot host is refused", Markdown.safeUrl("https://example.com./") == null);
    T.check("empty host with a port is refused", Markdown.safeUrl("https://:8080/") == null);
    T.check("scheme only with a colon is refused", Markdown.safeUrl("https:") == null);
    T.check("null and blank are refused", Markdown.safeUrl(null) == null && Markdown.safeUrl("   ") == null);
    T.eq("surrounding whitespace is trimmed", "https://example.com/", Markdown.safeUrl("  https://example.com/  "));
    T.eq("hostOf of null and of text without a scheme", "", Markdown.hostOf(null) + Markdown.hostOf("example.com"));

    // ---- mismatch flag
    T.check("a subdomain trick in the label is flagged", flagged("[example.com](https://example.com.evil.example/)"));
    T.check("a label with a path to another host is flagged", flagged("[bank.example/login](https://evil.example/login)"));
    T.check("a label naming the same host with another port is not flagged", !flagged("[https://example.com](https://example.com:8443/x)"));
    T.check("a label naming the same host in another case is not flagged", !flagged("[EXAMPLE.COM](https://example.com/x)"));
    T.check("a sentence label is not flagged", !flagged("[see example.com for details](https://evil.example/)"));
    T.check("a flagged link is still a link (the reader is warned, not blocked)", linked("[bank.example](https://evil.example/)", "https://evil.example/"));
    T.check("a refused target is never a link, flagged or not", !linked("[bank.example](javascript:alert(1))", "javascript:alert(1)"));

    T.done();
  }
}
