import com.victorious.bots.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import javax.imageio.ImageIO;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Pack avatars: install (fetch, verify, store, fall back with a note, uninstall) and full publish
 * (avatar, routine templates, writing styles; round trip through the app validator and the
 * victorbots-packs CI validator, vendored in tests/pack-validator).
 */
public final class PackAvatarTest {
  static final String SHA = "0123456789abcdef0123456789abcdef01234567";
  static final Packs.Source SRC = Packs.parseRepo("Victorious93/victorbots-packs");

  static byte[] utf(String s) {
    return s.getBytes(StandardCharsets.UTF_8);
  }

  static byte[] png(int w, int h, boolean noise) throws Exception {
    BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
    Random r = new Random(7);
    for (int y = 0; y < h; y++)
      for (int x = 0; x < w; x++) img.setRGB(x, y, noise ? r.nextInt(0xFFFFFF) : 0x00E5FF);
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    ImageIO.write(img, "png", out);
    return out.toByteArray();
  }

  static String manifest(String file, String sha) {
    return "{\"schemaVersion\":1,\"id\":\"avatar-pack\",\"name\":\"Avatar pack\",\"description\":\"A pack with an avatar.\",\"version\":\"1.0.0\",\"author\":\"Tester\",\"license\":\"MIT\",\"minAppVersion\":\"0.2.0\","
        + "\"bots\":[{\"id\":\"one\",\"name\":\"Avatar One\",\"instructions\":\"Be helpful.\",\"symbol\":\"A\",\"avatar\":{\"file\":\"" + file + "\",\"sha256\":\"" + sha + "\"}},"
        + "{\"id\":\"two\",\"name\":\"Plain Two\",\"instructions\":\"Be plain.\"}]}";
  }

  static String index(String manifest, String file, String fileSha) {
    String d = Packs.sha256(manifest);
    return "{\"schemaVersion\":1,\"packs\":[{\"id\":\"avatar-pack\",\"name\":\"Avatar pack\",\"version\":\"1.0.0\",\"description\":\"A pack with an avatar.\",\"author\":\"Tester\",\"license\":\"MIT\",\"minAppVersion\":\"0.2.0\",\"path\":\"packs/avatar-pack/\",\"sha256\":\""
        + d + "\",\"files\":[{\"path\":\"pack.json\",\"sha256\":\"" + d + "\"},{\"path\":\"" + file + "\",\"sha256\":\"" + fileSha + "\"}]}]}";
  }

  static final class MemStore implements PackAvatar.Store, PackAvatar.Source {
    final Map<String, byte[]> saved = new LinkedHashMap<>();
    final List<String> deleted = new ArrayList<>();
    boolean failSave;
    byte[] source;

    public String save(long botId, byte[] png) throws Exception {
      if (failSave) throw new java.io.IOException("disk full");
      String name = "avatar-" + botId + ".png";
      saved.put(name, png);
      return name;
    }

    public void delete(String name) {
      deleted.add(name);
      saved.remove(name);
    }

    public byte[] pngFor(String storedName) {
      return source;
    }
  }

  /** Fetches the avatar pack with the given avatar bytes served. */
  static PackFetch.Review fetch(byte[] avatarBody, String avatarSha, int avatarStatus, String location, List<String> requested) throws Exception {
    String m = manifest("one.png", avatarSha);
    byte[] mb = utf(m);
    PackFetchTest.MapTransport t = new PackFetchTest.MapTransport()
        .put(Packs.rawUrl(SRC, SHA, "index.json"), 200, null, utf(index(m, "one.png", avatarBody == null ? avatarSha : Packs.sha256(avatarBody))))
        .put(Packs.rawUrl(SRC, SHA, "packs/avatar-pack/pack.json"), 200, null, mb)
        .put(Packs.rawUrl(SRC, SHA, "packs/avatar-pack/one.png"), avatarStatus, location, avatarBody);
    Packs.Errors ie = Packs.errors();
    Packs.Index idx = PackFetch.fetchIndex(t, SRC, SHA, ie);
    Packs.Errors fe = Packs.errors();
    PackFetch.Review r = PackFetch.fetchPack(t, SRC, SHA, "avatar-pack", idx, "0.2.0", fe);
    if (requested != null) requested.addAll(t.requested);
    T.check("avatar problems never fail the review: " + fe.errors, r != null && fe.ok());
    return r;
  }

  static PackInstall.Provenance prov(PackFetch.Review r) {
    return new PackInstall.Provenance(r.source, r.commit, r.sha256);
  }

  public static void main(String[] a) throws Exception {
    byte[] good = png(64, 64, false);
    String goodSha = Packs.sha256(good);

    // ---- install: good avatar
    PackFetch.Review ok = fetch(good, goodSha, 200, null, null);
    T.check("good avatar: no notes", ok.avatarNotes.isEmpty());
    T.check("good avatar: review exposes the verified image", ok.avatarFor(ok.pack.bots.get(0)) != null);
    T.check("good avatar: no image for a bot without one", ok.avatarFor(ok.pack.bots.get(1)) == null);
    T.check("review text says the digest was checked", ok.text().contains("digest checked"));
    Fakes.Env e = Fakes.env();
    MemStore store = new MemStore();
    PackInstall.Result r = PackInstall.apply(e.db, ok.manifest, prov(ok), "0.2.0", ok.files, store);
    T.eq("two bots installed", 2, r.botIds.size());
    T.check("no avatar notes", r.notes.isEmpty());
    JSONObject b1 = e.db.one("SELECT * FROM bots WHERE id=?", r.botIds.get(0));
    JSONObject b2 = e.db.one("SELECT * FROM bots WHERE id=?", r.botIds.get(1));
    T.eq("avatar stored under the bot id", "avatar-" + r.botIds.get(0) + ".png", b1.optString("image"));
    T.check("stored bytes are the verified PNG", Arrays.equals(good, store.saved.get(b1.optString("image"))));
    T.eq("bot without avatar has no image", "", b2.optString("image"));
    T.eq("symbol kept", "A", b1.optString("avatar"));
    T.eq("avatar bot ids reported", Collections.singletonList(r.botIds.get(0)), r.avatarBotIds);

    // workspace JSON export still excludes avatar images
    String backup = Backup.export(e.db).toString();
    T.check("backup has no avatar file name or bytes", !backup.contains("avatar-" + r.botIds.get(0) + ".png") && !backup.contains("\"image\""));

    // uninstall: an unmodified bot goes with its image; an edited bot keeps both
    Fakes.Env e2 = Fakes.env();
    MemStore s2 = new MemStore();
    PackInstall.Result r2 = PackInstall.apply(e2.db, ok.manifest, prov(ok), "0.2.0", ok.files, s2);
    String img2 = e2.db.one("SELECT image FROM bots WHERE id=?", r2.botIds.get(0)).optString("image");
    PackInstall.uninstall(e2.db, r2.installId, false, s2);
    T.eq("unmodified avatar bot deleted", 0L, e2.db.count("SELECT COUNT(*) n FROM bots WHERE id=?", r2.botIds.get(0)));
    T.check("its avatar file is deleted", s2.deleted.contains(img2) && !s2.saved.containsKey(img2));
    Fakes.Env e3 = Fakes.env();
    MemStore s3 = new MemStore();
    PackInstall.Result r3 = PackInstall.apply(e3.db, ok.manifest, prov(ok), "0.2.0", ok.files, s3);
    PackInstall.markModified(e3.db, r3.botIds.get(0));
    PackInstall.uninstall(e3.db, r3.installId, false, s3);
    T.eq("edited avatar bot kept", 1L, e3.db.count("SELECT COUNT(*) n FROM bots WHERE id=?", r3.botIds.get(0)));
    T.check("edited bot keeps its avatar file", s3.deleted.isEmpty() && s3.saved.size() == 1);
    T.eq("edited bot row still points at it", "avatar-" + r3.botIds.get(0) + ".png", e3.db.one("SELECT image FROM bots WHERE id=?", r3.botIds.get(0)).optString("image"));
    T.check("only app-owned names are ever deleted", !PackAvatar.isStoredName("../x.png") && !PackAvatar.isStoredName("a/avatar-1.png") && PackAvatar.isStoredName("avatar-12.png"));

    // old 4-argument apply (no files) still installs a pack that names an avatar
    Fakes.Env e4 = Fakes.env();
    PackInstall.Result r4 = PackInstall.apply(e4.db, ok.manifest, prov(ok), "0.2.0");
    T.eq("4-arg apply installs", 2, r4.botIds.size());
    T.eq("with a note and no image", 1, r4.notes.size());
    T.eq("no image set", "", e4.db.one("SELECT image FROM bots WHERE id=?", r4.botIds.get(0)).optString("image"));

    // a failing store never fails the install
    Fakes.Env e5 = Fakes.env();
    MemStore bad = new MemStore();
    bad.failSave = true;
    PackInstall.Result r5 = PackInstall.apply(e5.db, ok.manifest, prov(ok), "0.2.0", ok.files, bad);
    T.eq("install survives a store failure", 2, r5.botIds.size());
    T.check("note names the bot and says symbol", r5.notes.size() == 1 && r5.notes.get(0).contains("Avatar One") && r5.notes.get(0).contains("symbol"));

    // ---- install: failures fall back with a note
    // digest mismatch: manifest names one digest, the file has other bytes
    byte[] other = png(32, 32, false);
    PackFetch.Review mismatch = fetch(other, goodSha, 200, null, null);
    T.check("digest mismatch: note", mismatch.avatarNotes.size() >= 1 && join(mismatch.avatarNotes).contains("SHA-256"));
    T.check("digest mismatch: image not offered", mismatch.avatarFor(mismatch.pack.bots.get(0)) == null);
    T.check("digest mismatch: review text says it is not used", mismatch.text().contains("not used") && mismatch.text().contains("Note:"));
    Fakes.Env em = Fakes.env();
    MemStore sm = new MemStore();
    PackInstall.Result rm = PackInstall.apply(em.db, mismatch.manifest, prov(mismatch), "0.2.0", mismatch.files, sm);
    T.eq("digest mismatch: install still succeeds", 2, rm.botIds.size());
    T.check("digest mismatch: nothing stored, symbol kept", sm.saved.isEmpty() && em.db.one("SELECT image FROM bots WHERE id=?", rm.botIds.get(0)).optString("image").isEmpty());
    T.check("digest mismatch: note on result", rm.notes.size() == 1 && rm.notes.get(0).contains("SHA-256"));
    // a hostile caller handing apply() mismatching bytes directly is also refused for the avatar only
    Map<String, byte[]> swapped = new LinkedHashMap<>();
    swapped.put("one.png", other);
    Fakes.Env ex = Fakes.env();
    MemStore sx = new MemStore();
    PackInstall.Result rx = PackInstall.apply(ex.db, ok.manifest, prov(ok), "0.2.0", swapped, sx);
    T.check("apply re-verifies the digest itself", rx.avatarBotIds.isEmpty() && sx.saved.isEmpty() && rx.notes.size() == 1);

    // oversized: more than 256 KB. The transport hands back a big body; the fetch bound refuses it.
    byte[] big = png(420, 420, true);
    T.check("test image really is over 256 KB", big.length > Packs.MAX_AVATAR_BYTES);
    PackFetch.Review oversized = fetch(big, Packs.sha256(big), 200, null, null);
    T.check("oversized: note", join(oversized.avatarNotes).contains("size limit") || join(oversized.avatarNotes).contains("256 KB"));
    T.check("oversized: no image", oversized.avatarFor(oversized.pack.bots.get(0)) == null);
    Fakes.Env eo = Fakes.env();
    MemStore so = new MemStore();
    T.check("oversized: install succeeds", PackInstall.apply(eo.db, oversized.manifest, prov(oversized), "0.2.0", oversized.files, so).botIds.size() == 2 && so.saved.isEmpty());
    T.check("apply itself refuses oversized bytes", PackAvatar.problem(new PackFetch_Avatar().of(Packs.sha256(big)), big) != null);

    // not a PNG (JPEG magic, and plain text)
    byte[] jpeg = new byte[200];
    jpeg[0] = (byte) 0xFF;
    jpeg[1] = (byte) 0xD8;
    PackFetch.Review notPng = fetch(jpeg, Packs.sha256(jpeg), 200, null, null);
    T.check("non-PNG: note says PNG", join(notPng.avatarNotes).contains("PNG"));
    T.check("non-PNG: no image", notPng.avatarFor(notPng.pack.bots.get(0)) == null);
    byte[] text = utf("this is not an image at all, just some text padding to pass the length check");
    PackFetch.Review notPng2 = fetch(text, Packs.sha256(text), 200, null, null);
    T.check("text file as avatar: refused with note", notPng2.avatarFor(notPng2.pack.bots.get(0)) == null && !notPng2.avatarNotes.isEmpty());
    // a PNG signature with a truncated header
    byte[] trunc = Arrays.copyOf(good, 20);
    T.check("truncated PNG header refused", PackAvatar.problemRaw(trunc) != null);

    // dimensions
    byte[] wide = png(600, 100, false);
    PackFetch.Review tooWide = fetch(wide, Packs.sha256(wide), 200, null, null);
    T.check("over 512 px: note", join(tooWide.avatarNotes).contains("512"));
    T.check("over 512 px: no image", tooWide.avatarFor(tooWide.pack.bots.get(0)) == null);

    // redirect off-host: the avatar URL redirects to another host. It is never requested.
    List<String> requested = new ArrayList<>();
    PackFetch.Review redirected = fetch(null, goodSha, 302, "https://evil.example.com/one.png", requested);
    T.check("off-host redirect: note", !redirected.avatarNotes.isEmpty() && join(redirected.avatarNotes).contains("could not be fetched"));
    T.check("off-host redirect: the other host is never contacted", requested.stream().noneMatch(u -> u.contains("evil.example.com")));
    T.check("off-host redirect: pack still reviewable, no image", redirected.pack.bots.size() == 2 && redirected.avatarFor(redirected.pack.bots.get(0)) == null);
    List<String> req2 = new ArrayList<>();
    PackFetch.Review http = fetch(null, goodSha, 301, "http://raw.githubusercontent.com/x.png", req2);
    T.check("redirect to plain http refused", !http.avatarNotes.isEmpty() && req2.stream().noneMatch(u -> u.startsWith("http://")));
    PackFetch.Review missing = fetch(null, goodSha, 404, null, null);
    T.check("missing avatar file: note", !missing.avatarNotes.isEmpty());
    T.check("pack.json problems are still hard errors", hardErrorStillHard());

    // ---- publish
    publishTests(good);
    T.done();
  }

  static final class PackFetch_Avatar {
    Packs.Avatar of(String sha) throws Exception {
      JSONObject m = new JSONObject(manifest("one.png", sha));
      Packs.Errors err = Packs.errors();
      return Packs.parseManifest(m.toString(), err).bots.get(0).avatar;
    }
  }

  static boolean hardErrorStillHard() throws Exception {
    String m = manifest("one.png", Packs.sha256(new byte[] {1}));
    byte[] mb = utf(m + " ");
    PackFetchTest.MapTransport t = new PackFetchTest.MapTransport()
        .put(Packs.rawUrl(SRC, SHA, "packs/avatar-pack/pack.json"), 200, null, mb);
    Packs.Errors fe = Packs.errors();
    PackFetch.Review r = PackFetch.fetchPack(t, SRC, SHA, "avatar-pack", null, "0.2.0", fe);
    // no index: avatar missing is a note, but a wrong pack id is still an error
    PackFetch.Review wrong = null;
    Packs.Errors fe2 = Packs.errors();
    try {
      wrong = PackFetch.fetchPack(new PackFetchTest.MapTransport().put(Packs.rawUrl(SRC, SHA, "packs/other-pack/pack.json"), 200, null, mb), SRC, SHA, "other-pack", null, "0.2.0", fe2);
    } catch (Exception ignored) {
    }
    return r != null && wrong == null && !fe2.ok();
  }

  static String join(List<String> l) {
    return String.join(" | ", l);
  }

  // ------------------------------------------------------------------ publish

  static String find(String hay, String needle) {
    return hay.contains(needle) ? needle : null;
  }

  static void publishTests(byte[] good) throws Exception {
    Fakes.Env e = Fakes.env();
    long bot = e.db.insert("INSERT INTO bots(name,description,instructions,avatar,uid,image) VALUES('Pub Bot','A bot','Be useful.','P','pub-uid','avatar-1.png')");
    long other = e.db.insert("INSERT INTO bots(name,description,instructions,avatar,uid) VALUES('Other Bot','x','Other.','O','other-uid')");
    MemStore images = new MemStore();
    images.source = good;
    PackLineage.Meta meta = new PackLineage.Meta("pub-pack", "Pub pack", "A published pack.", "1.0.0", "Tester", "MIT");
    List<Long> ids = Collections.singletonList(bot);

    // routines: an enabled daily PHONE, a weekly PHONE, a PC one, a tool one, an interval one, one on another bot
    long daily = Routines.create(e.db, "Morning brief", bot, "PHONE", 0, "Write a short brief.", "", "{}", "Europe/Paris", "{\"type\":\"daily\",\"time\":\"08:30\",\"tz\":\"x\",\"secret\":\"y\"}", "queue", "run_once");
    e.db.update("UPDATE routines SET enabled=1,next_run=12345,remote_id='remote-9' WHERE id=?", daily);
    long weekly = Routines.create(e.db, "Weekly look", bot, "PHONE", 0, "Weekly summary.", "", "{\"token\":\"abc\"}", "UTC", "{\"type\":\"weekly\",\"days\":[0,2],\"time\":\"09:00\"}", "skip", "skip");
    long pc = Routines.create(e.db, "PC thing", bot, "PC", 0, "On the PC.", "", "{\"workspace\":\"w1\"}", "UTC", "{\"type\":\"daily\",\"time\":\"01:00\"}", "skip", "skip");
    long tool = Routines.create(e.db, "Tool thing", bot, "PHONE", 0, "Uses a tool.", "list_apps", "{}", "UTC", "{\"type\":\"daily\",\"time\":\"02:00\"}", "skip", "skip");
    long interval = Routines.create(e.db, "Every 30", bot, "PHONE", 0, "Often.", "", "{}", "UTC", "{\"type\":\"interval\",\"minutes\":30}", "skip", "skip");
    long foreign = Routines.create(e.db, "Foreign", other, "PHONE", 0, "Not mine.", "", "{}", "UTC", "{\"type\":\"daily\",\"time\":\"03:00\"}", "skip", "skip");

    // styles: one global attached to the bot, one contact-scoped, one attached to another bot
    StyleProfiles sp = new StyleProfiles(e.db);
    long gs = sp.create("Friendly tone", "global", new ArrayList<String>(), "pub-uid");
    sp.addExample(gs, "Happy to help with that.", "manual");
    sp.addExample(gs, "No worries at all, take your time.", "manual");
    e.db.insert("INSERT INTO style_examples(profile,text,source,created) VALUES(?,?,?,?)", gs, "See https://example.com now", "manual", 1L);
    e.db.insert("INSERT INTO style_examples(profile,text,source,created) VALUES(?,?,?,?)", gs, "Call me on 5551234567", "manual", 1L);
    long cs = sp.create("Mum style", "contact", new ArrayList<>(Arrays.asList("mum")), "pub-uid");
    long fs = sp.create("Foreign style", "global", new ArrayList<String>(), "other-uid");

    // candidates
    PackLineage.Candidates c = PackLineage.candidates(e.db, bot, images);
    T.check("avatar candidate when the image fits", c.hasAvatar && c.avatarProblem == null);
    Map<Long, PackLineage.Candidate> rc = new LinkedHashMap<>();
    for (PackLineage.Candidate x : c.routines) rc.put(x.id, x);
    T.check("daily and weekly phone routines can be exported", rc.get(daily).exportable() && rc.get(weekly).exportable());
    T.check("PC, tool and interval routines cannot", !rc.get(pc).exportable() && !rc.get(tool).exportable() && !rc.get(interval).exportable());
    T.check("another bot's routine is not offered", !rc.containsKey(foreign));
    Map<Long, PackLineage.Candidate> sc = new LinkedHashMap<>();
    for (PackLineage.Candidate x : c.styles) sc.put(x.id, x);
    T.check("global style attached to the bot is offered", sc.get(gs) != null && sc.get(gs).exportable());
    T.check("contact style is offered but cannot be exported", sc.get(cs) != null && !sc.get(cs).exportable());
    T.check("another bot's style is not offered", !sc.containsKey(fs));

    // routine export is off by default: nothing extra without ticking
    PackLineage.Bundle none = PackLineage.exportBundle(e.db, ids, meta, PackLineage.Options.none(), images);
    JSONObject nj = new JSONObject(none.packJson);
    T.check("by default no routine templates", !nj.has("routineTemplates"));
    T.check("by default no writing styles", !nj.has("styleProfiles"));
    T.check("by default no avatar", none.files.isEmpty() && !nj.getJSONArray("bots").getJSONObject(0).has("avatar"));
    T.eq("export() equals the no-options bundle", none.packJson, PackLineage.export(e.db, ids, meta));

    // full export
    Set<Long> rids = new LinkedHashSet<>(Arrays.asList(daily, weekly, pc, tool, interval, foreign));
    Set<Long> sids = new LinkedHashSet<>(Arrays.asList(gs, cs, fs));
    PackLineage.Bundle full = PackLineage.exportBundle(e.db, ids, meta, new PackLineage.Options(true, rids, sids), images);
    JSONObject fj = new JSONObject(full.packJson);
    JSONObject av = fj.getJSONArray("bots").getJSONObject(0).getJSONObject("avatar");
    T.eq("avatar file name", "pub-bot.png", av.getString("file"));
    T.eq("avatar digest", Packs.sha256(good), av.getString("sha256"));
    T.check("avatar bytes bundled", Arrays.equals(good, full.files.get("pub-bot.png")));
    JSONArray rt = fj.getJSONArray("routineTemplates");
    T.eq("only exportable routines of this bot", 2, rt.length());
    Set<String> allowedKeys = new HashSet<>(Arrays.asList("id", "title", "blurb", "target", "instruction", "schedule"));
    for (int i = 0; i < rt.length(); i++) {
      JSONObject t = rt.getJSONObject(i);
      T.check("template keys are exactly the format's", allowedKeys.equals(keys(t)));
      T.eq("template target PHONE", "PHONE", t.getString("target"));
      T.check("template schedule has only type, time, days", new HashSet<>(Arrays.asList("type", "time", "days")).containsAll(keys(t.getJSONObject("schedule"))));
    }
    T.eq("daily time kept", "08:30", rt.getJSONObject(0).getJSONObject("schedule").getString("time"));
    T.check("weekly days kept", rt.getJSONObject(1).getJSONObject("schedule").getJSONArray("days").toString().equals("[0,2]"));
    for (String bad : new String[] {"enabled", "next_run", "remote", "Europe/Paris", "\"tz\"", "secret", "token", "list_apps", "queue", "run_once", "12345", "\"args\"", "\"tool\""})
      T.check("export carries no " + bad, !full.packJson.contains(bad));
    JSONArray st = fj.getJSONArray("styleProfiles");
    T.eq("only the global style of this bot", 1, st.length());
    T.eq("style scope", "global", st.getJSONObject(0).getString("scope"));
    JSONArray ex = st.getJSONObject(0).getJSONArray("examples");
    T.eq("only acceptable examples", 2, ex.length());
    T.check("no contacts in the pack", !full.packJson.contains("mum") && !full.packJson.contains("Mum style"));
    String notes = join(full.notes);
    T.check("notes explain left-out routines", notes.contains("PC thing") && notes.contains("Tool thing") && notes.contains("Every 30"));
    T.check("notes explain the foreign routine and styles", notes.contains("does not belong") && notes.contains("Mum style"));
    T.check("notes mention dropped examples", notes.contains("2 examples"));

    // the app validator accepts it (manifest + index entry + files)
    String entry = PackLineage.indexEntry(full.packJson, full.files);
    T.check("index entry lists the avatar with its digest", entry.contains("pub-bot.png") && entry.contains(Packs.sha256(good)));
    Packs.Errors pe = Packs.errors();
    Packs.Pack parsed = Packs.parseManifest(full.packJson, pe);
    T.check("app validator accepts the manifest: " + pe.errors, parsed != null && pe.ok());
    T.eq("two templates parsed", 2, parsed.routineTemplates.size());
    // the installed routines from the exported pack start off
    Fakes.Env inst = Fakes.env();
    PackInstall.Result ir = PackInstall.apply(inst.db, full.packJson, new PackInstall.Provenance(SRC, SHA, Packs.sha256(full.packJson)), "0.2.0", full.files, new MemStore());
    long rid = PackInstall.applyTemplate(inst.db, ir.installId, parsed.routineTemplates.get(0).id, ir.botIds.get(0), "UTC");
    T.eq("a routine made from the exported template is off", 0L, inst.db.one("SELECT enabled FROM routines WHERE id=?", rid).optLong("enabled"));

    // refuse a secret in a routine instruction, and an executable link in a style
    long leak = Routines.create(e.db, "Leaky", bot, "PHONE", 0, "Use key sk-abcdefghijklmnopqrstuvwx for it.", "", "{}", "UTC", "{\"type\":\"daily\",\"time\":\"04:00\"}", "skip", "skip");
    T.throwsIae("a key in a routine instruction is refused", () -> PackLineage.exportBundle(e.db, ids, meta, new PackLineage.Options(false, new LinkedHashSet<>(Arrays.asList(leak)), null), images));

    // avatar that cannot be shrunk to the limits is left out with a note, symbol kept
    images.source = png(600, 600, false);
    PackLineage.Bundle noAv = PackLineage.exportBundle(e.db, ids, meta, new PackLineage.Options(true, null, null), images);
    T.check("oversized avatar left out", noAv.files.isEmpty() && !new JSONObject(noAv.packJson).getJSONArray("bots").getJSONObject(0).has("avatar"));
    T.check("with a note", join(noAv.notes).contains("left out"));
    images.source = utf("not a png");
    T.check("non-PNG avatar left out", PackLineage.exportBundle(e.db, ids, meta, new PackLineage.Options(true, null, null), images).files.isEmpty());
    images.source = Arrays.copyOf(good, good.length);
    PackLineage.Candidates c2 = PackLineage.candidates(e.db, bot, new MemStore());
    T.check("no avatar source: candidate has a problem", c2.hasAvatar && c2.avatarProblem != null);

    // round trip against the CI validator from victorbots-packs
    Path root = Files.createTempDirectory("vbpack");
    Path dir = Files.createDirectories(root.resolve("packs").resolve("pub-pack"));
    Files.write(dir.resolve("pack.json"), utf(full.packJson));
    Files.write(dir.resolve("pub-bot.png"), full.files.get("pub-bot.png"));
    Files.write(root.resolve("index.json"), utf("{\"schemaVersion\":1,\"packs\":[" + entry + "]}"));
    runValidator("exported pack with avatar, routines and styles", root, true);
    // and the same pack with a tampered avatar is rejected by it (the validator is really in the loop)
    Files.write(dir.resolve("pub-bot.png"), png(8, 8, false));
    runValidator("tampered avatar is rejected", root, false);
    // bots-only export validates too
    Path root2 = Files.createTempDirectory("vbpack2");
    Files.createDirectories(root2.resolve("packs").resolve("pub-pack"));
    Files.write(root2.resolve("packs").resolve("pub-pack").resolve("pack.json"), utf(none.packJson));
    Files.write(root2.resolve("index.json"), utf("{\"schemaVersion\":1,\"packs\":[" + PackLineage.indexEntry(none.packJson) + "]}"));
    runValidator("bots-only export", root2, true);

    // source scans: avatar code stays pure, no token, no network
    String src = new String(Files.readAllBytes(Paths.get("app/src/main/java/com/victorious/bots/PackAvatar.java")), StandardCharsets.UTF_8);
    T.check("PackAvatar is pure Java", !src.contains("import android.") && !src.contains("openConnection"));
    String ui = new String(Files.readAllBytes(Paths.get("app/src/main/java/com/victorious/bots/PackScreens.java")), StandardCharsets.UTF_8);
    T.check("publish form has checkboxes, unchecked by default", ui.contains("CheckBox") && ui.contains("cb.setChecked(false)"));
    T.check("publish screen lists what is included", ui.contains("INCLUDED") && ui.contains("routine template"));
    T.check("review screen shows avatars before Install", ui.indexOf("AVATARS (checked") > 0 && ui.indexOf("AVATARS (checked") < ui.indexOf("ui.button(\"Install\""));
  }

  static Set<String> keys(JSONObject o) {
    Set<String> s = new HashSet<>();
    Iterator<String> it = o.keys();
    while (it.hasNext()) s.add(it.next());
    return s;
  }

  static void runValidator(String what, Path root, boolean expectOk) throws Exception {
    Process p;
    try {
      p = new ProcessBuilder("python3", "tests/pack-validator/validate.py", root.toString()).redirectErrorStream(true).start();
    } catch (java.io.IOException e) {
      System.out.println("SKIP CI validator (python3 not found): " + what);
      return;
    }
    String out = new String(readAll(p.getInputStream()), StandardCharsets.UTF_8);
    int rc = p.waitFor();
    if (rc != 0 == expectOk) System.out.println(out);
    T.check("CI validator " + (expectOk ? "accepts" : "rejects") + ": " + what, (rc == 0) == expectOk);
  }

  static byte[] readAll(java.io.InputStream in) throws Exception {
    ByteArrayOutputStream o = new ByteArrayOutputStream();
    byte[] b = new byte[4096];
    int n;
    while ((n = in.read(b)) != -1) o.write(b, 0, n);
    return o.toByteArray();
  }
}
