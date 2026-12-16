import com.victorious.bots.Tls;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.net.ssl.HttpsURLConnection;

/** Direct checks of per-connection certificate pinning (Tls.pinnedFactory), against a real TLS server. */
public final class TlsPinTest {
  static int status(TestServer s, String pin) throws Exception {
    HttpsURLConnection c = (HttpsURLConnection) new URL(s.base("/ping")).openConnection();
    c.setSSLSocketFactory(Tls.pinnedFactory(pin));
    c.setHostnameVerifier(Tls.PIN_ONLY);
    c.setConnectTimeout(5000);
    c.setReadTimeout(5000);
    return c.getResponseCode();
  }

  public static void main(String[] a) throws Exception {
    // Known SHA-256 vector (empty input) and uppercase hex form.
    T.eq("sha256Hex of empty input", "E3B0C44298FC1C149AFBF4C8996FB92427AE41E4649B934CA495991B7852B855", Tls.sha256Hex(new byte[0]));
    T.eq("sha256Hex is 64 chars", 64, Tls.sha256Hex(new byte[] {1, 2, 3}).length());

    // A malformed pin is refused before any connection exists.
    T.throwsIae("short pin refused", () -> Tls.pinnedFactory("ABCD"));
    T.throwsIae("non-hex pin refused", () -> Tls.pinnedFactory("Z".repeat(64)));
    T.throwsIae("empty pin refused", () -> Tls.pinnedFactory(""));

    Path dir = Files.createTempDirectory("tlspin");
    TestServer s = new TestServer(dir);
    Path dir2 = Files.createTempDirectory("tlspin2");
    TestServer other = new TestServer(dir2);
    try {
      s.on("/ping", ex -> TestServer.reply(ex, 200, "{}"));
      T.eq("matching pin connects", 200, status(s, s.fingerprint));
      T.eq("colon-separated lowercase pin is normalised", 200, status(s, s.fingerprint.replaceAll("(..)(?!$)", "$1:").toLowerCase()));

      T.check("a different certificate's pin is refused", refused(s, other.fingerprint));
      T.check("an all-zero pin is refused", refused(s, "0".repeat(64)));
      T.check("a pin differing in one digit is refused", refused(s, flip(s.fingerprint)));
    } finally {
      s.stop();
      other.stop();
    }
    T.done();
  }

  static String flip(String hex) {
    char c = hex.charAt(0);
    return (c == 'A' ? 'B' : 'A') + hex.substring(1);
  }

  static boolean refused(TestServer s, String pin) {
    try {
      status(s, pin);
      return false;
    } catch (javax.net.ssl.SSLException e) {
      return true;
    } catch (Exception e) {
      System.out.println("  unexpected " + e);
      return false;
    }
  }
}
