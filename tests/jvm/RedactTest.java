import com.victorious.bots.*;

/** Redact.text / Redact.snippet: credentials must not survive into anything shown, logged or exported. */
public final class RedactTest {
  public static void main(String[] a) throws Exception {
    T.eq("null becomes empty", "", Redact.text(null));
    T.eq("plain text is unchanged", "hello world", Redact.text("hello world"));

    String r = Redact.text("failed with abcd1234efgh twice abcd1234efgh", "abcd1234efgh");
    T.check("known secret removed everywhere", !r.contains("abcd1234") && r.indexOf("[redacted]") != r.lastIndexOf("[redacted]"));
    T.eq("known secret shorter than 4 chars is ignored", "id abc here", Redact.text("id abc here", "abc"));
    T.eq("null known secret is ignored", "hi", Redact.text("hi", (String) null));
    T.check("known secret of exactly 4 chars is removed", !Redact.text("pw wxyz end", "wxyz").contains("wxyz"));

    r = Redact.text("Authorization: Bearer abcdef123456");
    T.check("authorization bearer value removed", !r.contains("abcdef123456") && r.contains("[redacted]"));
    T.check("authorization header name kept", r.toLowerCase().contains("authorization"));
    r = Redact.text("Authorization: Basic dXNlcjpwYXNzd29yZA==");
    T.check("authorization basic value removed", !r.contains("dXNlcjpwYXNz"));
    T.check("bearer alone removed (case-insensitive)", !Redact.text("got BEARER abcdef123456 back").contains("abcdef123456"));
    T.check("bearer with a 6-char value is removed (at the floor)", !Redact.text("bearer abcdef").contains("abcdef"));
    T.check("bearer with a 5-char value is left (below the 6-char floor)", Redact.text("bearer abcde").contains("abcde"));

    T.check("api_key=value removed", !Redact.text("api_key=hunter2hunter2").contains("hunter2"));
    T.check("api-key: value removed", !Redact.text("API-KEY: hunter2hunter2").contains("hunter2"));
    T.check("token=value removed", !Redact.text("token=abcd9999").contains("abcd9999"));
    T.check("password: value removed", !Redact.text("password: s3cretpass").contains("s3cretpass"));
    T.check("passwd=value removed", !Redact.text("passwd=s3cretpass").contains("s3cretpass"));
    T.check("secret=value removed", !Redact.text("client secret=abcd9999 ok").contains("abcd9999"));
    T.check("value stops at a comma", Redact.text("token=abcd9999,next=ok").contains("next=ok"));
    T.check("value stops at a quote", Redact.text("\"token=abcd9999\" and more").contains("and more"));
    T.check("value under 4 chars is left", Redact.text("token=ab").contains("ab"));

    T.eq("single-quoted value removed", "password = '[redacted]'", Redact.text("password = 'p4ssw0rd'"));
    T.eq("double-quoted value with spaces removed", "password=\"[redacted]\" ok", Redact.text("password=\"two words here\" ok"));
    T.eq("JSON pair keeps its shape", "{\"token\": \"[redacted]\",\"n\":1}", Redact.text("{\"token\": \"abcd1234\",\"n\":1}"));
    T.eq("prefixed JSON key is covered", "{\"client_secret\":\"[redacted]\"}", Redact.text("{\"client_secret\":\"a b c d\"}"));
    T.eq("JSON key-like value stays valid JSON", "{\"api_key\":\"[redacted]\"}", Redact.text("{\"api_key\":\"sk-abcdefghijk\"}"));
    T.eq("short quoted value removed", "token: '[redacted]'", Redact.text("token: 'ab'"));
    T.eq("escaped quote does not end the value", "secret=\"[redacted]\" tail", Redact.text("secret=\"ab\\\"cd ef\" tail"));
    T.eq("unterminated quote is redacted to end of line", "password=\"[redacted]\"\nnext", Redact.text("password=\"leaky words\nnext"));
    T.eq("trailing backslash at a cut is consumed", "password=\"[redacted]\"", Redact.text("password=\"abc\\"));
    T.eq("empty quoted value is left", "{\"token\":\"\"}", Redact.text("{\"token\":\"\"}"));
    T.eq("a longer key name is not a secret", "{\"tokens\":\"5000\"}", Redact.text("{\"tokens\":\"5000\"}"));
    T.eq("quoted redaction is idempotent", "password='[redacted]'", Redact.text(Redact.text("password='p4ss word'")));
    String longValue = new String(new char[100000]).replace("\0", "a\\\"");
    T.eq("very long escaped value does not overflow", "token=\"[redacted]\"", Redact.text("token=\"" + longValue + "\""));

    T.check("sk- key removed", !Redact.text("used sk-abcdefghijklmnop here").contains("abcdefghijkl"));
    T.check("ghp_ key removed", !Redact.text("ghp_abcdefghijklmnop1234").contains("abcdefghijkl"));
    T.check("xoxb- key removed", !Redact.text("xoxb-abcdefghijkl").contains("abcdefghijkl"));
    T.check("key-like with short tail is left", Redact.text("sk-short").contains("sk-short"));
    T.check("word boundary: task-abcdefghijkl is not a key", Redact.text("task-abcdefghijkl").contains("abcdefghijkl"));

    T.check("multiple secrets in one string all removed",
        !Redact.text("Bearer abcdef123456 and sk-abcdefghijklmnop and token=zzzz1111").matches("(?s).*(abcdef123456|abcdefghijkl|zzzz1111).*"));
    T.eq("redaction is idempotent", Redact.text("Bearer abcdef123456"), Redact.text(Redact.text("Bearer abcdef123456")));

    T.eq("snippet collapses whitespace and trims", "a b c", Redact.snippet("  a\n\n b\t c  ", 50));
    T.eq("snippet truncates with an ellipsis", "abcde…", Redact.snippet("abcdefghij", 5));
    T.eq("snippet at exactly max is not truncated", "abcde", Redact.snippet("abcde", 5));
    T.check("snippet redacts before truncating", !Redact.snippet("token=abcd9999 tail", 8).contains("abcd"));
    T.check("snippet redacts known secrets", !Redact.snippet("x wxyz1234 y", 50, "wxyz1234").contains("wxyz1234"));
    T.eq("snippet of null is empty", "", Redact.snippet(null, 10));

    T.done();
  }
}
