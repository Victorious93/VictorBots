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


    // JSON nested one level inside another JSON string (escaped quotes).
    T.eq("escaped-quote JSON pair is redacted", "{\\\"token\\\": \\\"[redacted]\\\"}", Redact.text("{\\\"token\\\": \\\"abcd1234\\\"}"));
    T.eq("JSON string holding JSON is redacted and keeps its shape", "{\"note\": \"{\\\"token\\\": \\\"[redacted]\\\"}\"}",
        Redact.text("{\"note\": \"{\\\"token\\\": \\\"abcd1234\\\"}\"}"));
    T.eq("escaped value with spaces is removed in full", "{\\\"token\\\": \\\"[redacted]\\\"}", Redact.text("{\\\"token\\\": \\\"a b c\\\"}"));
    T.eq("escaped quote inside an escaped value does not end it", "{\\\"token\\\": \\\"[redacted]\\\"} tail", Redact.text("{\\\"token\\\": \\\"ab\\\\\\\"cd ef\\\"} tail"));
    T.eq("escaped backslash before the closing escaped quote is removed too", "{\\\"token\\\": \\\"[redacted]\\\"} tail", Redact.text("{\\\"token\\\": \\\"abc\\\\\\\\\\\"} tail"));
    T.eq("escaped key names are case-insensitive", "{\\\"Password\\\": \\\"[redacted]\\\"}", Redact.text("{\\\"Password\\\": \\\"Abcd 1234\\\"}"));
    T.eq("escaped api-key is covered", "{\\\"api-key\\\": \\\"[redacted]\\\"}", Redact.text("{\\\"api-key\\\": \\\"abcd1234\\\"}"));
    T.eq("unterminated escaped value is redacted to end of line", "{\\\"token\\\": \\\"[redacted]\nnext", Redact.text("{\\\"token\\\": \\\"leaky words\nnext"));
    T.eq("empty escaped value is left", "{\\\"token\\\": \\\"\\\"}", Redact.text("{\\\"token\\\": \\\"\\\"}"));
    T.eq("a longer escaped key name is not a secret", "{\\\"tokens\\\": \\\"5000\\\"}", Redact.text("{\\\"tokens\\\": \\\"5000\\\"}"));
    T.eq("escaped redaction is idempotent", "{\\\"token\\\": \\\"[redacted]\\\"}", Redact.text(Redact.text("{\\\"token\\\": \\\"abcd1234\\\"}")));
    T.check("snippet redacts escaped JSON secrets", !Redact.snippet("{\"note\": \"{\\\"secret\\\": \\\"abcd1234\\\"}\"}", 200).contains("abcd1234"));
    StringBuilder lb = new StringBuilder("{\\\"token\\\": \\\"");
    for (int n = 0; n < 100000; n++) lb.append(n % 3 == 0 ? "ab " : n % 3 == 1 ? "cd\\\\\\\"ef" : "gh\\\\\\\\");
    lb.append("\\\"} tail");
    T.eq("very long escaped value is redacted without overflow", "{\\\"token\\\": \\\"[redacted]\\\"} tail", Redact.text(lb.toString()));

    // Bare numbers after a quoted secret key. Only the number is replaced.
    for (String name : new String[] {"AWS_SECRET_ACCESS_KEY", "SECRET_KEY", "SECRET_KEY_BASE", "secretAccessKey"}) {
      T.eq(name + " is redacted", name + "=[redacted]", Redact.text(name + "=fixture1234abcd"));
      T.eq(name + " is redacted when quoted", "{\"" + name + "\": \"[redacted]\"}", Redact.text("{\"" + name + "\": \"fixture1234abcd\"}"));
      T.eq(name + " is redacted in escaped JSON", "{\\\"" + name + "\\\": \\\"[redacted]\\\"}",
          Redact.text("{\\\"" + name + "\\\": \\\"fixture1234abcd\\\"}"));
    }
    T.eq("a path setting that only starts like a key is left", "secret_key_file=/etc/x", Redact.text("secret_key_file=/etc/x"));
    for (String name : new String[] {"TOKEN_SECRET_V2", "API_KEY_2", "password2", "SECRET_KEY_V3"}) {
      T.eq(name + " is redacted", name + "=[redacted]", Redact.text(name + "=fixture1234abcd"));
      T.eq(name + " is redacted when quoted", "{\"" + name + "\": \"[redacted]\"}", Redact.text("{\"" + name + "\": \"fixture1234abcd\"}"));
      T.eq(name + " is redacted as a bare word", "{\"" + name + "\": [redacted]}", Redact.text("{\"" + name + "\": fixture1234abcd}"));
      T.eq(name + " is redacted in escaped JSON", "{\\\"" + name + "\\\": \\\"[redacted]\\\"}",
          Redact.text("{\\\"" + name + "\\\": \\\"fixture1234abcd\\\"}"));
    }
    for (String name : new String[] {"API_KEY_PROD", "DB_PASSWORD_STAGING", "SECRET_KEY_PRODUCTION", "token_test", "SECRET_DEV", "password_v2_old"}) {
      T.eq(name + " is redacted", name + "=[redacted]", Redact.text(name + "=fixture1234abcd"));
      T.eq(name + " is redacted when quoted", "{\"" + name + "\": \"[redacted]\"}", Redact.text("{\"" + name + "\": \"fixture1234abcd\"}"));
      T.eq(name + " is redacted as a bare word", "{\"" + name + "\": [redacted]}", Redact.text("{\"" + name + "\": fixture1234abcd}"));
    }
    T.eq("an environment word after a non-secret word is left", "token_count_prod=12345", Redact.text("token_count_prod=12345"));
    T.eq("a plural before an environment word is left", "{\"tokens_prod\": 5000}", Redact.text("{\"tokens_prod\": 5000}"));
    T.eq("bare word under a prefixed key", "{\"client_secret\": [redacted]}", Redact.text("{\"client_secret\": abcdef123}"));
    T.eq("bare number under a prefixed key", "{\"client_secret\": [redacted]}", Redact.text("{\"client_secret\": 12345678}"));
    T.eq("a prefixed plural is left", "{\"max_tokens\": 5000}", Redact.text("{\"max_tokens\": 5000}"));
    T.eq("a count with a word suffix is left", "token_count=12345", Redact.text("token_count=12345"));
    T.eq("a versioned count is left", "{\"tokens_v2\": 5000}", Redact.text("{\"tokens_v2\": 5000}"));
    T.eq("numeric JSON secret is redacted", "{\"password\": [redacted]}", Redact.text("{\"password\": 12345678}"));
    T.eq("numeric secret keeps following punctuation", "{\"password\":[redacted],\"n\":1}", Redact.text("{\"password\":12345678,\"n\":1}"));
    T.eq("negative and exponent numbers are redacted", "{\"password\": [redacted]}", Redact.text("{\"password\": -12.5e3}"));
    T.eq("single-quoted key with a number", "'password': [redacted]", Redact.text("'password': 12345678"));
    T.eq("numeric secret with an escaped quoted key", "{\\\"password\\\": [redacted]}", Redact.text("{\\\"password\\\": 12345678}"));
    T.eq("4-digit numeric secret is redacted (at the floor)", "{\"token\": [redacted]}", Redact.text("{\"token\": 9999}"));
    T.eq("3-digit numeric secret is left (below the 4-character floor)", "{\"token\": 999}", Redact.text("{\"token\": 999}"));
    T.eq("a longer key name with a number is not a secret", "{\"tokens\": 5000}", Redact.text("{\"tokens\": 5000}"));
    T.eq("ordinary number under a non-secret key is left", "{\"count\": 12345678}", Redact.text("{\"count\": 12345678}"));
    T.eq("unquoted numeric secret keeps the existing rule", "password=[redacted]", Redact.text("password: 12345678"));
    T.eq("unquoted short numeric value is left", "token: 123", Redact.text("token: 123"));
    T.eq("numeric redaction is idempotent", "{\"password\": [redacted]}", Redact.text(Redact.text("{\"password\": 12345678}")));

    // A bare word after a quoted secret key, as in the PC runner.
    T.eq("bare word after a quoted key", "{\"password\": [redacted]}", Redact.text("{\"password\": hunter2hunter2}"));
    T.eq("bare word with no space after the colon", "{\"api_key\":[redacted]}", Redact.text("{\"api_key\":sk_abc123}"));
    T.eq("bare word under a single-quoted key", "{'token': [redacted]}", Redact.text("{'token': abcd9999}"));
    T.eq("bare word under an escaped quoted key", "{\\\"password\\\": [redacted]}", Redact.text("{\\\"password\\\": hunter2hunter2}"));
    T.eq("bare word after a quoted SECRET_KEY", "{\"SECRET_KEY\": [redacted]}", Redact.text("{\"SECRET_KEY\": hunter2hunter2}"));
    T.eq("bare word keeps a comma and the next pair", "{\"password\": [redacted],\"n\": 1}", Redact.text("{\"password\": hunter2hunter2,\"n\": 1}"));
    T.eq("bare word keeps whitespace and the next pair", "{\"password\": [redacted] , \"n\": 1}", Redact.text("{\"password\": hunter2hunter2 , \"n\": 1}"));
    T.eq("bare word keeps every closing bracket", "[{\"token\": [redacted]}]", Redact.text("[{\"token\": abcd9999}]"));
    T.eq("bare word keeps a newline and the next line", "{\"password\": [redacted]\nnext", Redact.text("{\"password\": hunter2hunter2\nnext"));
    T.eq("bare word at exactly 4 characters is redacted (at the floor)", "{\"password\": [redacted]}", Redact.text("{\"password\": abcd}"));
    T.eq("bare word under 4 characters is left", "{\"password\": abc}", Redact.text("{\"password\": abc}"));
    T.eq("true is left", "{\"password\": true}", Redact.text("{\"password\": true}"));
    T.eq("false is left", "{\"token\": false,\"n\": 1}", Redact.text("{\"token\": false,\"n\": 1}"));
    T.eq("null is left", "{\"api_key\": null}", Redact.text("{\"api_key\": null}"));
    T.eq("literal in other case is left", "{\"password\": NULL}", Redact.text("{\"password\": NULL}"));
    T.eq("a word that only starts like a literal is redacted", "{\"password\": [redacted]}", Redact.text("{\"password\": nullable1}"));
    T.eq("bare word under a non-secret key is left", "{\"name\": hunter2hunter2}", Redact.text("{\"name\": hunter2hunter2}"));
    T.eq("a longer key name is not a secret key", "{\"tokens\": hunter2hunter2}", Redact.text("{\"tokens\": hunter2hunter2}"));
    T.eq("an array or object value is left", "{\"password\": [1,2],\"token\": {\"a\": 1}}", Redact.text("{\"password\": [1,2],\"token\": {\"a\": 1}}"));
    T.eq("a short number is still left", "{\"password\": 123}", Redact.text("{\"password\": 123}"));
    T.eq("a long number is still redacted", "{\"password\": [redacted]}", Redact.text("{\"password\": 12345678}"));
    T.eq("quoted value still redacted", "{\"password\": \"[redacted]\"}", Redact.text("{\"password\": \"hunter2hunter2\"}"));
    T.eq("bare word redaction is idempotent", "{\"password\": [redacted]}", Redact.text(Redact.text("{\"password\": hunter2hunter2}")));
    StringBuilder bw = new StringBuilder("{\"password\": ");
    for (int n = 0; n < 200000; n++) bw.append('a');
    long t1 = System.nanoTime();
    String bo = Redact.text(bw.toString());
    T.check("a very long bare value is redacted quickly", bo.equals("{\"password\": [redacted]") && System.nanoTime() - t1 < 10_000_000_000L);
    StringBuilder bk = new StringBuilder();
    for (int n = 0; n < 20000; n++) bk.append("\"password\": ab ");
    long t2 = System.nanoTime();
    T.check("many short bare values finish quickly and stay unchanged", Redact.text(bk.toString()).equals(bk.toString()) && System.nanoTime() - t2 < 10_000_000_000L);

    // Private-key blocks, as the PC runner already redacts them.
    T.eq("private key block is replaced whole", "x\n[redacted private key]\ny",
        Redact.text("x\n-----BEGIN RSA PRIVATE KEY-----\nMIIabc\ndef==\n-----END RSA PRIVATE KEY-----\ny"));
    T.eq("PKCS#8 private key block is replaced", "[redacted private key]", Redact.text("-----BEGIN PRIVATE KEY-----\nMIIE\n-----END PRIVATE KEY-----"));
    T.eq("encrypted private key block is replaced", "[redacted private key]", Redact.text("-----BEGIN ENCRYPTED PRIVATE KEY-----\nabc\n-----END ENCRYPTED PRIVATE KEY-----"));
    T.eq("public key block is left", "-----BEGIN PUBLIC KEY-----\nabc\n-----END PUBLIC KEY-----", Redact.text("-----BEGIN PUBLIC KEY-----\nabc\n-----END PUBLIC KEY-----"));
    String noEnd = "-----BEGIN PRIVATE KEY-----\nMIIE no end\ntoken=abcd1234";
    T.eq("BEGIN without END is left, and the rest is still redacted normally", "-----BEGIN PRIVATE KEY-----\nMIIE no end\ntoken=[redacted]", Redact.text(noEnd));
    T.eq("two private key blocks are both replaced", "[redacted private key] mid [redacted private key]",
        Redact.text("-----BEGIN PRIVATE KEY-----\na\n-----END PRIVATE KEY----- mid -----BEGIN EC PRIVATE KEY-----\nb\n-----END EC PRIVATE KEY-----"));
    T.eq("private key redaction is idempotent", "[redacted private key]", Redact.text(Redact.text("-----BEGIN PRIVATE KEY-----\nMIIE\n-----END PRIVATE KEY-----")));
    StringBuilder pb = new StringBuilder();
    for (int n = 0; n < 20000; n++) pb.append("-----BEGIN PRIVATE KEY----- ");
    long t0 = System.nanoTime();
    String po = Redact.text(pb.toString());
    T.check("many BEGIN markers without END finish quickly and stay unchanged", po.equals(pb.toString()) && System.nanoTime() - t0 < 10_000_000_000L);

    // JSON escaped two or more levels deep: any number of backslashes before a quote.
    for (int bs : new int[] {3, 7, 15}) {
      String q = bq(bs);
      String name = "depth with " + bs + " backslashes";
      T.eq(name + ": quoted value", "{" + q + "password" + q + ":" + q + "[redacted]" + q + "}", Redact.text("{" + q + "password" + q + ":" + q + "hunter2hunter2" + q + "}"));
      T.eq(name + ": value with spaces and a tail", "{" + q + "token" + q + ": " + q + "[redacted]" + q + ",\"n\": 1} tail", Redact.text("{" + q + "token" + q + ": " + q + "ab cd ef" + q + ",\"n\": 1} tail"));
      T.eq(name + ": bare word", "{" + q + "password" + q + ": [redacted]}", Redact.text("{" + q + "password" + q + ": hunter2hunter2}"));
      T.eq(name + ": bare number", "{" + q + "api_key" + q + ": [redacted]}", Redact.text("{" + q + "api_key" + q + ": 12345678}"));
      T.eq(name + ": prefixed key, bare word", "{" + q + "client_secret" + q + ": [redacted]}", Redact.text("{" + q + "client_secret" + q + ": abcdef123}"));
      T.eq(name + ": true is left", "{" + q + "password" + q + ": true}", Redact.text("{" + q + "password" + q + ": true}"));
      T.eq(name + ": null is left", "{" + q + "token" + q + ": null}", Redact.text("{" + q + "token" + q + ": null}"));
      T.eq(name + ": value under 4 characters is left", "{" + q + "password" + q + ": abc}", Redact.text("{" + q + "password" + q + ": abc}"));
      T.eq(name + ": number under 4 digits is left", "{" + q + "password" + q + ": 123}", Redact.text("{" + q + "password" + q + ": 123}"));
      T.eq(name + ": non-secret key is left", "{" + q + "name" + q + ":" + q + "hunter2hunter2" + q + "}", Redact.text("{" + q + "name" + q + ":" + q + "hunter2hunter2" + q + "}"));
      T.eq(name + ": longer key name is left", "{" + q + "tokens" + q + ":" + q + "5000" + q + "}", Redact.text("{" + q + "tokens" + q + ":" + q + "5000" + q + "}"));
      T.eq(name + ": empty value is left", "{" + q + "token" + q + ":" + q + q + "}", Redact.text("{" + q + "token" + q + ":" + q + q + "}"));
      T.eq(name + ": unterminated value is redacted to the end of the line", "{" + q + "token" + q + ": " + q + "[redacted]\nnext", Redact.text("{" + q + "token" + q + ": " + q + "leaky words\nnext"));
      String once = Redact.text("{" + q + "password" + q + ":" + q + "hunter2hunter2" + q + "}");
      T.eq(name + ": redaction is idempotent", once, Redact.text(once));
      String bare = Redact.text("{" + q + "password" + q + ": hunter2hunter2}");
      T.eq(name + ": bare word redaction is idempotent", bare, Redact.text(bare));
      T.check(name + ": snippet hides the value", !Redact.snippet("x " + q + "secret" + q + ": " + q + "abcd1234" + q, 200).contains("abcd1234"));
    }
    String q3 = bq(3), q7 = bq(7), q1 = bq(1);
    T.eq("deeper escaped quote inside a level-2 value does not end it", "{" + q3 + "token" + q3 + ": " + q3 + "[redacted]" + q3 + "} tail",
        Redact.text("{" + q3 + "token" + q3 + ": " + q3 + "ab" + q7 + "cd ef" + q3 + "} tail"));
    T.eq("level-2 JSON inside a level-1 string inside a plain string",
        "{\"a\": \"{" + q1 + "b" + q1 + ": " + q1 + "{" + q3 + "password" + q3 + ": " + q3 + "[redacted]" + q3 + "}" + q1 + "}\"}",
        Redact.text("{\"a\": \"{" + q1 + "b" + q1 + ": " + q1 + "{" + q3 + "password" + q3 + ": " + q3 + "abcd1234" + q3 + "}" + q1 + "}\"}"));
    T.eq("a shallower escape ends a deep value and stays", "{" + q1 + "x" + q1 + ": " + q1 + "{" + q3 + "token" + q3 + ": " + q3 + "[redacted]" + q1 + "}",
        Redact.text("{" + q1 + "x" + q1 + ": " + q1 + "{" + q3 + "token" + q3 + ": " + q3 + "abcd1234" + q1 + "}"));
    T.eq("two deep pairs in a row are both redacted", "{" + q3 + "password" + q3 + ":" + q3 + "[redacted]" + q3 + "," + q3 + "token" + q3 + ":" + q3 + "[redacted]" + q3 + "}",
        Redact.text("{" + q3 + "password" + q3 + ":" + q3 + "hunter2hunter2" + q3 + "," + q3 + "token" + q3 + ":" + q3 + "abcd1234" + q3 + "}"));
    T.eq("unquoted password: true is still redacted", "password=[redacted]", Redact.text("password: true"));
    T.eq("level-1 behavior is unchanged", "{" + q1 + "token" + q1 + ": " + q1 + "[redacted]" + q1 + "}", Redact.text("{" + q1 + "token" + q1 + ": " + q1 + "abcd1234" + q1 + "}"));

    // Speed on 2 to 4 million characters. Limit is generous on a loaded box.
    StringBuilder d1 = new StringBuilder();
    String pair = "{" + q3 + "password" + q3 + ": " + q3 + "hunter2hunter2" + q3 + "," + q7 + "x" + q7 + ": 1} ";
    while (d1.length() < 3_000_000) d1.append(pair);
    long u0 = System.nanoTime();
    String d1o = Redact.text(d1.toString());
    long u1 = System.nanoTime() - u0;
    T.check("3 million characters of deep-escaped pairs are redacted quickly", !d1o.contains("hunter2") && u1 < 3_000_000_000L);
    StringBuilder d2 = new StringBuilder("{" + q3 + "token" + q3 + ": " + q3);
    while (d2.length() < 4_000_000) d2.append("a b");
    u0 = System.nanoTime();
    String d2o = Redact.text(d2.toString());
    u1 = System.nanoTime() - u0;
    T.check("a 4 million character unterminated deep value is redacted quickly", d2o.equals("{" + q3 + "token" + q3 + ": " + q3 + "[redacted]") && u1 < 3_000_000_000L);
    StringBuilder d3 = new StringBuilder("{\"password\": ");
    for (int n = 0; n < 3_000_000; n++) d3.append('\\');
    d3.append("zz");
    u0 = System.nanoTime();
    String d3o = Redact.text(d3.toString());
    u1 = System.nanoTime() - u0;
    T.check("3 million backslashes after a key finish quickly", d3o.startsWith("{\"password\": ") && u1 < 3_000_000_000L);
    StringBuilder d4 = new StringBuilder();
    while (d4.length() < 3_000_000) d4.append("password").append(q3).append(' ');
    u0 = System.nanoTime();
    String d4o = Redact.text(d4.toString());
    u1 = System.nanoTime() - u0;
    T.check("many deep keys with no value finish quickly and stay unchanged", d4o.equals(d4.toString()) && u1 < 3_000_000_000L);
    StringBuilder d5 = new StringBuilder("{\"password");
    for (int n = 0; n < 2_000_000; n++) d5.append('\\');
    d5.append("\": hunter2hunter2}");
    u0 = System.nanoTime();
    String d5o = Redact.text(d5.toString());
    u1 = System.nanoTime() - u0;
    T.check("2 million backslashes inside a key quote finish quickly and the value is redacted", d5o.endsWith("[redacted]}") && !d5o.contains("hunter2") && u1 < 3_000_000_000L);

    // The same for single quotes (Python or JavaScript style): an odd run of backslashes before a ' is an escaped quote.
    for (int bs : new int[] {1, 3, 7, 15}) {
      String q = sq(bs);
      String name = "single quotes, " + bs + " backslashes";
      T.eq(name + ": quoted value", "{" + q + "password" + q + ":" + q + "[redacted]" + q + "}", Redact.text("{" + q + "password" + q + ":" + q + "hunter2hunter2" + q + "}"));
      T.eq(name + ": short value is redacted too", "{" + q + "api_key" + q + ": " + q + "[redacted]" + q + "}", Redact.text("{" + q + "api_key" + q + ": " + q + "sk-abc" + q + "}"));
      T.eq(name + ": value with spaces and a tail", "{" + q + "token" + q + ": " + q + "[redacted]" + q + ",'n': 1} tail", Redact.text("{" + q + "token" + q + ": " + q + "ab cd ef" + q + ",'n': 1} tail"));
      T.eq(name + ": plain key quote, escaped value", "{'password': " + q + "[redacted]" + q + "}", Redact.text("{'password': " + q + "hunter2hunter2" + q + "}"));
      T.eq(name + ": bare word", "{" + q + "password" + q + ": [redacted]}", Redact.text("{" + q + "password" + q + ": hunter2hunter2}"));
      T.eq(name + ": bare number", "{" + q + "api_key" + q + ": [redacted]}", Redact.text("{" + q + "api_key" + q + ": 12345678}"));
      T.eq(name + ": true is left", "{" + q + "password" + q + ": true}", Redact.text("{" + q + "password" + q + ": true}"));
      T.eq(name + ": value of only backslashes is left", "{" + q + "password" + q + ": \\\\\\\\}", Redact.text("{" + q + "password" + q + ": \\\\\\\\}"));
      T.eq(name + ": non-secret key is left", "{" + q + "name" + q + ":" + q + "hunter2hunter2" + q + "}", Redact.text("{" + q + "name" + q + ":" + q + "hunter2hunter2" + q + "}"));
      T.eq(name + ": longer key name is left", "{" + q + "token_count" + q + ":" + q + "5000" + q + "}", Redact.text("{" + q + "token_count" + q + ":" + q + "5000" + q + "}"));
      T.eq(name + ": empty value is left", "{" + q + "token" + q + ":" + q + q + "}", Redact.text("{" + q + "token" + q + ":" + q + q + "}"));
      T.eq(name + ": unterminated value is redacted to the end of the line", "{" + q + "token" + q + ": " + q + "[redacted]\nnext", Redact.text("{" + q + "token" + q + ": " + q + "leaky words\nnext"));
      String once = Redact.text("{" + q + "password" + q + ":" + q + "hunter2hunter2" + q + "}");
      T.eq(name + ": redaction is idempotent", once, Redact.text(once));
      T.check(name + ": snippet hides the value", !Redact.snippet("x " + q + "secret" + q + ": " + q + "abcd1234" + q, 200).contains("abcd1234"));
    }
    String s1 = sq(1), s3 = sq(3), s7 = sq(7);
    T.eq("double-quoted key with an escaped double-quoted value is redacted", "{\"password\": " + q1 + "[redacted]" + q1 + "}", Redact.text("{\"password\": " + q1 + "hunter2hunter2" + q1 + "}"));
    T.eq("Python repr of a dict", "{'password': \\'[redacted]\\'}", Redact.text("{'password': \\'hunter2hunter2\\'}"));
    T.eq("single-quoted JSON inside a double-quoted JSON string", "{\"note\": \"{" + s1 + "token" + s1 + ": " + s1 + "[redacted]" + s1 + "}\"}",
        Redact.text("{\"note\": \"{" + s1 + "token" + s1 + ": " + s1 + "abcd1234" + s1 + "}\"}"));
    T.eq("deeper escaped single quote inside a level-2 value does not end it", "{" + s3 + "token" + s3 + ": " + s3 + "[redacted]" + s3 + "} tail",
        Redact.text("{" + s3 + "token" + s3 + ": " + s3 + "ab" + s7 + "cd ef" + s3 + "} tail"));
    T.eq("a shallower single-quote escape ends a deep value and stays", "{" + s1 + "x" + s1 + ": " + s1 + "{" + s3 + "token" + s3 + ": " + s3 + "[redacted]" + s1 + "}",
        Redact.text("{" + s1 + "x" + s1 + ": " + s1 + "{" + s3 + "token" + s3 + ": " + s3 + "abcd1234" + s1 + "}"));
    T.eq("two single-quote pairs in a row are both redacted", "{" + s3 + "password" + s3 + ":" + s3 + "[redacted]" + s3 + "," + s3 + "token" + s3 + ":" + s3 + "[redacted]" + s3 + "}",
        Redact.text("{" + s3 + "password" + s3 + ":" + s3 + "hunter2hunter2" + s3 + "," + s3 + "token" + s3 + ":" + s3 + "abcd1234" + s3 + "}"));
    T.eq("a double-quoted value with an apostrophe inside is not cut by it", "{" + q1 + "token" + q1 + ": " + q1 + "[redacted]" + q1 + "}",
        Redact.text("{" + q1 + "token" + q1 + ": " + q1 + "it's secret" + q1 + "}"));
    T.eq("escaped apostrophes in ordinary text are left", "don\\'t panic, it\\'s fine: \\'ok\\'", Redact.text("don\\'t panic, it\\'s fine: \\'ok\\'"));
    T.eq("a non-secret escaped single-quoted pair is left", "{\\'name\\': \\'hunter2hunter2\\'}", Redact.text("{\\'name\\': \\'hunter2hunter2\\'}"));
    T.eq("unquoted password: true is still redacted next to escaped single quotes", "password=[redacted]", Redact.text("password: true"));
    T.eq("true after an escaped single-quoted key stays", "{\\'password\\': true}", Redact.text("{\\'password\\': true}"));

    StringBuilder e1 = new StringBuilder();
    String spair = "{" + s3 + "password" + s3 + ": " + s3 + "hunter2hunter2" + s3 + "," + s7 + "x" + s7 + ": 1} ";
    while (e1.length() < 3_000_000) e1.append(spair);
    long v0 = System.nanoTime();
    String e1o = Redact.text(e1.toString());
    long v1 = System.nanoTime() - v0;
    T.check("3 million characters of escaped single-quote pairs are redacted quickly", !e1o.contains("hunter2") && v1 < 3_000_000_000L);
    StringBuilder e2 = new StringBuilder("{" + s3 + "token" + s3 + ": " + s3);
    while (e2.length() < 4_000_000) e2.append("a b");
    v0 = System.nanoTime();
    String e2o = Redact.text(e2.toString());
    v1 = System.nanoTime() - v0;
    T.check("a 4 million character unterminated single-quote value is redacted quickly", e2o.equals("{" + s3 + "token" + s3 + ": " + s3 + "[redacted]") && v1 < 3_000_000_000L);
    StringBuilder e3 = new StringBuilder("{'password': ");
    for (int n = 0; n < 3_000_000; n++) e3.append('\\');
    e3.append("zz");
    v0 = System.nanoTime();
    String e3o = Redact.text(e3.toString());
    v1 = System.nanoTime() - v0;
    T.check("3 million backslashes after a single-quoted key finish quickly", e3o.startsWith("{'password': ") && v1 < 3_000_000_000L);
    StringBuilder e4 = new StringBuilder();
    while (e4.length() < 3_000_000) e4.append("password").append(s3).append(' ');
    v0 = System.nanoTime();
    String e4o = Redact.text(e4.toString());
    v1 = System.nanoTime() - v0;
    T.check("many single-quote keys with no value finish quickly and stay unchanged", e4o.equals(e4.toString()) && v1 < 3_000_000_000L);
    StringBuilder e5 = new StringBuilder("{'password");
    for (int n = 0; n < 2_000_000; n++) e5.append('\\');
    e5.append("': hunter2hunter2}");
    v0 = System.nanoTime();
    String e5o = Redact.text(e5.toString());
    v1 = System.nanoTime() - v0;
    T.check("2 million backslashes inside a single-quoted key finish quickly and the value is redacted", e5o.endsWith("[redacted]}") && !e5o.contains("hunter2") && v1 < 3_000_000_000L);

    // URL user-info passwords
    T.eq("URL password is redacted, user and host stay", "https://bob:[redacted]@example.com/x", Redact.text("https://bob:pa55word@example.com/x"));
    T.eq("URL with an empty user name", "redis://:[redacted]@10.0.0.1:6379", Redact.text("redis://:s3cr3t@10.0.0.1:6379"));
    T.eq("URL inside a sentence keeps the rest", "clone failed for ssh://git:[redacted]@host.example/repo.git: denied", Redact.text("clone failed for ssh://git:hunter2@host.example/repo.git: denied"));
    T.eq("URL without a password is unchanged", "https://bob@example.com/x", Redact.text("https://bob@example.com/x"));
    T.eq("URL with a port and no user-info is unchanged", "http://host:8080/a@b", Redact.text("http://host:8080/a@b"));
    T.eq("URL with a later @ in the query is unchanged", "https://h.example/p?mail=a:b@c.d", Redact.text("https://h.example/p?mail=a:b@c.d"));
    T.eq("URL password redaction is idempotent", "https://bob:[redacted]@example.com/x", Redact.text(Redact.text("https://bob:pa55word@example.com/x")));
    StringBuilder uq = new StringBuilder("http://");
    for (int n = 0; n < 1_000_000; n++) uq.append("a:");
    long uq0 = System.nanoTime();
    String uqo = Redact.text(uq.toString());
    T.check("a long run of colons finishes quickly and is unchanged", uqo.equals(uq.toString()) && System.nanoTime() - uq0 < 3_000_000_000L);

    T.done();
  }

  /** n backslashes followed by a single quote. */
  private static String sq(int n) {
    StringBuilder b = new StringBuilder();
    for (int i = 0; i < n; i++) b.append('\\');
    return b.append('\'').toString();
  }

  /** n backslashes followed by a quote. */
  private static String bq(int n) {
    StringBuilder b = new StringBuilder();
    for (int i = 0; i < n; i++) b.append('\\');
    return b.append('"').toString();
  }
}
