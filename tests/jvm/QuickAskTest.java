import com.victorious.bots.*;
import com.victorious.bots.Policy.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Home widget, launcher shortcut, Quick Settings tile and quick-ask (roadmap item 5): pure rules plus source/resource guards. */
public final class QuickAskTest {
  static List<QuickAsk.Bot> bots(Object... v) {
    List<QuickAsk.Bot> l = new ArrayList<>();
    for (int i = 0; i < v.length; i += 2) l.add(new QuickAsk.Bot(((Number) v[i]).longValue(), (String) v[i + 1]));
    return l;
  }

  static String read(String p) throws Exception {
    return new String(Files.readAllBytes(Paths.get(p)), StandardCharsets.UTF_8);
  }

  static String code(String s) {
    return s.replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("//[^\\n]*", "");
  }

  public static void main(String[] a) throws Exception {
    // resolve
    T.eq("no bots", QuickAsk.Kind.NO_BOTS, QuickAsk.resolve(3, "A", bots(), false).kind);
    T.eq("null bots", QuickAsk.Kind.NO_BOTS, QuickAsk.resolve(0, "", null, false).kind);
    QuickAsk.Target t = QuickAsk.resolve(2, "Beta", bots(1, "Alpha", 2, "Beta"), false);
    T.eq("pinned bot opens", QuickAsk.Kind.OPEN, t.kind);
    T.eq("  the pinned bot", 2L, t.bot);
    T.eq("force choose shows the chooser", QuickAsk.Kind.CHOOSE, QuickAsk.resolve(2, "Beta", bots(1, "Alpha", 2, "Beta"), true).kind);
    T.eq("nothing pinned, two bots: chooser", QuickAsk.Kind.CHOOSE, QuickAsk.resolve(0, "", bots(1, "Alpha", 2, "Beta"), false).kind);
    T.eq("pinned bot deleted: chooser", QuickAsk.Kind.CHOOSE, QuickAsk.resolve(9, "Gone", bots(1, "Alpha", 2, "Beta"), false).kind);
    T.eq("pinned id reused by another bot: chooser", QuickAsk.Kind.CHOOSE, QuickAsk.resolve(2, "Old name", bots(1, "Alpha", 2, "Beta"), false).kind);
    T.eq("negative pin ignored", QuickAsk.Kind.CHOOSE, QuickAsk.resolve(-1, "Alpha", bots(1, "Alpha", 2, "Beta"), false).kind);
    t = QuickAsk.resolve(0, "", bots(7, "Only"), false);
    T.eq("single bot needs no chooser", QuickAsk.Kind.OPEN, t.kind);
    T.eq("  and is the target", 7L, t.bot);
    T.eq("single bot even when force-choose", QuickAsk.Kind.OPEN, QuickAsk.resolve(0, null, bots(7, "Only"), true).kind);
    T.eq("null pinned name does not match", QuickAsk.Kind.CHOOSE, QuickAsk.resolve(1, null, bots(1, "Alpha", 2, "Beta"), false).kind);

    // chat reuse
    T.check("no chat yet: new", !QuickAsk.reuseChat(0, 0));
    T.check("empty latest chat is reused", QuickAsk.reuseChat(5, 0));
    T.check("chat with messages: new conversation", !QuickAsk.reuseChat(5, 1));

    // widget label
    T.eq("label plain", "Writer", QuickAsk.widgetLabel("Writer"));
    T.eq("label null", QuickAsk.NO_BOT_LABEL, QuickAsk.widgetLabel(null));
    T.eq("label blank", QuickAsk.NO_BOT_LABEL, QuickAsk.widgetLabel(" \n\t "));
    T.eq("label collapses whitespace and control chars", "My bot two", QuickAsk.widgetLabel("  My\n bot\u0000\u0007  two "));
    String longName = "abcdefghijklmnopqrstuvwxyz0123456789";
    T.eq("label clipped", longName.substring(0, 23) + "…", QuickAsk.widgetLabel(longName));
    T.eq("label length bounded", QuickAsk.NAME_MAX, QuickAsk.widgetLabel(longName).length());
    String emoji = "123456789012345678901234567😀😀";
    String lab = QuickAsk.widgetLabel(emoji);
    T.check("label never splits a surrogate pair", lab.length() <= QuickAsk.NAME_MAX && !Character.isHighSurrogate(lab.charAt(lab.length() - 2)));
    T.check("label of short emoji name kept", QuickAsk.widgetLabel("Bot 😀").equals("Bot 😀"));

    // intent
    T.check("action matches", QuickAsk.isQuickAsk("com.victorious.bots.QUICK_ASK"));
    T.check("other actions do not", !QuickAsk.isQuickAsk("android.intent.action.MAIN") && !QuickAsk.isQuickAsk(null) && !QuickAsk.isQuickAsk("com.victorious.bots.QUICK_ASK "));

    // Policy first: a chat that quick-ask would open still obeys PC-only with no PC to use, and no request is made.
    Fakes.Env e = Fakes.env();
    e.profiles.setDefault(e.cloud);
    e.kv.put(Profiles.GLOBAL_POLICY, Mode.PC_ONLY.id);
    long chat = e.db.insert("INSERT INTO chats(bot,title,created,uid) VALUES(?,?,?,?)", e.bot, "New conversation", 1L, "q1");
    Gateway.Req r = new Gateway.Req();
    r.purpose = Purpose.CHAT;
    r.botId = e.bot;
    r.turns = Arrays.asList(new Rules.Turn("system", "s"), new Rules.Turn("user", "hi"));
    r.profileOverride = ChatProvider.route(e.db, chat, e.bot);
    boolean denied = false;
    try { e.gateway.run(r); } catch (Gateway.Denied d) { denied = true; }
    T.check("PC-only and a cloud default: the quick-ask chat is refused", denied);
    T.eq("  with no network call", 0, e.calls.size());

    // Source guards.
    String widget = code(read("app/src/main/java/com/victorious/bots/AskWidget.java"));
    for (String bad : new String[] {"Gateway", "Provider.", "HttpURLConnection", "java.net", "RunnerClient", "DcaBridge", "app.db", "BotApp", "Db ", "putExtra(\"text", "Intent.EXTRA_TEXT", "startService", "sendBroadcast", "getBotId", "messages"}) {
      T.check("AskWidget does not reference " + bad.trim(), !widget.contains(bad));
    }
    T.check("AskWidget reads only the pinned name", widget.contains("PREF_NAME") && !widget.contains("SELECT"));
    T.check("AskWidget PendingIntents are immutable", widget.contains("FLAG_IMMUTABLE") && !widget.contains("FLAG_MUTABLE"));
    String qa = code(read("app/src/main/java/com/victorious/bots/QuickAsk.java"));
    T.check("QuickAsk is pure (no android, no network)", !qa.contains("android.") && !qa.contains("java.net"));

    String tile = code(read("app/src/main/java/com/victorious/bots/QuickAskTile.java"));
    for (String bad : new String[] {"Gateway", "Provider.", "HttpURLConnection", "java.net", "RunnerClient", "DcaBridge", "app.db", "BotApp", "Db ", "putExtra(\"text", "Intent.EXTRA_TEXT", "getStringExtra", "startService", "sendBroadcast", "doSend", "sendViaDroidCommand", "SELECT"}) {
      T.check("QuickAskTile does not reference " + bad.trim(), !tile.contains(bad));
    }
    T.check("QuickAskTile launches the same QUICK_ASK action", tile.contains("QuickAsk.ACTION") && tile.contains("MainActivity.class"));
    T.check("QuickAskTile does not force the chooser", tile.contains("EXTRA_CHOOSE, false") || tile.contains("EXTRA_CHOOSE,false"));
    T.check("QuickAskTile collapses the shade with startActivityAndCollapse", tile.contains("startActivityAndCollapse"));
    T.check("QuickAskTile uses the API 34+ PendingIntent overload", tile.contains("SDK_INT >= 34") && tile.contains("PendingIntent.getActivity") && tile.contains("startActivityAndCollapse("));
    T.check("QuickAskTile PendingIntents are immutable", tile.contains("FLAG_IMMUTABLE") && !tile.contains("FLAG_MUTABLE"));
    T.check("QuickAskTile unlocks first when the device is locked", tile.contains("isLocked()") && tile.contains("unlockAndRun"));

    String main = read("app/src/main/java/com/victorious/bots/MainActivity.java");
    int s0 = main.indexOf("private void handleQuickAsk"), s1 = main.indexOf("private void captureDraft");
    T.check("quick-ask handlers located", s0 > 0 && s1 > s0);
    String handlers = code(main.substring(s0, s1));
    for (String bad : new String[] {"doSend", "send(", "app.ask", "gateway.run", "sendViaDroidCommand", "getStringExtra", "EXTRA_TEXT", "getData()", "setText("}) {
      T.check("quick-ask handler does not call " + bad, !handlers.contains(bad));
    }
    T.check("quick-ask handler takes no text from the intent", !handlers.contains("getStringExtra") && handlers.contains("getBooleanExtra"));
    T.check("quick-ask opens the composer through the normal chat screen", handlers.contains("focusComposer = true") && handlers.contains("render()"));

    // Manifest: no new uses-permission, widget receiver not exported, tile service exported only with BIND_QUICK_SETTINGS_TILE (Android requires this).
    String man = read("app/src/main/AndroidManifest.xml");
    T.check("INTERNET and RECEIVE_BOOT_COMPLETED remain", man.contains("android.permission.INTERNET") && man.contains("android.permission.RECEIVE_BOOT_COMPLETED"));
    T.eq("permissions are INTERNET, RECEIVE_BOOT_COMPLETED and POST_NOTIFICATIONS", 3, man.split("<uses-permission", -1).length - 1);
    T.check("the extra permission is POST_NOTIFICATIONS", man.contains("android.permission.POST_NOTIFICATIONS"));
    T.check("BIND_QUICK_SETTINGS_TILE is not a uses-permission", !man.contains("<uses-permission android:name=\"android.permission.BIND_QUICK_SETTINGS_TILE\""));
    T.check("widget receiver declared and not exported", man.matches("(?s).*<receiver android:name=\"\\.AskWidget\" android:exported=\"false\">.*"));
    T.check("widget provider meta-data", man.contains("android.appwidget.provider") && man.contains("@xml/ask_widget_info"));
    T.check("shortcut meta-data on the launcher activity", man.contains("android.app.shortcuts") && man.contains("@xml/shortcuts"));
    T.eq("quick-ask action declared once", 1, man.split("com.victorious.bots.QUICK_ASK", -1).length - 1);
    T.eq("exactly three exported components (MainActivity, QuickAskTile and the text-only ShareActivity)", 3, man.split("android:exported=\"true\"", -1).length - 1);
    T.check("tile service is exported and requires BIND_QUICK_SETTINGS_TILE",
        man.contains("android:name=\".QuickAskTile\"")
            && man.contains("android:permission=\"android.permission.BIND_QUICK_SETTINGS_TILE\"")
            && man.matches("(?s).*<service android:name=\"\\.QuickAskTile\" android:exported=\"true\" android:permission=\"android.permission.BIND_QUICK_SETTINGS_TILE\".*"));
    T.check("tile is registered with the QS_TILE action", man.contains("android.service.quicksettings.action.QS_TILE"));
    T.check("tile icon and label are declared", man.contains("android:icon=\"@drawable/ic_qs_ask\"") && man.contains("android:label=\"@string/tile_ask_label\""));
    T.check("manifest and QuickAsk agree on the action", man.contains("\"" + QuickAsk.ACTION + "\""));
    String sc = read("app/src/main/res/xml/shortcuts.xml");
    T.check("shortcut intent uses the action and this package", sc.contains("android:action=\"" + QuickAsk.ACTION + "\"") && sc.contains("android:targetPackage=\"com.victorious.bots\""));
    T.check("shortcut passes no text", !sc.contains("<extra"));

    // Resources: dark neon only, references to colors.xml, no chat text on the widget.
    for (String f : new String[] {"layout/widget_ask.xml", "drawable/widget_bg.xml", "drawable/widget_button.xml"}) {
      String x = read("app/src/main/res/" + f);
      T.check(f + " has no colour literal", !x.matches("(?s).*#[0-9a-fA-F]{6,8}.*") && !x.contains("@android:color"));
    }
    String lay = read("app/src/main/res/layout/widget_ask.xml");
    T.check("widget background is the neon navy", read("app/src/main/res/drawable/widget_bg.xml").contains("@color/vb_bg"));
    T.check("widget button is cyan with navy text", read("app/src/main/res/drawable/widget_button.xml").contains("@color/vb_accent") && lay.contains("android:textColor=\"@color/vb_bg\""));
    T.eq("widget has exactly three views and no list/message views", 3, lay.split("<TextView", -1).length - 1);
    T.check("widget has no list or edit view", !lay.contains("ListView") && !lay.contains("EditText") && !lay.contains("RemoteViewsService"));
    String info = read("app/src/main/res/xml/ask_widget_info.xml");
    T.check("widget never auto-updates on a timer", info.contains("android:updatePeriodMillis=\"0\""));
    T.check("widget is home-screen only (not lock screen)", info.contains("android:widgetCategory=\"home_screen\""));
    T.check("widget and tile text is English", read("app/src/main/res/values/strings.xml").matches("(?s)[\\x00-\\x7F]*"));
    String icon = read("app/src/main/res/drawable/ic_qs_ask.xml");
    T.check("tile icon has no colour literal", !icon.matches("(?s).*#[0-9a-fA-F]{6,8}.*") && !icon.contains("@android:color"));
    T.check("tile icon is monochrome neon accent", icon.contains("android:fillColor=\"@color/vb_accent\"") && icon.split("android:fillColor", -1).length - 1 == 1);
    T.check("tile icon is a vector", icon.contains("<vector") && icon.contains("<path"));
    String strings = read("app/src/main/res/values/strings.xml");
    T.check("tile label and description are present", strings.contains("name=\"tile_ask_label\">Ask a bot<") && strings.contains("name=\"tile_ask_description\">Opens a chat. Nothing is sent from here.<"));
    T.done();
  }
}
