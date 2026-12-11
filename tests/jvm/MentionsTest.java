import com.victorious.bots.*;
import java.util.*;

/** Mentions: @Name / @everyone parsing, word boundaries, longest name wins, exclusion and muting. */
public final class MentionsTest {
  static List<Mentions.Member> team() {
    return Arrays.asList(
        new Mentions.Member(1, "Android", false),
        new Mentions.Member(2, "Android Engineer", false),
        new Mentions.Member(3, "QA", false),
        new Mentions.Member(4, "Notes", true));
  }

  static String ids(List<Mentions.Member> l) {
    StringBuilder sb = new StringBuilder();
    for (Mentions.Member m : l) sb.append(m.id).append(',');
    return sb.toString();
  }

  public static void main(String[] a) throws Exception {
    T.check("@everyone is found", Mentions.everyone("hey @everyone look"));
    T.check("@EVERYONE is case-insensitive", Mentions.everyone("@EVERYONE"));
    T.check("@everyone at the very start", Mentions.everyone("@everyone go"));
    T.check("@everyoneelse is not @everyone", !Mentions.everyone("hi @everyoneelse"));
    T.check("a@everyone (glued to a word) is not @everyone", !Mentions.everyone("mail a@everyone"));
    T.check("@everyone_x is not @everyone", !Mentions.everyone("@everyone_x"));
    T.check("@everyone before punctuation counts", Mentions.everyone("ping @everyone, please"));

    T.eq("@everyone returns unmuted members only", "1,2,3,", ids(Mentions.find("@everyone", team(), -1)));
    T.eq("@everyone skips the excluded sender", "1,3,", ids(Mentions.find("@everyone", team(), 2)));

    T.eq("a single name is found", "3,", ids(Mentions.find("@QA please check", team(), -1)));
    T.eq("names match case-insensitively", "3,", ids(Mentions.find("@qa please check", team(), -1)));
    T.eq("no mention returns nothing", "", ids(Mentions.find("no mentions here", team(), -1)));
    T.eq("a name without @ is not a mention", "", ids(Mentions.find("QA please", team(), -1)));
    T.eq("a muted member can still be named directly", "4,", ids(Mentions.find("@Notes write this down", team(), -1)));

    T.eq("order of first appearance, not list order", "3,1,", ids(Mentions.find("@QA then @Android", team(), -1)));
    T.eq("the same member twice is listed once", "3,", ids(Mentions.find("@QA and again @QA", team(), -1)));

    T.eq("longest name claims its span", "2,", ids(Mentions.find("@Android Engineer fix it", team(), -1)));
    T.eq("the shorter name still matches on its own", "1,", ids(Mentions.find("@Android fix it", team(), -1)));
    T.eq("both match when named separately", "1,2,", ids(Mentions.find("@Android and @Android Engineer", team(), -1)));

    T.eq("word boundary after: @QAs is not @QA", "", ids(Mentions.find("@QAs", team(), -1)));
    T.eq("word boundary after: @QA_team is not @QA", "", ids(Mentions.find("@QA_team", team(), -1)));
    T.eq("punctuation after is a boundary", "3,", ids(Mentions.find("thanks @QA.", team(), -1)));
    T.eq("word boundary before: x@QA is not @QA", "", ids(Mentions.find("x@QA", team(), -1)));
    T.eq("end of text is a boundary", "3,", ids(Mentions.find("over to @QA", team(), -1)));

    T.eq("the excluded sender is never returned", "", ids(Mentions.find("@QA", team(), 3)));
    T.eq("an empty member list yields nothing", "", ids(Mentions.find("@QA", new ArrayList<Mentions.Member>(), -1)));

    System.out.println("MentionsTest: " + T.passed + " passed, " + T.failed + " failed");
    if (T.failed > 0) System.exit(1);
  }
}
