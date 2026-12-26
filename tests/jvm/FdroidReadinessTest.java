import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.regex.*;

/**
 * F-Droid readiness and Gradle-first build checks (source scan only; nothing here builds, submits or lists the app).
 * Pins the Fastlane store metadata and its length limits, the F-Droid recipe template, the Gradle settings that keep
 * Google's dependency-metadata block out of APKs, the absence of proprietary dependencies, and that no release key
 * or private secret is tracked.
 */
public final class FdroidReadinessTest {
  static final Path META = Paths.get("fastlane/metadata/android/en-US");

  static String read(Path p) throws IOException {
    return new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
  }

  static int chars(String s) {
    String t = s.trim();
    return t.codePointCount(0, t.length());
  }

  /** Removes // and block comments and lower-cases, so prose in comments is not mistaken for a dependency. */
  static String code(String s) {
    return s.replaceAll("(?s)/\\*.*?\\*/", " ").replaceAll("//[^\\n]*", " ").toLowerCase(Locale.ROOT);
  }

  static String field(String gradle, String name) {
    Matcher m = Pattern.compile("\\b" + name.toLowerCase(Locale.ROOT) + "\\s+'?([^'\\s;]+)").matcher(gradle);
    return m.find() ? m.group(1) : null;
  }

  static String yaml(String y, String key) {
    for (String line : y.split("\n")) {
      String x = line.trim();
      if (x.startsWith("#")) continue;
      if (x.startsWith("- ")) x = x.substring(2).trim();
      if (x.startsWith(key + ":")) return x.substring(key.length() + 1).trim();
    }
    return null;
  }

  static List<String> tracked() throws Exception {
    Process p = new ProcessBuilder("git", "ls-files", "-z").redirectErrorStream(true).start();
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    try (InputStream in = p.getInputStream()) {
      byte[] b = new byte[8192];
      int n;
      while ((n = in.read(b)) > 0) out.write(b, 0, n);
    }
    if (p.waitFor() != 0) return null;
    List<String> files = new ArrayList<>();
    for (String f : new String(out.toByteArray(), StandardCharsets.UTF_8).split(String.valueOf((char) 0))) if (!f.isEmpty()) files.add(f);
    return files;
  }


  /** A real PEM private key: a BEGIN marker followed by a long base64 line. Short redaction test fixtures do not count. */
  static boolean realPrivateKey(String x) {
    String[] lines = x.split("\n");
    for (int i = 0; i < lines.length; i++) {
      String l = lines[i].trim();
      if (l.startsWith("-----BEGIN ") && l.contains("PRIVATE KEY") && l.endsWith("-----")) {
        for (int j = i + 1; j < lines.length && j <= i + 3; j++) {
          String b = lines[j].trim();
          if (b.length() >= 40 && b.matches("[A-Za-z0-9+/=]+")) return true;
        }
      }
    }
    return false;
  }

  public static void main(String[] a) throws Exception {
    String appGradle = read(Paths.get("app/build.gradle"));
    String appCode = code(appGradle);
    String versionCode = field(appCode, "versionCode");
    String versionName = field(appCode, "versionName");
    T.eq("app/build.gradle versionCode is 2", "2", versionCode);
    T.eq("app/build.gradle versionName is 0.2.0", "0.2.0", versionName);

    // 1. Fastlane / F-Droid store metadata.
    Path title = META.resolve("title.txt"), shortD = META.resolve("short_description.txt"), fullD = META.resolve("full_description.txt");
    Path log = META.resolve("changelogs").resolve(versionCode + ".txt");
    T.check("title.txt exists", Files.isRegularFile(title));
    T.check("short_description.txt exists", Files.isRegularFile(shortD));
    T.check("full_description.txt exists", Files.isRegularFile(fullD));
    T.check("changelog for versionCode " + versionCode + " exists", Files.isRegularFile(log));
    String t = read(title), s = read(shortD), f = read(fullD), c = Files.isRegularFile(log) ? read(log) : "";
    T.check("title is not empty", chars(t) > 0);
    T.check("title is at most 30 characters (" + chars(t) + ")", chars(t) <= 30);
    T.check("short description is not empty", chars(s) > 0);
    T.check("short description is at most 80 characters (" + chars(s) + ")", chars(s) <= 80);
    T.check("full description is not empty", chars(f) > 0);
    T.check("full description is at most 4000 characters (" + chars(f) + ")", chars(f) <= 4000);
    T.check("changelog is not empty", chars(c) > 0);
    T.check("changelog is at most 500 characters (" + chars(c) + ")", chars(c) <= 500);
    T.eq("title is VictorBots", "VictorBots", t.trim());
    for (String must : new String[] {"starter bots", "DroidCommand", "HTTPS", "Compare mode", "Capability browser", "Per-bot app and task access", "TalkBack", "tablet", "MIT", "No tracking", "root"})
      T.check("full description mentions: " + must, f.contains(must));
    T.check("full description does not claim an F-Droid listing", !f.toLowerCase(Locale.ROOT).contains("available on f-droid") && !f.toLowerCase(Locale.ROOT).contains("get it on f-droid"));
    for (Path p : new Path[] {title, shortD, fullD, log}) {
      if (!Files.isRegularFile(p)) continue;
      String x = read(p);
      T.check(p.getFileName() + " has no HTML tags", !Pattern.compile("<[a-zA-Z/][^>]*>").matcher(x).find());
      T.check(p.getFileName() + " has no carriage returns", x.indexOf((char) 13) < 0);
    }
    try (DirectoryStream<Path> ds = Files.newDirectoryStream(META.resolve("changelogs"))) {
      for (Path p : ds) T.check("changelog name is a versionCode: " + p.getFileName(), p.getFileName().toString().matches("[0-9]+\\.txt"));
    }

    // 2. Gradle settings.
    T.check("dependenciesInfo block present", appCode.contains("dependenciesinfo"));
    T.check("includeInApk = false", Pattern.compile("includeinapk\\s*=?\\s*false").matcher(appCode).find());
    T.check("includeInBundle = false", Pattern.compile("includeinbundle\\s*=?\\s*false").matcher(appCode).find());
    T.eq("applicationId is com.victorious.bots", "com.victorious.bots", field(appCode, "applicationId"));
    T.eq("namespace is com.victorious.bots", "com.victorious.bots", field(appCode, "namespace"));
    T.eq("minSdk is 28", "28", field(appCode, "minSdk"));
    T.eq("targetSdk is 35", "35", field(appCode, "targetSdk"));
    T.eq("compileSdk is 35", "35", field(appCode, "compileSdk"));
    T.check("release build is not signed with the debug key", !Pattern.compile("release\\s*\\{[^}]*signingconfigs\\.debug").matcher(appCode).find());
    T.check("release signingConfig is null", Pattern.compile("release\\s*\\{[^}]*signingconfig\\s+null").matcher(appCode).find());

    String[] proprietary = {"com.google.android.gms", "play-services", "firebase", "crashlytics", "com.google.firebase", "ads-identifier", "play-services-ads", "analytics", "mlkit", "billingclient", "com.android.billingclient"};
    for (String g : new String[] {"app/build.gradle", "build.gradle", "settings.gradle"}) {
      String x = code(read(Paths.get(g)));
      for (String bad : proprietary) T.check(g + " has no proprietary dependency: " + bad, !x.contains(bad));
      T.check(g + " declares no implementation/api dependency", !Pattern.compile("(?m)^\\s*(implementation|api|compileonly|runtimeonly)\\b").matcher(x).find());
    }
    T.check("gradle.properties exists", Files.isRegularFile(Paths.get("gradle.properties")));
    String props = code(read(Paths.get("gradle.properties")));
    T.check("gradle.properties sets UTF-8", props.contains("-dfile.encoding=utf-8"));
    T.check("gradle.properties does not enable the build cache", !Pattern.compile("org\\.gradle\\.caching\\s*=\\s*true").matcher(props).find());

    // SDK script parity.
    String sdk = read(Paths.get("scripts/build-sdk.sh"));
    T.check("build-sdk.sh uses the same versionCode", sdk.contains("--version-code " + versionCode + " "));
    T.check("build-sdk.sh uses the same versionName", sdk.contains("--version-name " + versionName + " "));
    T.check("build-sdk.sh uses min SDK 28", sdk.contains("--min-sdk-version 28"));
    T.check("build-sdk.sh uses target SDK 35", sdk.contains("--target-sdk-version 35"));
    T.check("build-sdk.sh compiles Java 8 bytecode like compileOptions", sdk.contains("-source 8 -target 8") && appCode.contains("javaversion.version_1_8"));

    // 3. F-Droid recipe template.
    Path recipe = Paths.get("fdroid/com.victorious.bots.yml");
    T.check("fdroid/com.victorious.bots.yml exists", Files.isRegularFile(recipe));
    String y = read(recipe);
    T.eq("recipe license is MIT", "MIT", yaml(y, "License"));
    T.eq("recipe SourceCode is the VictorBots repo", "https://github.com/Victorious93/VictorBots", yaml(y, "SourceCode"));
    T.eq("recipe IssueTracker is the VictorBots issues page", "https://github.com/Victorious93/VictorBots/issues", yaml(y, "IssueTracker"));
    T.eq("recipe Repo is the VictorBots git URL", "https://github.com/Victorious93/VictorBots.git", yaml(y, "Repo"));
    T.eq("recipe AutoName is VictorBots", "VictorBots", yaml(y, "AutoName"));
    T.eq("recipe versionName matches app/build.gradle", versionName, yaml(y, "versionName"));
    T.eq("recipe versionCode matches app/build.gradle", versionCode, yaml(y, "versionCode"));
    T.eq("recipe CurrentVersionCode is not set ahead of a release", null, yaml(y, "CurrentVersionCode"));
    T.check("recipe builds with Gradle", Pattern.compile("(?m)^\\s+gradle:\\s*$").matcher(y).find() && Pattern.compile("(?m)^\\s+- yes\\s*$").matcher(y).find());
    T.check("recipe subdir is app", "app".equals(yaml(y, "subdir")));
    T.check("recipe lists no AntiFeatures", !y.contains("AntiFeatures:"));
    T.check("recipe explains optional user-configured HTTPS endpoint", y.contains("optional") && y.contains("HTTPS"));
    T.check("recipe says it is a template, not submitted", y.contains("NOT been submitted"));
    T.check("recipe commit is marked as a placeholder", y.contains("placeholder"));
    T.eq("recipe AutoUpdateMode stays off until a release tag", "None", yaml(y, "AutoUpdateMode"));
    T.eq("recipe UpdateCheckMode stays off until a release tag", "None", yaml(y, "UpdateCheckMode"));
    T.check("LICENSE is MIT", read(Paths.get("LICENSE")).startsWith("MIT License"));

    Path doc = Paths.get("docs/FDROID.md");
    T.check("docs/FDROID.md exists", Files.isRegularFile(doc));
    String d = read(doc);
    T.check("docs/FDROID.md says the app is not submitted to F-Droid", d.contains("not** submitted to F-Droid"));
    T.check("docs/FDROID.md does not claim a listing", !d.toLowerCase(Locale.ROOT).contains("now available on f-droid"));

    // 4. No release keystore or private secret tracked.
    List<String> files = tracked();
    T.check("git ls-files worked", files != null && !files.isEmpty());
    if (files != null) {
      List<String> bad = new ArrayList<>();
      for (String fp : files) {
        String low = fp.toLowerCase(Locale.ROOT);
        boolean key = low.endsWith(".jks") || low.endsWith(".keystore") || low.endsWith(".p12") || low.endsWith(".pfx") || low.endsWith(".pem") || low.endsWith(".pk8") || low.endsWith(".key");
        if (key && !fp.equals("signing/victorbots-debug.jks")) bad.add(fp);
        if (low.equals("local.properties") || low.endsWith("/local.properties") || low.endsWith("google-services.json") || low.contains("release.jks") || low.contains("release.keystore")) bad.add(fp);
      }
      T.eq("only the public development debug keystore is tracked", "[]", bad.toString());
      T.check("public development debug keystore is still tracked", files.contains("signing/victorbots-debug.jks"));
      List<String> secrets = new ArrayList<>();
      for (String fp : files) {
        if (fp.endsWith(".png") || fp.endsWith(".jpg") || fp.endsWith(".jar") || fp.endsWith(".jks")) continue;
        Path p = Paths.get(fp);
        if (!Files.isRegularFile(p) || Files.size(p) > 2_000_000) continue;
        String x = read(p);
        if (realPrivateKey(x)) secrets.add(fp);
      }
      T.eq("no private key blocks in tracked files", "[]", secrets.toString());
    }
    T.done();
  }
}
