import com.victorious.bots.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import org.json.JSONObject;

/**
 * Victorious Framework: prompt variables in a bot's own instructions. Fixed clock and time zone; the real
 * PromptBuilder over a real SQLite database. Never run on a device or against a live provider.
 */
public final class PromptVarsTest {
  public static void main(String[] a) throws Exception {
    // 2026-12-23 21:05 UTC = 16:05 in New York (UTC-05:00), a Wednesday
    long now = 1798059900000L;
    TimeZone ny = TimeZone.getTimeZone("America/New_York"), utc = TimeZone.getTimeZone("UTC");
    T.eq("date", "2026-12-23", PromptVars.expand("{{date}}", "B", "m", now, ny));
    T.eq("time is 24-hour local", "16:05", PromptVars.expand("{{time}}", "B", "m", now, ny));
    T.eq("time in another zone", "21:05", PromptVars.expand("{{time}}", "B", "m", now, utc));
    T.eq("weekday in English", "Wednesday", PromptVars.expand("{{weekday}}", "B", "m", now, ny));
    T.eq("datetime names the offset, not the zone", "Wednesday 2026-12-23 16:05 (UTC-05:00)", PromptVars.expand("{{datetime}}", "B", "m", now, ny));
    T.eq("offset in UTC", "Wednesday 2026-12-23 21:05 (UTC+00:00)", PromptVars.expand("{{datetime}}", "B", "m", now, utc));
    T.eq("half-hour offset", "UTC+05:30", PromptVars.expand("{{datetime}}", "B", "m", now, TimeZone.getTimeZone("Asia/Kolkata")).replaceAll(".*\\((.*)\\)", "$1"));
    T.check("datetime never contains the zone's name", !PromptVars.expand("{{datetime}}", "B", "m", now, ny).contains("New_York"));
    T.eq("model", "gpt-x", PromptVars.expand("{{model}}", "B", " gpt-x ", now, ny));
    T.eq("no model named", PromptVars.DEFAULT_MODEL, PromptVars.expand("{{model}}", "B", "", now, ny));
    T.eq("null model", PromptVars.DEFAULT_MODEL, PromptVars.expand("{{model}}", "B", null, now, ny));
    T.eq("bot name", "Chief", PromptVars.expand("{{bot}}", "Chief", "m", now, ny));
    T.eq("char is the bot name too", "Chief", PromptVars.expand("{{char}}", "Chief", "m", now, ny));
    T.eq("no bot name", "the bot", PromptVars.expand("{{bot}}", " ", "m", now, ny));
    T.eq("names ignore case and inner spaces", "2026-12-23 / Chief", PromptVars.expand("{{ Date }} / {{BOT}}", "Chief", "m", now, ny));
    T.eq("several in one text", "Today is Wednesday 2026-12-23. You run on m.", PromptVars.expand("Today is {{weekday}} {{date}}. You run on {{model}}.", "B", "m", now, ny));
    T.eq("unknown names stay as typed", "{{user}} {{random}} {{original}}", PromptVars.expand("{{user}} {{random}} {{original}}", "B", "m", now, ny));
    T.eq("single braces and odd forms stay", "{date} {{date} {{ date-1 }} {{}} {{{x}}}", PromptVars.expand("{date} {{date} {{ date-1 }} {{}} {{{x}}}", "B", "m", now, ny));
    T.eq("a $ or backslash in the model id is copied literally", "a$1\\b", PromptVars.expand("{{model}}", "B", "a$1\\b", now, ny));
    T.eq("a bot name that looks like a variable is not expanded again", "{{date}}", PromptVars.expand("{{bot}}", "{{date}}", "m", now, ny));
    T.eq("text without variables is returned unchanged", "plain {text}", PromptVars.expand("plain {text}", "B", "m", now, ny));
    T.eq("null text is empty", "", PromptVars.expand(null, "B", "m", now, ny));
    T.check("every advertised name is in the hint and expands", Arrays.stream(PromptVars.NAMES).allMatch(n -> PromptVars.HINT.contains("{{" + n + "}}") && !PromptVars.expand("{{" + n + "}}", "B", "m", now, ny).contains("{{")));

    // ---- the real request builder: only the bot's own instructions are expanded
    Fakes.Env e = Fakes.env();
    e.db.exec("UPDATE bots SET name='Chief', instructions='You are {{bot}}. It is {{weekday}} {{date}}. Model {{model}}.' WHERE id=" + e.bot);
    long prof = e.profiles.save(0, "Cloud", Policy.Kind.CLOUD, "https://api.example.com/v1", "prof-model", "", new JSONObject());
    long chat = e.db.insert("INSERT INTO chats(bot,title,created) VALUES(?,?,?)", e.bot, "c", 1);
    e.db.insert("INSERT INTO messages(chat,role,body,status,created) VALUES(?,?,?,?,?)", chat, "user", "earlier {{date}} question", "done", 1);
    e.db.insert("INSERT INTO messages(chat,role,body,status,created) VALUES(?,?,?,?,?)", chat, "assistant", "earlier {{date}} reply", "done", 1);
    e.db.exec("UPDATE chats SET summary='summary says {{date}}' WHERE id=" + chat);
    Memory mem = new Memory(e.db, e.kv);
    JSONObject bot = e.db.one("SELECT * FROM bots WHERE id=?", e.bot);
    JSONObject chatRow = e.db.one("SELECT * FROM chats WHERE id=?", chat);
    PromptBuilder.Attachment f = new PromptBuilder.Attachment();
    f.name = "x.txt";
    f.text = "file says {{date}}";
    PromptBuilder.Built b = new PromptBuilder(e.db, mem).build(bot, chatRow, e.profiles.get(prof), "what is {{date}}?", Collections.singletonList(f), "extra {{date}}");
    String sys = b.plan.turns.get(0).content;
    T.check("instructions are expanded in the system prompt", sys.startsWith("You are Chief. It is ") && !sys.startsWith("You are {{bot}}") && sys.contains("Model prof-model."));
    T.check("the expanded date looks like a date", sys.matches("(?s)You are Chief\\. It is [A-Z][a-z]+day \\d{4}-\\d{2}-\\d{2}\\..*"));
    T.check("the summary is left alone", sys.contains("summary says {{date}}"));
    T.check("extra system text is left alone", sys.contains("extra {{date}}"));
    String last = b.plan.turns.get(b.plan.turns.size() - 1).content;
    T.check("the owner's message is left alone", last.contains("what is {{date}}?"));
    T.check("attachments are left alone", last.contains("file says {{date}}"));
    boolean history = false;
    for (Rules.Turn t : b.plan.turns) if (t.content.contains("earlier {{date}} reply") || t.content.contains("earlier {{date}} question")) history = true;
    T.check("history is left alone", history);
    T.check("the saved instructions keep the variables", e.db.one("SELECT instructions FROM bots WHERE id=?", e.bot).optString("instructions").contains("{{date}}"));
    e.db.exec("UPDATE bots SET model='bot-model' WHERE id=" + e.bot);
    bot = e.db.one("SELECT * FROM bots WHERE id=?", e.bot);
    T.check("a bot's own model wins over the profile's", new PromptBuilder(e.db, mem).build(bot, chatRow, e.profiles.get(prof), "hi", null, "").plan.turns.get(0).content.contains("Model bot-model."));
    T.check("no profile and no model: the default model", new PromptBuilder(e.db, mem).build(e.db.one("SELECT id,name,instructions,project,'' AS model FROM bots WHERE id=?", e.bot), null, null, "hi", null, "").plan.turns.get(0).content.contains("Model " + PromptVars.DEFAULT_MODEL + "."));

    // ---- source scans
    String src = new String(Files.readAllBytes(Paths.get("app/src/main/java/com/victorious/bots/PromptVars.java")), StandardCharsets.UTF_8);
    T.check("PromptVars is pure Java with no network, database or secret", !src.contains("import android.") && !src.contains("java.net") && !src.contains("Db ") && !src.contains("Secrets"));
    String main = new String(Files.readAllBytes(Paths.get("app/src/main/java/com/victorious/bots/MainActivity.java")), StandardCharsets.UTF_8);
    T.check("the DroidCommand path expands the instructions too", main.contains("PromptVars.expand(bot.optString(\"instructions\"), bot.optString(\"name\"), asked)"));
    T.check("the bot editor shows the hint", main.contains("PromptVars.HINT"));
    T.done();
  }
}
