import com.victorious.bots.*;
import java.util.*;
import org.json.JSONObject;

/** Pinned to DroidCommand's VictorSmsBackend handoff result, with a synthetic Messenger transport. */
public final class TextReviewRequestTest {
  private static final String CONVERSATION = "abcdef0123456789abcdef0123456789";

  public static void main(String[] args) throws Exception {
    T.check("native SMS only from supported provider", TextReviewRequest.supportsProvider("SMS"));
    T.check("legacy SMS Backup alias follows VictorSMS", TextReviewRequest.supportsProvider("sms-backup"));
    T.check("MMS label is not a native SMS provider", !TextReviewRequest.supportsProvider("mms"));
    T.check("TextNow never handed to native review", !TextReviewRequest.supportsProvider("TextNow"));
    rejects("bad conversation", "+15550100123", "sms", "Hi");
    rejects("unsupported provider", CONVERSATION, "textnow", "Hi");
    rejects("blank body", CONVERSATION, "sms", "  ");
    rejects("oversized body", CONVERSATION, "sms", "x".repeat(1601));

    List<JSONObject> seen = new ArrayList<>();
    TextReviewRequest request = new TextReviewRequest(CONVERSATION, "sms", "  Edited draft.\nNext line.");
    CommsClient client = new CommsClient((json, timeout) -> {
      JSONObject call = new JSONObject(json);
      seen.add(call);
      String id = call.getString("request_id");
      return envelope(id, data("dca-" + id, "awaiting_owner", true, false)).toString();
    });
    CommsCodec.Reply queued = request.submit(client);
    JSONObject call = seen.get(0);
    JSONObject fields = call.getJSONObject("args");
    String id = call.getString("request_id");
    T.eq("only the reviewed draft capability", "communications.create_draft", call.getString("capability"));
    T.eq("exact conversation and body only", new HashSet<>(Arrays.asList("conversation", "body")), fields.keySet());
    T.eq("opaque archive ID", CONVERSATION, fields.getString("conversation"));
    T.eq("body unchanged after owner edit", "  Edited draft.\nNext line.", fields.getString("body"));
    T.check("no bot actor or send claim", !call.has("actor"));
    T.eq("awaiting-owner receipt names exact request draft", "dca-" + id, request.confirmedDraftId(queued));
    T.eq("response of another draft cannot be shown as queued", null,
        request.confirmedDraftId(CommsCodec.parse(envelope(id, data("dca-other", "awaiting_owner", true, false)).toString())));
    T.eq("submitted is not awaiting review", null,
        request.confirmedDraftId(CommsCodec.parse(envelope(id, data("dca-" + id, "submitted", false, false)).toString())));
    T.eq("string is not boolean false", null,
        request.confirmedDraftId(CommsCodec.parse(envelope(id, data("dca-" + id, "awaiting_owner", true, "false")).toString())));
    T.eq("send claim is not accepted", null,
        request.confirmedDraftId(CommsCodec.parse(envelope(id, data("dca-" + id, "awaiting_owner", true, true)).toString())));
    request.submit(client);
    T.eq("a confirmed request is not replayed", 1, seen.size());

    String draftId = "dca-" + id;
    CommsClient checked = new CommsClient((json, limit) -> {
      JSONObject lookup = new JSONObject(json);
      seen.add(lookup);
      return envelope(lookup.getString("request_id"), status(draftId, "declined", false)).toString();
    });
    T.eq("a legacy decline cannot establish whether the owner acted",
        "VictorSMS reports that the draft was declined or expired. It was not sent.", request.checkReviewStatus(checked));
    JSONObject lookup = seen.remove(1);
    T.eq("status is a separate read-only request", "communications.get_delivery_status", lookup.getString("capability"));
    T.check("status request ID is fresh", !id.equals(lookup.getString("request_id")));
    T.check("exact draft ID is the only lookup arg", lookup.getJSONObject("args").keySet().equals(Collections.singleton("message_id")) &&
        draftId.equals(lookup.getJSONObject("args").getString("message_id")));
    T.check("status carries no bot actor", !lookup.has("actor"));
    for (JSONObject frame : Arrays.asList(status("dca-other", "declined", false), status(draftId, "declined", true),
        status(draftId, "declined", "false"), status(draftId, "unknown", false))) {
      T.check("uncertain or untrusted status is not displayed as definite",
          request.checkReviewStatus(new CommsClient((json, limit) ->
              envelope(new JSONObject(json).getString("request_id"), frame).toString())).contains("could not be confirmed"));
    }
    T.check("a submitted draft never claims delivery",
        request.checkReviewStatus(new CommsClient((json, limit) ->
            envelope(new JSONObject(json).getString("request_id"), status(draftId, "submitted", false)).toString()))
            .contains("Delivery is not confirmed"));

    T.eq("a typed owner decline is distinguished from expiry",
        "VictorSMS reports that the owner declined the draft. It was not sent.",
        checkStatus(request, status(draftId, "declined", false).put("review_outcome", "owner_declined")));
    T.eq("expiry cannot be mistaken for an owner decline",
        "VictorSMS reports that the draft expired without a decision. It was not sent.",
        checkStatus(request, status(draftId, "declined", false).put("review_outcome", "expired")));
    for (Object value : Arrays.asList("unexpected", "OWNER_DECLINED", false, JSONObject.NULL, new JSONObject())) {
      T.eq("unrecognized or malformed outcomes retain the legacy wording",
          "VictorSMS reports that the draft was declined or expired. It was not sent.",
          checkStatus(request, status(draftId, "declined", false).put("review_outcome", value)));
    }
    T.check("another draft cannot establish the review outcome",
        checkStatus(request, status("dca-other", "declined", false).put("review_outcome", "owner_declined"))
            .contains("could not be confirmed"));
    T.check("confirmed delivery conflicts with a no-send outcome",
        checkStatus(request, status(draftId, "declined", true).put("review_outcome", "owner_declined"))
            .contains("could not be confirmed"));
    T.check("submitted status does not take a review outcome",
        checkStatus(request, status(draftId, "submitted", false).put("review_outcome", "expired"))
            .contains("Delivery is not confirmed"));
    T.check("mismatched reply request cannot establish the outcome",
        request.checkReviewStatus(new CommsClient((json, limit) ->
            envelope("different-request", status(draftId, "declined", false)
                .put("review_outcome", "owner_declined")).toString())).contains("could not be confirmed"));

    TextReviewRequest lost = new TextReviewRequest(CONVERSATION, "sms", "Lost acknowledgement");
    CommsClient timeout = new CommsClient((json, limit) -> {
      seen.add(new JSONObject(json));
      throw new CommsClient.NoReplyException("No reply");
    });
    T.eq("timeout distinguished from not sent", "no_reply", lost.submit(timeout).transport);
    lost.submit(timeout);
    T.check("an uncertain draft has no confirmable ID", lost.checkReviewStatus(checked).contains("No confirmed draft"));
    T.eq("uncertain request is not replayed or looked up", 2, seen.size());
    String screens = java.nio.file.Files.readString(java.nio.file.Path.of(
        "app/src/main/java/com/victorious/bots/MoreScreens.java"));
    int nativeGate = screens.indexOf("if (TextReviewRequest.supportsProvider(selected.provider))");
    int manual = screens.indexOf("options.setNeutralButton(\"Write without AI\"");
    int end = manual < 0 ? -1 : screens.indexOf("options.show();", manual);
    checkManualRoute(screens, nativeGate, manual, end);
    T.done();
  }

  private static void checkManualRoute(String screens, int nativeGate, int manual, int end) {
    T.check("manual branch is only offered from the native conversation gate", nativeGate >= 0 && manual > nativeGate && end > manual);
    if (nativeGate < 0 || manual <= nativeGate || end <= manual) return;
    T.check("manual branch opens the empty editor without a request", screens.substring(nativeGate, end).matches(
        "(?s)if \\(TextReviewRequest\\.supportsProvider\\(selected\\.provider\\)\\) \\{\\s*" +
        "options\\.setNeutralButton\\(\"Write without AI\", \\(confirm, which\\) ->\\s*" +
        "showDraftEditor\\(selected, \"\", true, pin, buttons\\)\\);\\s*\\}\\s*"));
    int editor = screens.indexOf("if (ownerAuthored) {", end);
    int editorEnd = editor < 0 ? -1 : screens.indexOf("} else {", editor);
    T.check("manual editor reuses confirmed VictorSMS-only handoff", editor >= 0 && editorEnd > editor &&
        screens.substring(editor, editorEnd).contains("handOffTextForReview(selected, edit, dialog, pin, buttons)"));
  }

  private static void rejects(String label, String conversation, String provider, String body) {
    try {
      new TextReviewRequest(conversation, provider, body);
      T.check(label, false);
    } catch (IllegalArgumentException expected) {
      T.check(label, true);
    }
  }

  private static String checkStatus(TextReviewRequest request, JSONObject frame) {
    return request.checkReviewStatus(new CommsClient((json, limit) ->
        envelope(new JSONObject(json).getString("request_id"), frame).toString()));
  }

  private static JSONObject envelope(String id, JSONObject result) {
    return new JSONObject().put("v", 1).put("ok", true).put("state", "completed").put("request_id", id).put("result", result);
  }

  private static JSONObject status(String id, String state, Object delivered) {
    return new JSONObject().put("draft_id", id).put("state", state).put("delivery_confirmed", delivered);
  }

  private static JSONObject data(String id, String state, boolean awaiting, Object sent) {
    return new JSONObject().put("draft_id", id).put("state", state).put("awaiting_owner", awaiting).put("sent", sent);
  }
}
