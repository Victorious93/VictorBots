import java.io.ByteArrayInputStream;
import java.nio.file.*;
import java.util.*;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.*;

/**
 * Pins the app's inbound surface and permissions in {@code AndroidManifest.xml} (AGENTS.md: "Do not add an exported component or an
 * inbound service to VictorBots", no broad storage permissions, no privileged-execution permissions). Adding an exported component or a
 * permission must be a deliberate change to this test. Source scan only: it parses the manifest, it does not build the app.
 */
public final class ManifestSurfaceTest {
  static final String NS = "http://schemas.android.com/apk/res/android";

  static Document parse(String xml) throws Exception {
    DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
    f.setNamespaceAware(true);
    return f.newDocumentBuilder().parse(new ByteArrayInputStream(xml.getBytes("UTF-8")));
  }

  static String attr(Element e, String name) {
    return e.hasAttributeNS(NS, name) ? e.getAttributeNS(NS, name) : null;
  }

  /** Requested permissions, sorted. */
  static List<String> permissions(Document d) {
    List<String> out = new ArrayList<>();
    NodeList l = d.getElementsByTagName("uses-permission");
    for (int i = 0; i < l.getLength(); i++) out.add(attr((Element) l.item(i), "name"));
    Collections.sort(out);
    return out;
  }

  /** Every activity, service, receiver and provider: "tag name exported=<value> permission=<value>". Sorted. */
  static List<String> components(Document d) {
    List<String> out = new ArrayList<>();
    for (String tag : new String[] {"activity", "activity-alias", "service", "receiver", "provider"}) {
      NodeList l = d.getElementsByTagName(tag);
      for (int i = 0; i < l.getLength(); i++) {
        Element e = (Element) l.item(i);
        out.add(tag + " " + attr(e, "name") + " exported=" + attr(e, "exported") + " permission=" + attr(e, "permission"));
      }
    }
    Collections.sort(out);
    return out;
  }

  static List<String> exported(Document d) {
    List<String> out = new ArrayList<>();
    for (String c : components(d)) if (c.contains(" exported=true ")) out.add(c);
    return out;
  }

  public static void main(String[] a) throws Exception {
    String xml = new String(Files.readAllBytes(Paths.get("app/src/main/AndroidManifest.xml")), "UTF-8");
    Document d = parse(xml);

    T.eq("the requested permissions are exactly these three", "[android.permission.INTERNET, android.permission.POST_NOTIFICATIONS, android.permission.RECEIVE_BOOT_COMPLETED]", permissions(d).toString());
    for (String p : permissions(d)) {
      String u = p.toUpperCase(Locale.ROOT);
      T.check("no storage, SMS, call, contacts, accessibility, overlay, package-list or privileged permission: " + p,
          !(u.contains("STORAGE") || u.contains("SMS") || u.contains("CALL") || u.contains("CONTACTS") || u.contains("ACCESSIBILITY")
              || u.contains("SYSTEM_ALERT_WINDOW") || u.contains("QUERY_ALL_PACKAGES") || u.contains("SHIZUKU") || u.contains("ROOT")
              || u.contains("WRITE_SECURE_SETTINGS") || u.contains("MANAGE_") || u.contains("INSTALL_PACKAGES") || u.contains("EXACT_ALARM")
              || u.contains("FOREGROUND_SERVICE")));
    }

    T.eq("exactly these three components are exported",
        "[activity .MainActivity exported=true permission=null, activity .ShareActivity exported=true permission=null, service .QuickAskTile exported=true permission=android.permission.BIND_QUICK_SETTINGS_TILE]",
        exported(d).toString());
    for (String c : components(d)) T.check("exported is declared explicitly (required on Android 12+): " + c, !c.contains("exported=null"));
    // One provider only: the job file share point, not exported (it opens a file only through a one-time read grant).
    T.eq("the only content provider is the job file share point, not exported", 1L, components(d).stream().filter(c -> c.startsWith("provider ")).count());
    T.check("that provider is ArtifactFileProvider and not exported", components(d).stream().filter(c -> c.startsWith("provider ")).allMatch(c -> c.startsWith("provider .ArtifactFileProvider exported=false")));
    T.check("no activity-alias", !components(d).toString().contains("activity-alias "));
    T.check("the only exported service holds the Quick Settings bind permission", exported(d).stream().filter(c -> c.startsWith("service ")).allMatch(c -> c.endsWith("permission=android.permission.BIND_QUICK_SETTINGS_TILE")));

    Element app = (Element) d.getElementsByTagName("application").item(0);
    T.eq("Android backup is off", "false", attr(app, "allowBackup"));
    T.eq("cleartext traffic is refused", "false", attr(app, "usesCleartextTraffic"));

    // ShareActivity accepts plain text only.
    NodeList acts = d.getElementsByTagName("activity");
    for (int i = 0; i < acts.getLength(); i++) {
      Element e = (Element) acts.item(i);
      if (!".ShareActivity".equals(attr(e, "name"))) continue;
      NodeList data = e.getElementsByTagName("data");
      T.check("ShareActivity declares data filters", data.getLength() > 0);
      for (int j = 0; j < data.getLength(); j++) T.eq("ShareActivity takes plain text only", "text/plain", attr((Element) data.item(j), "mimeType"));
    }

    // The scanner itself: a synthetic manifest with a new exported service, a provider and a storage permission is caught.
    Document bad = parse("<manifest xmlns:android=\"" + NS + "\"><uses-permission android:name=\"android.permission.READ_EXTERNAL_STORAGE\"/>"
        + "<application><service android:name=\".Inbound\" android:exported=\"true\"/><provider android:name=\".P\" android:exported=\"false\"/>"
        + "<receiver android:name=\".R\"/></application></manifest>");
    T.eq("a requested permission is listed", "[android.permission.READ_EXTERNAL_STORAGE]", permissions(bad).toString());
    T.eq("an exported service is listed", "[service .Inbound exported=true permission=null]", exported(bad).toString());
    T.check("a provider is visible to the scan", components(bad).toString().contains("provider .P"));
    T.check("a component without an explicit exported flag is visible to the scan", components(bad).toString().contains("receiver .R exported=null"));
    T.done();
  }
}
