import com.victorious.bots.*;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Background file intake and image shrinking: size rules, the shrinker contract and source guards. */
public final class AttachIntakeTest {
  static byte[] png(int size) {
    byte[] b = new byte[size];
    byte[] sig = {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10, 0, 0, 0, 13};
    System.arraycopy(sig, 0, b, 0, sig.length);
    return b;
  }

  static byte[] jpeg(int size) {
    byte[] b = new byte[size];
    b[0] = (byte) 0xff;
    b[1] = (byte) 0xd8;
    b[2] = (byte) 0xff;
    return b;
  }

  /** Fake shrinker: returns a small JPEG and records what it was given. */
  static final class Fake implements Attachments.Shrinker {
    int calls, seenBytes;
    String seenMime;
    Attachments.Shrunk answer = new Attachments.Shrunk(jpeg(1000), "image/jpeg", 1568, 1176, 4032, 3024);
    RuntimeException boom;

    public Attachments.Shrunk shrink(byte[] image, String mime) throws IOException {
      calls++;
      seenBytes = image.length;
      seenMime = mime;
      if (boom != null) throw boom;
      return answer;
    }
  }

  static String src(String name) throws Exception {
    return new String(Files.readAllBytes(Paths.get("app/src/main/java/com/victorious/bots/" + name)), StandardCharsets.UTF_8);
  }

  public static void main(String[] a) throws Exception {
    // ---- geometry
    T.eq("photo fits 1568 on the long side", "1568x1176", fit(4032, 3024));
    T.eq("portrait keeps aspect", "1176x1568", fit(3024, 4032));
    T.eq("small image unchanged", "800x600", fit(800, 600));
    T.eq("edge exactly at limit unchanged", "1568x10", fit(1568, 10));
    T.eq("degenerate size", "0x0", fit(0, 10));
    T.eq("very thin image keeps one pixel", "1568x1", fit(100000, 2));
    T.eq("sample size for a 12 MP photo", 2, Attachments.sampleSize(4032, 3024, 1568));
    T.eq("sample size for a 50 MP photo", 4, Attachments.sampleSize(8160, 6120, 1568));
    T.eq("no sampling for a small image", 1, Attachments.sampleSize(1000, 800, 1568));
    T.check("decoded size never below target", 8160 / Attachments.sampleSize(8160, 6120, 1568) >= 1568);

    // ---- a big photo is read whole and shrunk
    Fake f = new Fake();
    byte[] big = jpeg(9 * 1024 * 1024);
    Attachments.Result r = Attachments.read("IMG_0001.jpg", new ByteArrayInputStream(big), f);
    T.eq("9 MB photo accepted after shrinking", "image", r.kind);
    T.eq("shrinker saw the whole photo", big.length, f.seenBytes);
    T.eq("shrinker told the real type", "image/jpeg", f.seenMime);
    T.check("data URI is the shrunk image", r.dataUri.startsWith("data:image/jpeg;base64,") && r.dataUri.length() < 2000);
    T.eq("size is the picked file's", (long) big.length, r.size);
    T.eq("checksum is the picked file's", hex(java.security.MessageDigest.getInstance("SHA-256").digest(big)), r.sha256);
    T.check("note says resized and details removed", r.note.contains("resized to 1568×1176") && r.note.contains("photo details removed"));

    // ---- small image: still re-encoded (metadata removed) but not called resized
    f.answer = new Attachments.Shrunk(png(500), "image/png", 300, 200, 300, 200);
    r = Attachments.read("shot.png", new ByteArrayInputStream(png(2000)), f);
    T.eq("small png accepted", "image", r.kind);
    T.eq("small png note", "photo details removed", r.note);
    T.check("png stays png", r.dataUri.startsWith("data:image/png;base64,"));

    // ---- limits
    f.calls = 0;
    r = Attachments.read("huge.jpg", new ByteArrayInputStream(jpeg(Attachments.MAX_SOURCE_IMAGE_BYTES + 1)), f);
    T.eq("image over 24 MB refused", "unsupported", r.kind);
    T.eq("refused image never decoded", 0, f.calls);
    f.answer = new Attachments.Shrunk(jpeg(Attachments.MAX_IMAGE_BYTES + 1), "image/jpeg", 1568, 1176, 4032, 3024);
    T.eq("shrink result still over 4 MB refused (big source)", "unsupported", Attachments.read("p.jpg", new ByteArrayInputStream(jpeg(6 * 1024 * 1024)), f).kind);
    f.answer = new Attachments.Shrunk("not an image".getBytes(StandardCharsets.UTF_8), "image/jpeg", 1, 1, 1, 1);
    T.eq("shrinker output that is not an image is not sent (big source)", "unsupported", Attachments.read("p.jpg", new ByteArrayInputStream(jpeg(6 * 1024 * 1024)), f).kind);
    f.answer = null;
    r = Attachments.read("odd.jpg", new ByteArrayInputStream(jpeg(3000)), f);
    T.check("undecodable small image sent as picked, and said so", r.kind.equals("image") && r.note.contains("sent as picked"));
    T.eq("undecodable big image refused", "unsupported", Attachments.read("odd.jpg", new ByteArrayInputStream(jpeg(5 * 1024 * 1024)), f).kind);
    f.boom = new IllegalStateException("decoder crashed");
    T.eq("crashing decoder on a big image is a refusal, not a crash", "unsupported", Attachments.read("x.jpg", new ByteArrayInputStream(jpeg(5 * 1024 * 1024)), f).kind);
    f.boom = null;

    // ---- without a shrinker (JVM callers, routines): the old 4 MB rule is unchanged
    T.eq("no shrinker: 5 MB image refused", "unsupported", Attachments.read("p.jpg", new ByteArrayInputStream(jpeg(5 * 1024 * 1024))).kind);
    r = Attachments.read("p.png", new ByteArrayInputStream(png(3000)));
    T.check("no shrinker: small image as picked, no note", r.kind.equals("image") && r.note.isEmpty());

    // ---- text is not affected by the shrinker
    f.calls = 0;
    r = Attachments.read("Main.java", new ByteArrayInputStream("class A {}".getBytes(StandardCharsets.UTF_8)), f);
    T.check("text file read as text, shrinker not called", r.kind.equals("text") && f.calls == 0);
    byte[] log = new byte[3 * 1024 * 1024];
    Arrays.fill(log, (byte) 'x');
    r = Attachments.read("crash.log", new ByteArrayInputStream(log), f);
    T.check("long log still shortened, not buffered as an image", r.kind.equals("text") && r.truncated && f.calls == 0);
    T.eq("tiny file under 16 bytes still read", "text", Attachments.read("a.txt", new ByteArrayInputStream("hi".getBytes(StandardCharsets.UTF_8)), f).kind);

    // ---- source guards
    String main = src("MainActivity.java"), shrink = src("ImageShrink.java");
    int h = main.indexOf("private void handleAttach(Intent data)");
    String handle = main.substring(h, main.indexOf("private String displayName", h));
    T.check("files are read inside app.runAsync", handle.indexOf("app.runAsync(") >= 0 && handle.indexOf("app.runAsync(") < handle.indexOf("Attachments.read("));
    T.check("results are added on the UI thread", handle.indexOf("runOnUiThread(") > handle.indexOf("Attachments.read(") && handle.indexOf("pending.add(") > handle.indexOf("runOnUiThread("));
    T.check("images go through ImageShrink", handle.contains("new ImageShrink()") && handle.contains("Attachments.read(name, in, shrink)"));
    T.check("late results for another chat are dropped", handle.contains("chatId != forChat"));
    T.check("late results after the screen closed are dropped", handle.contains("isDestroyed()"));
    T.check("send waits while files are read", main.contains("if (attachReading > 0) {") && main.indexOf("if (attachReading > 0) {") < main.indexOf("doSend(input, 0, false, true);"));
    T.check("ImageShrink turns photos upright", shrink.contains("TAG_ORIENTATION"));
    T.check("ImageShrink re-encodes (drops metadata)", shrink.contains("compress("));
    T.check("ImageShrink samples on decode", shrink.contains("inSampleSize = Attachments.sampleSize"));
    T.check("ImageShrink uses no light colour", !shrink.contains("Color.WHITE") && shrink.contains("Ui.BG"));
    T.done();
  }

  static String hex(byte[] d) {
    StringBuilder s = new StringBuilder();
    for (byte x : d) s.append(String.format("%02x", x));
    return s.toString();
  }

  static String fit(int w, int h) {
    int[] s = Attachments.fit(w, h, Attachments.MAX_IMAGE_EDGE);
    return s[0] + "x" + s[1];
  }
}
