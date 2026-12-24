import com.victorious.bots.ActionGate;
import java.lang.reflect.Field;
import java.util.*;

/**
 * Pins the runtime-permission allow-list that {@code ActionGate} sends to DroidCommand for
 * {@code shizuku.permission.grant} and {@code shizuku.permission.revoke}. The list is a copy of droidcommand-AI's
 * {@code RuntimePermissions.ALLOWED} (core-shizuku), so a change here must be made there too and the other way
 * round. Tests only: no behaviour change. Compared by eye and by script against droidcommand-AI main on 2026-12-24
 * (39 names, identical); nothing here reads that repo.
 */
public final class RuntimePermissionListTest {
  static final String[] EXPECTED = {
      "READ_CALENDAR", "WRITE_CALENDAR", "CAMERA", "READ_CONTACTS", "WRITE_CONTACTS", "GET_ACCOUNTS",
      "ACCESS_FINE_LOCATION", "ACCESS_COARSE_LOCATION", "ACCESS_BACKGROUND_LOCATION", "ACCESS_MEDIA_LOCATION",
      "RECORD_AUDIO", "READ_PHONE_STATE", "READ_PHONE_NUMBERS", "CALL_PHONE", "ANSWER_PHONE_CALLS", "USE_SIP",
      "ACCEPT_HANDOVER", "READ_CALL_LOG", "WRITE_CALL_LOG", "BODY_SENSORS", "BODY_SENSORS_BACKGROUND",
      "ACTIVITY_RECOGNITION", "SEND_SMS", "RECEIVE_SMS", "READ_SMS", "RECEIVE_WAP_PUSH", "RECEIVE_MMS",
      "READ_EXTERNAL_STORAGE", "WRITE_EXTERNAL_STORAGE", "READ_MEDIA_IMAGES", "READ_MEDIA_VIDEO", "READ_MEDIA_AUDIO",
      "READ_MEDIA_VISUAL_USER_SELECTED", "POST_NOTIFICATIONS", "NEARBY_WIFI_DEVICES", "BLUETOOTH_SCAN",
      "BLUETOOTH_CONNECT", "BLUETOOTH_ADVERTISE", "UWB_RANGING"};

  /** Development, signature and special-access permissions that must never be sent, even though {@code pm grant} may accept some. */
  static final String[] NEVER = {
      "WRITE_SECURE_SETTINGS", "READ_LOGS", "DUMP", "PACKAGE_USAGE_STATS", "SYSTEM_ALERT_WINDOW", "WRITE_SETTINGS",
      "INSTALL_PACKAGES", "GRANT_RUNTIME_PERMISSIONS", "REVOKE_RUNTIME_PERMISSIONS", "MANAGE_EXTERNAL_STORAGE",
      "INTERACT_ACROSS_USERS", "CHANGE_CONFIGURATION", "SET_DEBUG_APP", "READ_PRIVILEGED_PHONE_STATE",
      "BIND_ACCESSIBILITY_SERVICE", "REQUEST_INSTALL_PACKAGES", "ACCESS_NOTIFICATION_POLICY"};

  @SuppressWarnings("unchecked")
  static Set<String> sent() throws Exception {
    Field f = ActionGate.class.getDeclaredField("RUNTIME_PERMISSIONS");
    f.setAccessible(true);
    return (Set<String>) f.get(null);
  }

  public static void main(String[] args) throws Exception {
    Set<String> sent = sent();
    Set<String> want = new TreeSet<>();
    for (String n : EXPECTED) want.add("android.permission." + n);
    T.eq("the list has 39 distinct names", 39, want.size());
    T.eq("the list ActionGate sends is exactly the pinned one", want, new TreeSet<>(sent));
    boolean prefixed = true;
    for (String p : sent) prefixed &= p.startsWith("android.permission.") && p.indexOf('.', "android.permission.".length()) < 0;
    T.check("every entry is a full android.permission.* name", prefixed);
    for (String n : NEVER) T.check("never sent: " + n, !sent.contains("android.permission." + n) && !sent.contains(n));
    try {
      sent.add("android.permission.WRITE_SECURE_SETTINGS");
      T.check("the list cannot be changed at run time", false);
    } catch (UnsupportedOperationException e) {
      T.check("the list cannot be changed at run time", true);
    }
    T.done();
  }
}
