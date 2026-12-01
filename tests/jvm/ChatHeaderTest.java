import com.victorious.bots.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import org.json.JSONObject;

/** Chat header wording and narrow-screen bottom-bar source guards. */
public final class ChatHeaderTest {
  static Profile profile(String name, Policy.Kind kind) {
    return new Profile(1, name, kind, "", "", "", new JSONObject(), new JSONObject());
  }

  static String header(Profile p, String model, Policy.Mode mode) {
    Gateway.Plan plan = new Gateway.Plan();
    plan.profile = p;
    plan.model = model == null ? "" : model;
    plan.mode = mode;
    return plan.header();
  }

  static String read(String path) throws Exception {
    return new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8);
  }

  public static void main(String[] a) throws Exception {
    Profile dca = profile("DroidCommand AI", Policy.Kind.DROIDCOMMAND);
    T.eq("built-in DroidCommand name is not repeated", "DroidCommand AI", dca.describe());
    T.eq(
        "chat header drops the duplicate kind",
        "DroidCommand AI · no model set · Cloud allowed",
        header(dca, "", Policy.Mode.ALLOW_CLOUD));
    T.eq(
        "the old repeated wording is gone",
        false,
        header(dca, "", Policy.Mode.ALLOW_CLOUD).contains("DroidCommand AI · DroidCommand AI"));

    Profile named = profile("OpenAI-style", Policy.Kind.CLOUD);
    T.eq("a distinct cloud name keeps the kind", "OpenAI-style · Cloud", named.describe());
    T.eq(
        "cloud header includes name, kind, model and policy",
        "OpenAI-style · Cloud · gpt-4o · Cloud allowed",
        header(named, "gpt-4o", Policy.Mode.ALLOW_CLOUD));

    Profile pc = profile("Home lab", Policy.Kind.PC);
    T.eq("a distinct PC name keeps the kind", "Home lab · PC", pc.describe());
    T.eq(
        "PC header includes name, kind, model and policy",
        "Home lab · PC · llama · PC only",
        header(pc, "llama", Policy.Mode.PC_ONLY));

    Profile namedPc = profile("PC", Policy.Kind.PC);
    T.eq("a profile named PC does not repeat the kind", "PC", namedPc.describe());
    T.eq("header for a profile named PC", "PC · llama · PC only", header(namedPc, "llama", Policy.Mode.PC_ONLY));

    Profile namedCloud = profile("Cloud", Policy.Kind.CLOUD);
    T.eq("a profile named Cloud does not repeat the kind", "Cloud", namedCloud.describe());

    Profile caseDca = profile("droidcommand ai", Policy.Kind.DROIDCOMMAND);
    T.eq("kind match is case-insensitive and keeps the given name", "droidcommand ai", caseDca.describe());

    Profile longer = profile("DroidCommand AI assistant", Policy.Kind.DROIDCOMMAND);
    T.eq(
        "a longer name still shows the kind",
        "DroidCommand AI assistant · DroidCommand AI",
        longer.describe());

    Gateway.Plan missing = new Gateway.Plan();
    missing.profile = null;
    missing.model = "";
    missing.mode = Policy.Mode.ALLOW_CLOUD;
    T.eq("no profile", "no provider configured · Cloud allowed", missing.header());

    String ui = read("app/src/main/java/com/victorious/bots/Ui.java");
    T.check("navButton exists", ui.contains("public Button navButton("));
    T.check("nav buttons stay on one line", ui.contains("setSingleLine(true)") && ui.contains("setMaxLines(1)"));
    T.check("nav buttons drop the default Button min-width", ui.contains("setMinWidth(0)") && ui.contains("setMinimumWidth(0)"));
    T.check("nav buttons ellipsize rather than wrap", ui.contains("TextUtils.TruncateAt.END"));
    T.check("nav buttons keep the neon theme via button()", ui.contains("Button b = button(label, run, selected)"));

    String main = read("app/src/main/java/com/victorious/bots/MainActivity.java");
    T.check("bottom bar uses navButton", main.contains("ui.navButton("));
    T.check("bottom bar does not use the wrapping button() for tabs", !main.contains("ui.button(name,"));
    T.check("chat header uses the Plan.header helper", main.contains("plan.header()"));
    T.check(
        "chat header does not concatenate describe and mode by hand",
        !main.contains("plan.describe() + \" · \" + plan.mode.label"));

    T.done();
  }
}
