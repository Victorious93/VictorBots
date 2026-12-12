import com.victorious.bots.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.List;

/** Unsent composer text kept per conversation: storage rules and the screen wiring that uses them. */
public final class ChatDraftsTest {
  static String read(String p) throws Exception {
    return new String(Files.readAllBytes(Paths.get(p)), StandardCharsets.UTF_8);
  }

  static String S(String c, int n) {
    StringBuilder b = new StringBuilder();
    for (int i = 0; i < n; i++) b.append(c);
    return b.toString();
  }

  /** Body of a method, from its signature to the next blank line followed by a member at the same indent (rough but stable). */
  static String slice(String src, String from, String to) {
    int a = src.indexOf(from), b = src.indexOf(to, a + 1);
    return a < 0 || b < 0 ? "" : src.substring(a, b);
  }

  public static void main(String[] a) throws Exception {
    // ---- round trip ----
    String j = ChatDrafts.put("", 7, "hello there");
    T.eq("round trip", "hello there", ChatDrafts.get(j, 7));
    T.eq("unknown conversation has no draft", "", ChatDrafts.get(j, 8));
    T.eq("empty store has no draft", "", ChatDrafts.get("", 7));
    T.eq("null store has no draft", "", ChatDrafts.get(null, 7));
    String odd = "Qu\"ote \\ back\ttab\nline2\r\n🙂 ünï \u0000 end";
    T.eq("awkward text survives JSON", odd, ChatDrafts.get(ChatDrafts.put("", 3, odd), 3));
    String two = ChatDrafts.put(ChatDrafts.put("", 1, "one"), 2, "two");
    T.eq("second write keeps the first", "one", ChatDrafts.get(two, 1));
    T.eq("overwrite replaces", "uno", ChatDrafts.get(ChatDrafts.put(two, 1, "uno"), 1));
    T.eq("overwrite does not duplicate", 2, ChatDrafts.size(ChatDrafts.put(two, 1, "uno")));
    T.eq("spaces-only text is kept as typed", "   ", ChatDrafts.get(ChatDrafts.put("", 4, "   "), 4));

    // ---- per-conversation isolation ----
    String iso = ChatDrafts.put(ChatDrafts.put(ChatDrafts.put("", 10, "direct A"), 11, "direct B"), 12, "team C");
    T.eq("conversation 10 keeps its own text", "direct A", ChatDrafts.get(iso, 10));
    T.eq("conversation 11 keeps its own text", "direct B", ChatDrafts.get(iso, 11));
    T.eq("team 12 keeps its own text", "team C", ChatDrafts.get(iso, 12));
    String iso2 = ChatDrafts.put(iso, 11, "direct B edited");
    T.eq("changing one conversation leaves another alone", "direct A", ChatDrafts.get(iso2, 10));
    T.eq("changing one conversation leaves a team alone", "team C", ChatDrafts.get(iso2, 12));
    String iso3 = ChatDrafts.remove(iso, 11);
    T.eq("removing one conversation leaves the others", "direct A", ChatDrafts.get(iso3, 10));
    T.eq("removed conversation is gone", "", ChatDrafts.get(iso3, 11));

    // ---- removal ----
    T.eq("remove drops the draft", "", ChatDrafts.get(ChatDrafts.remove(j, 7), 7));
    T.eq("remove of an absent id is harmless", 1, ChatDrafts.size(ChatDrafts.remove(j, 99)));
    T.eq("saving empty text removes the draft", "", ChatDrafts.get(ChatDrafts.put(j, 7, ""), 7));
    T.eq("saving null text removes the draft", 0, ChatDrafts.size(ChatDrafts.put(j, 7, null)));
    T.eq("invalid conversation id is not stored", 0, ChatDrafts.size(ChatDrafts.put("", 0, "x")));
    List<Long> gone = Arrays.asList(10L, 12L);
    String del = ChatDrafts.removeAll(iso, gone);
    T.eq("removeAll drops deleted conversations (1)", "", ChatDrafts.get(del, 10));
    T.eq("removeAll drops deleted conversations (2)", "", ChatDrafts.get(del, 12));
    T.eq("removeAll keeps the rest", "direct B", ChatDrafts.get(del, 11));
    T.eq("removeAll with null list keeps everything", 3, ChatDrafts.size(ChatDrafts.removeAll(iso, null)));

    // ---- bounds ----
    String big = S("a", ChatDrafts.MAX_TEXT + 500);
    T.eq("long draft is cut at the bound", ChatDrafts.MAX_TEXT, ChatDrafts.get(ChatDrafts.put("", 5, big), 5).length());
    T.eq("draft exactly at the bound is kept whole", ChatDrafts.MAX_TEXT, ChatDrafts.get(ChatDrafts.put("", 5, S("b", ChatDrafts.MAX_TEXT)), 5).length());
    String emoji = "🙂"; // surrogate pair
    String split = S("c", ChatDrafts.MAX_TEXT - 1) + emoji + "tail";
    String cut = ChatDrafts.bound(split);
    T.eq("cut never splits a surrogate pair", ChatDrafts.MAX_TEXT - 1, cut.length());
    T.check("no dangling high surrogate", !Character.isHighSurrogate(cut.charAt(cut.length() - 1)));
    String fits = S("c", ChatDrafts.MAX_TEXT - 2) + emoji + "tail";
    T.eq("pair that fits exactly is kept", ChatDrafts.MAX_TEXT, ChatDrafts.bound(fits).length());
    T.check("kept pair is intact", ChatDrafts.bound(fits).endsWith(emoji));
    T.eq("bound(null) is empty", "", ChatDrafts.bound(null));
    String stored = ChatDrafts.get(ChatDrafts.put("", 6, split), 6);
    T.check("stored long text has no dangling surrogate", !Character.isHighSurrogate(stored.charAt(stored.length() - 1)));

    String many = "";
    for (int i = 1; i <= ChatDrafts.MAX_CONVERSATIONS + 5; i++) many = ChatDrafts.put(many, i, "draft " + i);
    T.eq("number of stored conversations is bounded", ChatDrafts.MAX_CONVERSATIONS, ChatDrafts.size(many));
    T.eq("oldest conversation is dropped first", "", ChatDrafts.get(many, 1));
    T.eq("fifth oldest is dropped too", "", ChatDrafts.get(many, 5));
    T.eq("sixth oldest survives", "draft 6", ChatDrafts.get(many, 6));
    T.eq("newest survives", "draft " + (ChatDrafts.MAX_CONVERSATIONS + 5), ChatDrafts.get(many, ChatDrafts.MAX_CONVERSATIONS + 5));
    String touched = ChatDrafts.put(many, 6, "draft 6 again");
    touched = ChatDrafts.put(touched, 1000, "new");
    T.eq("a re-saved conversation counts as newest", "draft 6 again", ChatDrafts.get(touched, 6));
    T.eq("the next oldest is dropped instead", "", ChatDrafts.get(touched, 7));
    T.eq("still bounded after churn", ChatDrafts.MAX_CONVERSATIONS, ChatDrafts.size(touched));

    // ---- bad stored JSON ----
    for (String bad : new String[] {"not json", "{", "[]", "null", "{\"v\":2,\"d\":[{\"id\":1,\"t\":\"x\"}]}", "{\"v\":1}", "{\"v\":1,\"d\":\"x\"}", "{\"d\":[{\"id\":1,\"t\":\"x\"}]}"}) {
      T.eq("bad stored JSON is ignored: " + bad, "", ChatDrafts.get(bad, 1));
      T.eq("writing over bad stored JSON starts clean: " + bad, "y", ChatDrafts.get(ChatDrafts.put(bad, 2, "y"), 2));
    }
    T.eq("oversized stored JSON is ignored", "", ChatDrafts.get("{\"v\":1,\"d\":[{\"id\":1,\"t\":\"" + S("z", ChatDrafts.MAX_JSON) + "\"}]}", 1));
    String mixed = "{\"v\":1,\"d\":[{\"id\":1,\"t\":\"ok\"},{\"id\":2,\"t\":5},{\"id\":-3,\"t\":\"neg\"},{\"id\":4},\"junk\",{\"id\":5,\"t\":\"\"}]}";
    T.eq("valid entry among bad ones is kept", "ok", ChatDrafts.get(mixed, 1));
    T.eq("non-string text is skipped", "", ChatDrafts.get(mixed, 2));
    T.eq("non-positive id is skipped", 1, ChatDrafts.size(mixed));
    String over = "{\"v\":1,\"d\":[{\"id\":1,\"t\":\"" + S("q", ChatDrafts.MAX_TEXT + 10) + "\"}]}";
    T.eq("over-long stored text is bounded on read", ChatDrafts.MAX_TEXT, ChatDrafts.get(over, 1).length());

    // ---- pure Java, not exported ----
    String cd = read("app/src/main/java/com/victorious/bots/ChatDrafts.java");
    T.check("ChatDrafts has no android imports", !cd.contains("import android"));
    String backup = read("app/src/main/java/com/victorious/bots/Backup.java");
    T.check("workspace backup does not include chat drafts", !backup.contains("chat_drafts") && !backup.contains("ChatDrafts"));

    // ---- source scans: leaving stores rather than only discarding ----
    String src = read("app/src/main/java/com/victorious/bots/MainActivity.java");
    String team = read("app/src/main/java/com/victorious/bots/TeamScreen.java");
    String leave = slice(src, "void leaveConversation()", "private void saveOpenDraft()");
    T.check("leave captures the composer", leave.contains("captureDraft();"));
    T.check("leaving a direct chat stores its draft", leave.contains("storeDraft(chatId, draft)"));
    T.check("leaving clears the in-memory direct draft", leave.contains("draft = \"\";"));
    T.check("leaving a team chat stores its draft", leave.contains("teamScreen.leave(chatId, this)"));
    T.check("leaving during an edit does not store the edit text", leave.contains("if (editUserId == 0) storeDraft(chatId, draft);"));
    String teamLeave = slice(team, "void leave(long chatId", "void saveIfNotEditing");
    T.check("team leave stores unless editing", teamLeave.contains("if (editUserId == 0) a.storeDraft(chatId, draft);") && teamLeave.contains("draft = \"\";"));
    T.check("back button leaves through leaveConversation", slice(src, "public void onBackPressed()", "draft = \"\";").contains("leaveConversation();"));
    T.check("back arrow leaves through leaveConversation", src.contains("\"Back to bots\", () -> { leaveConversation(); botId = chatId = 0;"));
    T.check("team back arrow leaves through leaveConversation", slice(src, "void closeChats()", "tab = \"Teams\";").contains("leaveConversation();"));
    T.check("opening a bot saves the previous conversation first", slice(src, "private void openBot(long id)", "List<JSONObject> chats").contains("leaveConversation();"));
    T.check("opening a bot restores its stored draft", slice(src, "private void openBot(long id)", "pending.clear();").contains("restoreDirectDraft();"));
    T.check("new conversation saves the previous one first", src.contains("case 0: leaveConversation(); chatId = app.store.newChat(botId);"));
    T.check("choosing another conversation saves the previous one first", slice(src, "private void chooseChat()", "private void confirmDelete").contains("leaveConversation();"));
    T.check("choosing another conversation restores its stored draft", slice(src, "private void chooseChat()", "private void confirmDelete").contains("restoreDirectDraft();"));
    String quick = slice(src, "private void quickOpen(", "pending.clear();");
    T.check("quick-ask saves the previous conversation before switching", quick.contains("leaveConversation();"));
    T.check("quick-ask restores the opened conversation's draft", quick.contains("restoreDirectDraft();"));
    T.check("Host.go saves the open conversation before navigating away", slice(src, "public void go(String t, String s, long id)", "tab = t;").contains("leaveConversation();"));
    T.check("memory shortcut saves before clearing the chat ids", src.contains("case 4: long b = botId; leaveConversation(); botId = chatId = 0;"));
    T.check("opening a team restores that team's draft", slice(src, "void openTeam(long id)", "render();").contains("teamScreen.enter(id);"));
    T.check("pause saves the open draft", slice(src, "protected void onPause()", "voice.stop();").contains("saveOpenDraft();"));
    T.check("pause does not store an in-progress direct edit", slice(src, "private void saveOpenDraft()", "private void restoreDirectDraft()").contains("if (editUserId == 0) storeDraft(chatId, draft);"));
    T.check("rotation still saves the direct draft in the bundle", src.contains("b.putString(\"draft\", draft);") && src.contains("draft = state.getString(\"draft\", \"\");"));
    T.check("team draft is restored when the team chat is drawn after recreation", team.contains("if (shownChat != chatId) {") && slice(team, "if (shownChat != chatId) {", "}").contains("enter(chatId);"));

    // ---- deliberate text is not overwritten ----
    String discuss = slice(src, "ui.choose(\"Choose a specialist\"", "render();");
    T.check("discuss saves the previous conversation first", discuss.contains("leaveConversation();"));
    T.check("discuss keeps its review prompt", discuss.contains("draft = \"Review this context and propose the next step:\\n\\n\" + text;"));
    T.check("discuss stores the prompt as the new conversation's draft", discuss.indexOf("draft = \"Review this context") < discuss.indexOf("storeDraft(chatId, draft);"));
    T.check("discuss does not restore over the prompt", !discuss.contains("restoreDirectDraft"));
    T.check("restore only fills an empty composer", src.contains("if (draft.isEmpty() && editUserId == 0) draft = storedDraft(chatId);"));

    // ---- edit text is not saved as the unsent draft ----
    String startEdit = slice(src, "private void startEdit(JSONObject userMsg)", "draft = userMsg.optString(\"body\");");
    T.check("starting a direct edit stores the text typed before it", startEdit.contains("if (editUserId == 0) storeDraft(chatId, draft);"));
    T.check("starting a direct edit captures the composer first", startEdit.contains("captureDraft();"));
    String teamStart = slice(team, "private void startEdit(long chatId", "draft = userMsg.optString(\"body\");");
    T.check("starting a team edit stores the text typed before it", teamStart.contains("if (editUserId == 0) act().storeDraft(chatId, draft);"));
    T.check("cancelling a direct edit restores the stored unsent draft", src.contains("\"Cancel editing\", () -> { editUserId = 0; draft = storedDraft(chatId);"));
    T.check("cancelling a team edit restores the stored unsent draft", team.contains("\"Cancel editing\", () -> { editUserId = 0; draft = act().storedDraft(chatId);"));
    T.check("no edit cancel clears the composer to empty", !src.contains("\"Cancel editing\", () -> { editUserId = 0; draft = \"\";") && !team.contains("\"Cancel editing\", () -> { editUserId = 0; draft = \"\";"));

    // ---- sent ----
    T.check("a normal direct send forgets the stored draft", src.contains("if (!replacement) {\n      storeDraft(chatId, \"\");"));
    T.check("a sent direct edit brings back the pre-edit draft", src.contains("return wasEdit ? storedDraft(chatId) : \"\";"));
    T.eq("both direct send paths (provider and DroidCommand) use afterSend", 2, src.split("draft = afterSend\\(replace != null, wasEdit\\);", -1).length - 1);
    T.eq("wasEdit is read before the edit id is cleared", 2, src.split("boolean wasEdit = replace != null && editUserId != 0;", -1).length - 1);
    T.check("a normal team send forgets the stored draft", team.contains("act().storeDraft(chatId, \"\"); // sent"));
    T.check("a sent team edit brings back the pre-edit draft", team.contains("draft = act().storedDraft(chatId); // the edit was sent"));

    // ---- deletion ----
    String delSrc = slice(src, "private void confirmDelete(boolean whole)", "render();\n    });");
    T.check("deleting a bot collects its conversations", delSrc.contains("SELECT id FROM chats WHERE bot=?"));
    T.check("deleting a conversation or bot drops stored drafts", delSrc.contains("dropStoredDrafts(gone);"));
    T.check("deleting a team chat drops its stored draft after leaving", team.indexOf("closeChats(); // leaving stores") < team.indexOf("dropStoredDrafts(java.util.Collections.singletonList(id));"));
    T.check("drafts live in the private settings file", src.contains("prefs.getString(ChatDrafts.PREF, \"\")"));

    T.done();
  }
}
