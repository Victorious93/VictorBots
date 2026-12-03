import com.victorious.bots.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Publishing several bots (1 to 8) as one pack: selection limits, per-bot avatar ticks, routines
 * and styles only for the chosen bots, and a round trip through the app validator (inside
 * exportBundle) and the victorbots-packs CI validator vendored in tests/pack-validator.
 */
public final class PackMultiPublishTest {
  /** Stored image name to PNG bytes. */
  static final class Images implements PackAvatar.Source {
    final Map<String, byte[]> m = new HashMap<>();

    public byte[] pngFor(String stored) {
      return m.get(stored);
    }
  }

  static byte[] utf(String s) {
    return s.getBytes(StandardCharsets.UTF_8);
  }

  static int n;

  static long bot(Fakes.Env e, String name, String image) {
    return e.db.insert("INSERT INTO bots(name,description,instructions,avatar,uid,image) VALUES(?,?,?,?,?,?)", name, "About " + name, "Be " + name + ".", "B", "uid-" + name + "-" + (++n), image);
  }

  public static void main(String[] a) throws Exception {
    Fakes.Env e = Fakes.env();
    Images images = new Images();
    byte[] pa = PackAvatarTest.png(64, 64, false), pc = PackAvatarTest.png(32, 48, false);
    long b1 = bot(e, "Alpha Bot", "avatar-1.png");
    long b2 = bot(e, "Beta Bot", "");
    long b3 = bot(e, "Gamma Bot", "avatar-3.png");
    images.m.put("avatar-1.png", pa);
    images.m.put("avatar-3.png", pc);
    PackLineage.Meta meta = new PackLineage.Meta("trio-pack", "Trio pack", "Three bots.", "1.0.0", "Tester", "MIT");
    List<Long> ids = Arrays.asList(b1, b2, b3);

    // selection limits
    T.eq("one bot is a valid selection", 1, PackLineage.checkSelection(e.db, Arrays.asList(b1)).size());
    T.throwsIae("no bots refused", () -> PackLineage.checkSelection(e.db, new ArrayList<Long>()));
    T.throwsIae("null selection refused", () -> PackLineage.checkSelection(e.db, null));
    T.throwsIae("a deleted bot refused", () -> PackLineage.checkSelection(e.db, Arrays.asList(b1, 9999L)));
    List<Long> eight = new ArrayList<>(ids), nine;
    for (int i = 4; i <= 8; i++) eight.add(bot(e, "Extra " + i, ""));
    nine = new ArrayList<>(eight);
    nine.add(bot(e, "Ninth Bot", ""));
    T.eq("eight is allowed", 8, PackLineage.checkSelection(e.db, eight).size());
    T.eq("nine selected", 9, nine.size());
    T.throwsIae("nine refused", () -> PackLineage.checkSelection(e.db, nine));
    T.throwsIae("nine refused by export too", () -> PackLineage.exportBundle(e.db, nine, meta, PackLineage.Options.none(), images));
    T.throwsIae("nothing exported for no bots", () -> PackLineage.exportBundle(e.db, new ArrayList<Long>(), meta, PackLineage.Options.none(), images));

    // suggested details for several bots
    PackLineage.Meta sm = PackLineage.suggestMeta(e.db, ids);
    T.eq("several bots suggest a generic pack id", "my-bot-pack", sm.id);
    T.eq("single bot still suggests its own id", "alpha-bot", PackLineage.suggestMeta(e.db, Arrays.asList(b1)).id);

    // routines on bots 2 and 3; one on a bot that is not chosen
    long r2 = Routines.create(e.db, "Beta daily", b2, "PHONE", 0, "Do beta.", "", "{}", "UTC", "{\"type\":\"daily\",\"time\":\"07:00\"}", "skip", "skip");
    long r3 = Routines.create(e.db, "Gamma weekly", b3, "PHONE", 0, "Do gamma.", "", "{}", "UTC", "{\"type\":\"weekly\",\"days\":[1],\"time\":\"09:00\"}", "skip", "skip");
    long rx = Routines.create(e.db, "Not chosen", eight.get(5), "PHONE", 0, "Skip me.", "", "{}", "UTC", "{\"type\":\"daily\",\"time\":\"05:00\"}", "skip", "skip");
    StyleProfiles sp = new StyleProfiles(e.db);
    long s1 = sp.create("Alpha voice", "global", new ArrayList<String>(), "uid-Alpha Bot-1");
    sp.addExample(s1, "Glad to help out.", "manual");

    // per-bot avatars: only Alpha ticked, Gamma not
    Set<Long> av1 = new LinkedHashSet<>(Arrays.asList(b1));
    PackLineage.Bundle one = PackLineage.exportBundle(e.db, ids, meta,
        PackLineage.Options.perBot(av1, new LinkedHashSet<>(Arrays.asList(r2, r3, rx)), new LinkedHashSet<>(Arrays.asList(s1))), images);
    JSONObject oj = new JSONObject(one.packJson);
    JSONArray bots = oj.getJSONArray("bots");
    T.eq("three bots in the pack", 3, bots.length());
    T.check("Alpha has its avatar", bots.getJSONObject(0).has("avatar"));
    T.check("Beta has none (no image)", !bots.getJSONObject(1).has("avatar"));
    T.check("Gamma not ticked, so no avatar", !bots.getJSONObject(2).has("avatar"));
    T.eq("only the ticked avatar is a file", new HashSet<>(Arrays.asList("alpha-bot.png")), one.files.keySet());
    T.eq("two routines of chosen bots only", 2, oj.getJSONArray("routineTemplates").length());
    T.check("note for the routine of an unchosen bot", String.join("|", one.notes).contains("does not belong"));
    T.eq("style kept", 1, oj.getJSONArray("styleProfiles").length());

    // both avatars
    PackLineage.Bundle two = PackLineage.exportBundle(e.db, ids, meta, PackLineage.Options.perBot(new LinkedHashSet<>(Arrays.asList(b1, b3)), null, null), images);
    T.eq("two avatar files", new HashSet<>(Arrays.asList("alpha-bot.png", "gamma-bot.png")), two.files.keySet());
    T.eq("avatar digests match", Packs.sha256(pc), new JSONObject(two.packJson).getJSONArray("bots").getJSONObject(2).getJSONObject("avatar").getString("sha256"));
    T.check("no routines unless ticked", !new JSONObject(two.packJson).has("routineTemplates"));
    // the old all-avatars flag still means every bot
    PackLineage.Bundle all = PackLineage.exportBundle(e.db, ids, meta, new PackLineage.Options(true, null, null), images);
    T.eq("avatars flag covers every chosen bot with an image", 2, all.files.size());
    // none ticked
    T.check("nothing ticked: no files", PackLineage.exportBundle(e.db, ids, meta, PackLineage.Options.perBot(null, null, null), images).files.isEmpty());

    // two chosen bots with the same name are refused with a clear message
    long d1 = bot(e, "Twin", ""), d2 = bot(e, "Twin", "");
    try {
      PackLineage.checkSelection(e.db, Arrays.asList(d1, d2));
      T.check("same-name bots refused", false);
    } catch (IllegalArgumentException ex) {
      T.check("same-name bots refused with a rename hint", ex.getMessage().contains("Rename one"));
    }

    // eight bots with avatars on a few, validated end to end
    long[] extra = new long[5];
    for (int i = 0; i < 5; i++) {
      extra[i] = bot(e, "Img " + i, "avatar-" + (100 + i) + ".png");
      images.m.put("avatar-" + (100 + i) + ".png", PackAvatarTest.png(40 + i, 40, false));
    }
    List<Long> full8 = new ArrayList<>(Arrays.asList(b1, b2, b3));
    for (long x : extra) full8.add(x);
    PackLineage.Bundle big = PackLineage.exportBundle(e.db, full8, meta,
        PackLineage.Options.perBot(new LinkedHashSet<>(Arrays.asList(b1, b3, extra[0], extra[1], extra[2], extra[3], extra[4])), new LinkedHashSet<>(Arrays.asList(r2, r3)), null), images);
    T.eq("eight bots exported", 8, new JSONObject(big.packJson).getJSONArray("bots").length());
    T.eq("seven avatar files", 7, big.files.size());
    PackAvatarTest.runValidator("eight-bot pack with seven avatars", repo(big), true);
    PackAvatarTest.runValidator("three-bot pack with per-bot avatars", repo(one), true);
    // tamper: swap a second avatar's bytes; the CI validator must notice
    Path tamper = repo(two);
    Files.write(tamper.resolve("packs").resolve("trio-pack").resolve("gamma-bot.png"), PackAvatarTest.png(8, 8, false));
    PackAvatarTest.runValidator("tampered second avatar is rejected", tamper, false);

    // the UI offers the choice and checks the limit
    String ui = new String(Files.readAllBytes(Paths.get("app/src/main/java/com/victorious/bots/PackScreens.java")), StandardCharsets.UTF_8);
    T.check("publish asks which bots first", ui.contains("publishPick(") && ui.contains("Choose bots to publish") && ui.contains("PackLineage.checkSelection"));
    T.check("per-bot extras in the form", ui.contains("ALSO INCLUDE FOR") && ui.contains("PackLineage.Options.perBot"));
    T.check("checkboxes start unticked", ui.contains("cb.setChecked(false)"));
    T.check("publish still sends nothing", !ui.contains("openConnection") && !ui.contains("HttpURLConnection"));
    T.done();
  }

  /** Writes the bundle as a store checkout (packs/<id>/ and index.json) for the CI validator. */
  static Path repo(PackLineage.Bundle b) throws Exception {
    Path root = Files.createTempDirectory("vbmulti");
    String id = new JSONObject(b.packJson).getString("id");
    Path dir = Files.createDirectories(root.resolve("packs").resolve(id));
    Files.write(dir.resolve("pack.json"), utf(b.packJson));
    for (Map.Entry<String, byte[]> f : b.files.entrySet()) Files.write(dir.resolve(f.getKey()), f.getValue());
    Files.write(root.resolve("index.json"), utf("{\"schemaVersion\":1,\"packs\":[" + PackLineage.indexEntry(b.packJson, b.files) + "]}"));
    return root;
  }
}
