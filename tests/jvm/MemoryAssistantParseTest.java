import com.victorious.bots.*;
import java.util.*;

/** MemoryAssistant.parseFacts: how a model reply becomes at most five short, clean suggestion strings. */
public final class MemoryAssistantParseTest {
  static String rep(char c, int n) {
    StringBuilder b = new StringBuilder();
    for (int i = 0; i < n; i++) b.append(c);
    return b.toString();
  }

  public static void main(String[] a) {
    T.eq("empty array gives nothing", 0, MemoryAssistant.parseFacts("[]").size());
    T.eq("empty reply gives nothing", 0, MemoryAssistant.parseFacts("").size());
    T.eq("only a closing bracket gives nothing", 0, MemoryAssistant.parseFacts("] [").size());
    T.eq("malformed array gives nothing", 0, MemoryAssistant.parseFacts("[\"abcdefg\",").size());

    List<String> five = MemoryAssistant.parseFacts("[\"fact one\",\"fact two\",\"fact three\",\"fact four\",\"fact five\",\"fact six\",\"fact seven\"]");
    T.eq("at most five facts are kept", 5, five.size());
    T.eq("the first five keep their order", "fact five", five.get(4));

    List<String> ws = MemoryAssistant.parseFacts("[\"  likes   short\\n answers \"]");
    T.eq("whitespace is trimmed and collapsed", Arrays.asList("likes short answers"), ws);

    T.eq("five characters is too short", 0, MemoryAssistant.parseFacts("[\"abcde\"]").size());
    T.eq("six characters is kept", 1, MemoryAssistant.parseFacts("[\"abcdef\"]").size());
    T.eq("padding does not count toward the minimum", 0, MemoryAssistant.parseFacts("[\"   abc   \"]").size());
    T.eq("exactly MAX_BODY is kept", 1, MemoryAssistant.parseFacts("[\"" + rep('a', Memory.MAX_BODY) + "\"]").size());
    T.eq("MAX_BODY + 1 is dropped", 0, MemoryAssistant.parseFacts("[\"" + rep('a', Memory.MAX_BODY + 1) + "\"]").size());

    List<String> mixed = MemoryAssistant.parseFacts("[42, null, {\"a\":1}, [\"nested fact\"], true, \"real fact\"]");
    T.eq("non-string items are skipped", Arrays.asList("real fact"), mixed);

    T.eq("skipped items do not use up the five slots", 5,
        MemoryAssistant.parseFacts("[1,2,3,\"fact one\",\"fact two\",\"fact three\",\"fact four\",\"fact five\"]").size());
    T.eq("too-short items do not use up the five slots", 5,
        MemoryAssistant.parseFacts("[\"a\",\"b\",\"fact one\",\"fact two\",\"fact three\",\"fact four\",\"fact five\"]").size());

    T.eq("a top-level object is not parsed as facts", 0, MemoryAssistant.parseFacts("{\"facts\":\"abcdefgh\"}").size());
    T.eq("prose before and after is tolerated", Arrays.asList("prefers dark mode"),
        MemoryAssistant.parseFacts("Here you go:\n```json\n[\"prefers dark mode\"]\n```\nHope that helps"));
    T.done();
  }
}
