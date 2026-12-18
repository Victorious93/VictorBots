import com.victorious.bots.*;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.*;

/** ChatImages storage: the file name and type come from the bytes, not from the declared MIME type, and bad reads never reach the model. */
public final class ChatImagesFormatsTest {
  static final class MemFiles implements ChatImages.Files {
    final Map<String, byte[]> m = new TreeMap<>();
    boolean nullRead, throwRuntime;
    public byte[] read(String n) throws IOException {
      if (throwRuntime) throw new IllegalStateException("boom");
      if (nullRead) return null;
      byte[] b = m.get(n);
      if (b == null) throw new IOException("missing");
      return b;
    }
    public void write(String n, byte[] b) { m.put(n, b); }
    public void delete(String n) { m.remove(n); }
    public List<String> list() { return new ArrayList<>(m.keySet()); }
  }

  static byte[] bytes(int size, int... magic) {
    byte[] b = new byte[size];
    for (int i = 0; i < magic.length; i++) b[i] = (byte) magic[i];
    return b;
  }

  static byte[] png() { return bytes(40, 0x89, 'P', 'N', 'G', 0x0d, 0x0a, 0x1a, 0x0a, 0); }
  static byte[] jpg() { return bytes(40, 0xff, 0xd8, 0xff); }
  static byte[] gif() { return bytes(40, 'G', 'I', 'F', '8', '9', 'a'); }
  static byte[] webp() { return bytes(40, 'R', 'I', 'F', 'F', 0, 0, 0, 0, 'W', 'E', 'B', 'P'); }

  static String uri(byte[] b, String declared) {
    return "data:" + declared + ";base64," + Base64.getEncoder().encodeToString(b);
  }

  static String saved(Fakes.Env e, MemFiles files, long id, byte[] b, String declared) throws IOException {
    boolean ok = ChatImages.save(files, e.db, id, uri(b, declared));
    return ok ? e.db.one("SELECT path FROM attachments WHERE id=?", id).optString("path") : null;
  }

  public static void main(String[] a) throws Exception {
    Fakes.Env e = Fakes.env();
    MemFiles files = new MemFiles();
    long chat = e.db.insert("INSERT INTO chats(bot,title,created) VALUES(?,?,?)", e.bot, "t", 1);
    long m = e.db.insert("INSERT INTO messages(chat,role,body,status,created) VALUES(?,?,?,?,?)", chat, "user", "look", "done", 1);
    long[] id = new long[8];
    for (int i = 0; i < id.length; i++)
      id[i] = e.db.insert("INSERT INTO attachments(message,name,mime,size,sha256,kind) VALUES(?,?,?,?,?,?)", m, "f" + i, "image/jpeg", 9, "x", "image");

    // ---- the extension follows the bytes
    T.eq("png bytes are stored as .png", id[0] + ".png", saved(e, files, id[0], png(), "image/png"));
    T.eq("gif bytes are stored as .gif", id[1] + ".gif", saved(e, files, id[1], gif(), "image/gif"));
    T.eq("webp bytes are stored as .webp", id[2] + ".webp", saved(e, files, id[2], webp(), "image/webp"));
    T.eq("jpeg bytes are stored as .jpg", id[3] + ".jpg", saved(e, files, id[3], jpg(), "image/jpeg"));
    T.eq("png bytes declared as jpeg are still .png", id[4] + ".png", saved(e, files, id[4], png(), "image/jpeg"));
    T.eq("jpeg bytes declared as png are still .jpg", id[5] + ".jpg", saved(e, files, id[5], jpg(), "image/png"));
    T.check("each read back with the type of its bytes",
        ChatImages.dataUri(files, id[0] + ".png").startsWith("data:image/png;base64,")
            && ChatImages.dataUri(files, id[1] + ".gif").startsWith("data:image/gif;base64,")
            && ChatImages.dataUri(files, id[2] + ".webp").startsWith("data:image/webp;base64,")
            && ChatImages.dataUri(files, id[4] + ".png").startsWith("data:image/png;base64,"));

    // ---- refused input leaves the row and the folder alone
    int before = files.m.size();
    T.check("an svg data URI is refused", !ChatImages.save(files, e.db, id[6], uri("<svg/>".getBytes(StandardCharsets.UTF_8), "image/svg+xml")));
    T.check("bad base64 is refused", !ChatImages.save(files, e.db, id[6], "data:image/png;base64,@@@@"));
    T.check("an empty payload is refused", !ChatImages.save(files, e.db, id[6], "data:image/png;base64,"));
    T.check("null is refused", !ChatImages.save(files, e.db, id[6], null));
    T.check("data:text is refused", !ChatImages.save(files, e.db, id[6], uri(png(), "text/plain")));
    T.eq("nothing was written", before, files.m.size());
    T.eq("the row has no path", "", e.db.one("SELECT path FROM attachments WHERE id=?", id[6]).optString("path"));

    // ---- reading back
    files.m.put("500.jpg", jpg());
    byte[] atLimit = jpg();
    byte[] limit = Arrays.copyOf(atLimit, Attachments.MAX_IMAGE_BYTES);
    byte[] over = Arrays.copyOf(atLimit, Attachments.MAX_IMAGE_BYTES + 1);
    files.m.put("501.jpg", limit);
    files.m.put("502.jpg", over);
    T.check("a file exactly at the limit is sent", ChatImages.dataUri(files, "501.jpg") != null);
    T.check("a file that grew past the limit is not sent", ChatImages.dataUri(files, "502.jpg") == null);
    T.check("upper-case extension is not a name this class wrote", ChatImages.dataUri(files, "500.JPG") == null);
    T.check("a 19-digit name is not a name this class wrote", ChatImages.dataUri(files, "1234567890123456789.jpg") == null);
    T.check("a name with a trailing newline is refused", ChatImages.dataUri(files, "500.jpg\n") == null);
    T.check("a nested name is refused", ChatImages.dataUri(files, "a/500.jpg") == null);
    T.check("null name is refused", ChatImages.dataUri(files, null) == null);
    T.check("an unknown extension is refused", ChatImages.dataUri(files, "500.svg") == null && ChatImages.dataUri(files, "500.jpeg") == null);
    files.nullRead = true;
    T.check("a store that returns null gives no image", ChatImages.dataUri(files, "500.jpg") == null);
    files.nullRead = false;
    files.throwRuntime = true;
    T.check("a store that throws gives no image", ChatImages.dataUri(files, "500.jpg") == null);
    files.throwRuntime = false;

    // ---- prune keeps what rows point to, whatever the type
    int removed = ChatImages.prune(files, e.db);
    T.check("only files without a row were removed", removed == 3 && !files.m.containsKey("500.jpg") && !files.m.containsKey("501.jpg") && !files.m.containsKey("502.jpg"));
    T.check("png, gif, webp and jpg files with rows are kept", files.m.containsKey(id[0] + ".png") && files.m.containsKey(id[1] + ".gif")
        && files.m.containsKey(id[2] + ".webp") && files.m.containsKey(id[3] + ".jpg") && files.m.containsKey(id[4] + ".png") && files.m.containsKey(id[5] + ".jpg"));
    T.eq("a second prune removes nothing", 0, ChatImages.prune(files, e.db));

    T.done();
  }
}
