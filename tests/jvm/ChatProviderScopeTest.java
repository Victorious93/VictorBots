import com.victorious.bots.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.regex.*;
import org.json.JSONObject;

/**
 * Pins two AGENTS.md rules about the per-chat provider pick (schema v5 {@code chats.profile}): it is fed to {@code Gateway} only for
 * owner-initiated CHAT (so no background purpose, routine, memory, summary or team turn can read it), and it stays out of backups
 * (it is a local id). Test only, no behaviour change.
 */
public final class ChatProviderScopeTest {
  static final String SRC = "app/src/main/java/com/victorious/bots/";

  static String read(String p) throws Exception {
    return new String(Files.readAllBytes(Paths.get(p)), StandardCharsets.UTF_8);
  }

  static String code(String s) {
    return s.replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("//[^\\n]*", "");
  }

  /** Source files (other than the allowed ones) that mention ChatProvider. */
  static List<String> users(Map<String, String> sources, Set<String> allowed) {
    List<String> out = new ArrayList<>();
    for (Map.Entry<String, String> s : sources.entrySet())
      if (!allowed.contains(s.getKey()) && Pattern.compile("\\bChatProvider\\b").matcher(code(s.getValue())).find()) out.add(s.getKey());
    Collections.sort(out);
    return out;
  }

  public static void main(String[] a) throws Exception {
    Map<String, String> sources = new TreeMap<>();
    try (DirectoryStream<Path> ds = Files.newDirectoryStream(Paths.get(SRC), "*.java")) {
      for (Path p : ds) sources.put(p.getFileName().toString(), read(p.toString()));
    }
    T.check("scanned the app sources", sources.size() > 50 && sources.containsKey("MainActivity.java"));

    // 1. Only ChatProvider itself, the owner's chat screen and the migration doc comment may name it.
    Set<String> allowed = new HashSet<>(Arrays.asList("ChatProvider.java", "MainActivity.java", "Migrations.java"));
    T.eq("no background or other source uses ChatProvider", "[]", users(sources, allowed).toString());
    Map<String, String> fake = new TreeMap<>(sources);
    fake.put("RoutineService.java", "class RoutineService { long p = ChatProvider.route(db, 1, 2); }");
    T.eq("scanner flags a background user", "[RoutineService.java]", users(fake, allowed).toString());
    fake.put("RoutineService.java", "class RoutineService { /* ChatProvider.route */ // ChatProvider\n }");
    T.eq("scanner ignores comments", "[]", users(fake, allowed).toString());

    // 2. In MainActivity every route() result is used for the CHAT purpose or the chat's own request, never a background one.
    String main = code(sources.get("MainActivity.java"));
    Matcher m = Pattern.compile("ChatProvider\\.route\\(").matcher(main);
    int n = 0;
    while (m.find()) {
      n++;
      String after = main.substring(m.start(), Math.min(main.length(), m.start() + 200));
      boolean chat = after.contains("Purpose.CHAT") || after.contains("profileOverride") || main.substring(Math.max(0, m.start() - 120), m.start()).contains("profileOverride");
      // The read-only route preview shown with an owner-started DroidCommand job from the chat is also a chat use.
      chat = chat || main.substring(Math.max(0, m.start() - 120), m.start()).contains("JobRoutePreview.preview(");
      T.check("route() call " + n + " belongs to the chat request", chat);
    }
    T.check("MainActivity still routes chats through ChatProvider", n >= 2);
    for (String bg : new String[] {"Purpose.ROUTINE", "Purpose.MEMORY", "Purpose.SUMMARY", "Purpose.ROUTING", "Purpose.TEAM"}) {
      Matcher p = Pattern.compile("ChatProvider\\.route\\([^;]*" + Pattern.quote(bg)).matcher(main);
      T.check("route() never feeds " + bg, !p.find());
    }

    // 3. A chat's pick is not exported: not in the backup, not in the text, and restore ignores the field.
    Fakes.Env e = Fakes.env();
    long chat = e.db.insert("INSERT INTO chats(bot,title,created,uid) VALUES(?,?,?,?)", e.bot, "Picked", 1L, "pick-uid");
    ChatProvider.set(e.db, e.profiles, chat, e.pc);
    T.eq("pick is set", e.pc, ChatProvider.chosen(e.db, chat));
    JSONObject backup = Backup.export(e.db);
    JSONObject exported = null;
    for (int i = 0; i < backup.getJSONArray("chats").length(); i++) {
      JSONObject c = backup.getJSONArray("chats").getJSONObject(i);
      if ("pick-uid".equals(c.optString("uid"))) exported = c;
    }
    T.check("the chat is in the backup", exported != null);
    T.check("exported chat has no profile field", exported != null && !exported.has("profile") && !exported.has("profile_name"));
    T.check("exported chat lists no key naming the pick", exported != null && !exported.toString().toLowerCase(Locale.ROOT).contains("profile"));

    Fakes.Env target = Fakes.env();
    JSONObject tampered = new JSONObject(backup.toString());
    for (int i = 0; i < tampered.getJSONArray("chats").length(); i++) tampered.getJSONArray("chats").getJSONObject(i).put("profile", e.pc).put("profile_name", "My PC");
    Backup.Preview ap = Backup.apply(target.db, tampered.toString(), Backup.OnConflict.SKIP);
    T.check("a tampered backup still applies", ap != null && ap.ok());
    T.eq("the chat was restored", 1L, target.db.count("SELECT COUNT(*) n FROM chats WHERE uid='pick-uid'"));
    T.eq("restore never sets a chat's pick", 0L, target.db.count("SELECT COUNT(*) n FROM chats WHERE profile IS NOT NULL"));
    T.done();
  }
}
