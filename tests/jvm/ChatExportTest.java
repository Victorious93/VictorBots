import com.victorious.bots.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import org.json.JSONObject;

/**
 * Markdown / redacted chat export: formatting by role, timestamps, receipts, header metadata, secret redaction
 * (including escaped quotes), exclusion of keys and avatar bytes, the #143 outside-content guard on every delivery
 * path, and the ArtifactShareTest text-only sharing rules.
 */
public final class ChatExportTest {
  static final TimeZone NY = TimeZone.getTimeZone("America/New_York");
  static final long WHEN = 1795619580000L; // 2026-11-25 10:13 EST

  static ChatExport.Turn t(long id, String role, String status, String kind, String body, long created, long author, String meta) {
    return new ChatExport.Turn(id, role, status, kind, body, created, author, meta);
  }

  static String read(String p) throws Exception {
    return new String(Files.readAllBytes(Paths.get(p)), StandardCharsets.UTF_8);
  }

  public static void main(String[] a) throws Exception {
    ChatExport.Chat coach = new ChatExport.Chat("Trip plan", "Coach", "🧭", false, null);

    // 1. Header and message formatting.
    List<ChatExport.Turn> msgs = Arrays.asList(
        t(1, "user", "done", "text", "First question", WHEN - 60000, 0, "{}"),
        t(2, "assistant", "replaced", "text", "OLD REPLY", WHEN, 0, "{}"),
        t(3, "assistant", "done", "text", "New **reply**", WHEN, 0,
            "{\"model_requested\":\"llama3\",\"model_reported\":\"llama3.1\",\"in_tokens\":12,\"profile\":\"Home PC\",\"profile_kind\":\"PC\"}"),
        t(4, "system", "error", "text", "FAILED", WHEN, 0, "{}"),
        t(5, "assistant", "pending", "text", "PENDING", WHEN, 0, "{}"),
        t(6, "system", "done", "notice", "Round finished", WHEN, 0, "{}"));
    String md = ChatExport.markdown(coach, msgs, null, WHEN, NY);
    T.check("title heading on one line", md.startsWith("# Trip plan\n"));
    T.check("header names bot with symbol", md.contains("- Bot: 🧭 Coach\n"));
    T.check("header names chat", md.contains("- Chat: Trip plan\n"));
    T.check("header has export time in zone", md.contains("- Exported: 2026-11-25 10:13 EST by VictorBots\n"));
    T.check("header counts exported messages only", md.contains("- Messages: 3\n"));
    T.check("redacted by default and labelled", md.contains("- " + ChatExport.REDACTED_LABEL));
    T.check("user role labelled", md.contains("## User · 2026-11-25 10:12 EST\n\nFirst question\n"));
    T.check("bot role labelled with name", md.contains("## Bot (Coach) · 2026-11-25 10:13 EST\n\nNew **reply**\n"));
    T.check("system notice labelled", md.contains("## System (notice) · "));
    T.check("replaced, failed and pending left out", !md.contains("OLD REPLY") && !md.contains("FAILED") && !md.contains("PENDING"));
    T.check("receipt shows route, provider, model and tokens", md.contains("_route: PC · provider: Home PC · model: llama3 (server reported llama3.1) · tokens in/out: 12/unknown_"));
    T.check("user messages carry no receipt", md.indexOf("## User") < md.indexOf("_route"));

    // 2. Empty chat, missing title, missing timestamps.
    String empty = ChatExport.markdown(new ChatExport.Chat("", "", "", false, null), new ArrayList<ChatExport.Turn>(), null, WHEN, NY);
    T.check("empty chat says so", empty.contains("_No messages._") && empty.contains("- Messages: 0\n"));
    T.check("missing title falls back", empty.startsWith("# Conversation\n"));
    T.check("missing bot name falls back", empty.contains("- Bot: Bot\n"));
    String noTs = ChatExport.markdown(coach, Arrays.asList(t(1, "user", "done", "text", "hi", 0, 0, "{}")), null, WHEN, NY);
    T.check("missing timestamp omitted", noTs.contains("## User\n\nhi\n"));
    String multi = ChatExport.markdown(new ChatExport.Chat("Trip\nplan\t2", "Co\nach", "🧭", false, null), null, null, WHEN, NY);
    T.check("newlines in title and bot folded to one line", multi.startsWith("# Trip plan 2\n") && multi.contains("- Bot: 🧭 Co ach\n"));

    // 3. Long chat is bounded.
    StringBuilder big = new StringBuilder();
    for (int i = 0; i < 2000; i++) big.append("0123456789");
    List<ChatExport.Turn> many = new ArrayList<>();
    for (int i = 0; i < 400; i++) many.add(t(i, "user", "done", "text", big.toString(), WHEN, 0, "{}"));
    String cut = ChatExport.markdown(coach, many, null, WHEN, NY);
    T.check("long export cut at the size limit", cut.length() <= ChatExport.MAX_CHARS + 100 && cut.contains("export cut at the size limit"));
    T.check("long export stays under the share sheet limit", cut.length() < BotFolderAccessLimit());

    // 4. Secret redaction, on by default.
    List<ChatExport.Turn> secrets = Arrays.asList(
        t(1, "user", "done", "text", "my key is sk-abcdef123456 and password=hunter2secret", WHEN, 0, "{}"),
        t(2, "assistant", "done", "text", "config: secret=\"ab\\\"cd ef\" tail\n{\"note\": \"{\\\"token\\\": \\\"abcd1234\\\"}\"}\nAuthorization: Bearer abcdef123456", WHEN, 0,
            "{\"model_requested\":\"m\",\"profile\":\"api_key=leakyprofile99\",\"profile_kind\":\"CLOUD\"}"),
        t(3, "user", "done", "text", "clone https://bob:pa55word@host/x", WHEN, 0, "{}"));
    String red = ChatExport.markdown(new ChatExport.Chat("token=titlesecret1", "Coach", "🧭", false, null), secrets, null, WHEN, NY);
    T.check("sk- key redacted", !red.contains("sk-abcdef123456"));
    T.check("password= value redacted", !red.contains("hunter2secret"));
    T.check("escaped-quote secret redacted", !red.contains("cd ef"));
    T.check("escaped-quote JSON secret redacted", !red.contains("abcd1234"));
    T.check("bearer token redacted", !red.contains("abcdef123456"));
    T.check("URL password redacted", !red.contains("pa55word"));
    T.check("secret in title redacted", !red.contains("titlesecret1"));
    T.check("secret in provider name redacted", !red.contains("leakyprofile99"));
    T.check("redaction marker present", red.contains("[redacted]"));
    String plain = ChatExport.markdown(coach, secrets, null, WHEN, NY, false);
    T.check("explicit unredacted export keeps text and says so", plain.contains("hunter2secret") && plain.contains("- " + ChatExport.UNREDACTED_LABEL) && !plain.contains(ChatExport.REDACTED_LABEL));

    // 5. Team chat.
    Map<Long, String> authors = new HashMap<>();
    authors.put(7L, "QA Auditor");
    ChatExport.Chat team = new ChatExport.Chat("Launch", "", "", true, Arrays.asList("Chief of Staff", "QA Auditor"));
    String tm = ChatExport.markdown(team, Arrays.asList(
        t(1, "user", "done", "text", "@QA Auditor check", WHEN, 0, "{}"),
        t(2, "assistant", "done", "text", "Checked", WHEN, 7, "{}"),
        t(3, "assistant", "done", "text", "Unknown author", WHEN, 99, "{}")), authors, WHEN, NY);
    T.check("team header lists members", tm.contains("- Team chat · members: Chief of Staff, QA Auditor\n"));
    T.check("team bot named by author", tm.contains("## Bot (QA Auditor) · "));
    T.check("unknown team author is just Bot", tm.contains("## Bot · "));

    // 6. DroidCommand receipt.
    T.eq("dca receipt", "route: DroidCommand on this phone · model: gemma", ChatExport.receipt("{\"dca\":1,\"dca_used\":\"gemma\"}"));
    T.eq("no receipt for plain meta", "", ChatExport.receipt("{}"));
    T.eq("bad meta ignored", "", ChatExport.receipt("not json"));
    T.eq("cloud route label", "route: cloud · model: gpt", ChatExport.receipt("{\"profile_kind\":\"CLOUD\",\"model_requested\":\"gpt\"}"));

    // 7. Rows from the database: header and export never read keys, profiles' credentials or avatar images.
    Fakes.Env e = Fakes.env();
    long bot = e.db.insert("INSERT INTO bots(name,description,instructions,avatar,image,uid) VALUES(?,?,?,?,?,?)", "Keeper", "", "", "📚", "AVATARBYTESBASE64", "u1");
    long chat = e.db.insert("INSERT INTO chats(bot,title,created,uid) VALUES(?,?,?,?)", bot, "Notes", WHEN, "c1");
    e.db.insert("INSERT INTO messages(chat,role,body,status,created,author,meta) VALUES(?,?,?,?,?,?,?)", chat, "user", "hello token=abcdef123", "done", WHEN, 0, "{}");
    JSONObjectRow(e, bot);
    List<ChatExport.Turn> rows = ChatExport.from(e.db.rows("SELECT id,role,status,kind,body,created,author,meta FROM messages WHERE chat=? ORDER BY id", chat));
    JSONObject b = e.db.one("SELECT name,avatar FROM bots WHERE id=?", bot);
    String db = ChatExport.markdown(new ChatExport.Chat("Notes", b.optString("name"), b.optString("avatar"), false, null), rows, null, WHEN, NY);
    T.check("db export has symbol and body", db.contains("- Bot: 📚 Keeper\n") && db.contains("hello "));
    T.check("db export hides secret", !db.contains("abcdef123"));
    T.check("db export has no avatar image bytes", !db.contains("AVATARBYTESBASE64"));
    T.eq("file name rule kept", BotFolders.chatExportName("Notes", WHEN, NY), ChatExport.fileName("Notes", WHEN, NY));

    // 8. Source rules: delivery paths, guard, sharing.
    String main = read("app/src/main/java/com/victorious/bots/MainActivity.java");
    String teamSrc = read("app/src/main/java/com/victorious/bots/TeamScreen.java");
    String ce = read("app/src/main/java/com/victorious/bots/ChatExport.java");
    T.check("bot menu offers Markdown export", main.contains("\"Export as Markdown (redacted)…\""));
    T.check("team menu offers Markdown export", teamSrc.contains("\"Export as Markdown (redacted)…\"") && teamSrc.contains("exportMarkdownMenu()"));
    T.check("delivery choices: copy, share text, bot folder", main.contains("\"Copy Markdown\", \"Share Markdown as text\", \"Save .md to the bot folder\""));
    T.check("team delivery has no bot folder", main.contains("new String[] {\"Copy Markdown\", \"Share Markdown as text\"}"));
    T.check("redacted is the first (recommended) choice", main.contains("\"Redacted (recommended): hide secrets\", \"Not redacted: keep the text exactly as written\""));
    T.check("copy goes through the guarded clipboard path", main.contains("if (w == 0) copyText(md, label);"));
    T.check("share goes through guardOutbound and the text share sheet", main.contains("guardOutbound(\"Share this \" + label + \"?\"") && main.contains("BotFolderAccess.shareText(\"VictorBots conversation (\" + label + \")\", md)"));
    T.check("save goes through guardOutbound and BotFolderAccess", main.contains("guardOutbound(\"Save this conversation to the bot folder?\"") && main.contains("saveToBotFolder(botId, ChatExport.fileName("));
    T.check("export reads no keys, secrets or avatar images", !ce.contains("SecretStore") && !ce.contains("Secrets") && !ce.contains("image") && !main.contains("SELECT * FROM bots WHERE id=?\", botId);\n      name"));
    T.check("export query selects no image column", main.contains("SELECT id,role,status,kind,body,created,author,meta FROM messages"));
    T.check("ChatExport is pure formatting: no android, file, network or intent", !ce.contains("android.") && !ce.contains("Intent") && !ce.contains("java.net.") && !ce.contains("java.io."));
    T.check("ChatExport default redacts", ce.contains("return markdown(chat, turns, authors, when, zone, true);") && ce.contains("return redact ? Redact.text(out) : out;"));
    T.check("no provider or stream sharing added for chat export", !ce.contains("EXTRA_STREAM") && main.split("EXTRA_STREAM", -1).length - 1 == 1 && !main.contains("getUriForFile") && !ce.contains("FileProvider") && !ce.contains("ArtifactFiles"));
    T.check("no create-document path added for chat export", !main.contains("chatMarkdown") || !main.contains("ACTION_CREATE_DOCUMENT).setType(\"text/markdown\")"));
    String manifest = read("app/src/main/AndroidManifest.xml");
    T.check("manifest has only the job file provider", manifest.split("<provider", -1).length - 1 == 1 && manifest.contains("android:name=\".ArtifactFileProvider\""));
    T.eq("schema stays v13", 13, Migrations.VERSION);
    T.done();
  }

  static int BotFolderAccessLimit() { return 100_000; }

  static void JSONObjectRow(Fakes.Env e, long bot) {}
}
