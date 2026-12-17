import com.victorious.bots.*;
import java.util.*;
import org.json.JSONObject;

/** Boundaries and misuse of the VictorSMS draft handoff that TextReviewRequestTest does not pin. Synthetic transport only. */
public final class TextReviewRequestEdgeTest {
  private static final String CONVERSATION = "abcdef0123456789abcdef0123456789";

  public static void main(String[] args) throws Exception {
    T.check("1600 characters is accepted", accepts(CONVERSATION, "sms", "x".repeat(1600)));
    T.check("one character is accepted", accepts(CONVERSATION, "sms", "x"));
    T.check("legacy provider alias is accepted case-insensitively", accepts(CONVERSATION, "SMS-Backup", "Hi"));
    T.check("empty body is refused", !accepts(CONVERSATION, "sms", ""));
    T.check("null body is refused", !accepts(CONVERSATION, "sms", null));
    T.check("null provider is refused", !accepts(CONVERSATION, null, "Hi"));
    T.check("null conversation is refused", !accepts(null, "sms", "Hi"));
    T.check("upper-case hex ID is refused", !accepts(CONVERSATION.toUpperCase(Locale.ROOT), "sms", "Hi"));
    T.check("31-character ID is refused", !accepts(CONVERSATION.substring(1), "sms", "Hi"));
    T.check("33-character ID is refused", !accepts(CONVERSATION + "0", "sms", "Hi"));
    T.check("ID with a newline is refused", !accepts(CONVERSATION + "\n", "sms", "Hi"));
    T.check("ID with non-hex letter is refused", !accepts("g" + CONVERSATION.substring(1), "sms", "Hi"));
    T.check("phone-number-shaped ID is refused", !accepts("+15550100123", "sms", "Hi"));

    // Nothing to confirm or check before a request was made.
    TextReviewRequest fresh = new TextReviewRequest(CONVERSATION, "sms", "Hi");
    JSONObject done = new JSONObject().put("draft_id", "dca-x").put("state", "awaiting_owner")
        .put("awaiting_owner", true).put("sent", false);
    T.eq("no draft is confirmed before submit", null, fresh.confirmedDraftId(reply("x", done)));
    T.eq("null reply confirms nothing", null, fresh.confirmedDraftId(null));
    T.check("status check before submit makes no call", fresh.checkReviewStatus(new CommsClient((json, limit) -> {
      throw new AssertionError("must not be called");
    })).contains("No confirmed draft"));

    // A confirmed id needs the matching request id, a completed state and no transport error.
    List<JSONObject> seen = new ArrayList<>();
    TextReviewRequest request = new TextReviewRequest(CONVERSATION, "sms", "Hi there");
    request.submit(new CommsClient((json, limit) -> {
      JSONObject call = new JSONObject(json);
      seen.add(call);
      return frame(call.getString("request_id"), done).toString();
    }));
    String id = seen.get(0).getString("request_id");
    JSONObject exact = new JSONObject().put("draft_id", "dca-" + id).put("state", "awaiting_owner")
        .put("awaiting_owner", true).put("sent", false);
    T.eq("reply for another request cannot confirm", null, request.confirmedDraftId(reply("other", exact)));
    T.eq("a reply that is not completed cannot confirm", null,
        request.confirmedDraftId(CommsCodec.parse(new JSONObject().put("v", 1).put("ok", true).put("state", "pending")
            .put("request_id", id).put("result", exact).toString())));
    T.eq("a reply with ok false cannot confirm", null,
        request.confirmedDraftId(CommsCodec.parse(new JSONObject().put("v", 1).put("ok", false).put("state", "completed")
            .put("request_id", id).put("result", exact).toString())));
    T.eq("unparseable text cannot confirm", null, request.confirmedDraftId(CommsCodec.parse("not json")));
    T.eq("the exact reply still confirms", "dca-" + id, request.confirmedDraftId(reply(id, exact)));

    // Review wording never claims a send for any state other than the owner's own submission.
    for (String state : new String[] {"awaiting_owner", "declined", "failed"}) {
      String text = status(request, new JSONObject().put("draft_id", "dca-" + id).put("state", state).put("delivery_confirmed", false));
      T.check(state + " status never claims delivery", !text.toLowerCase(Locale.ROOT).contains("delivered"));
    }
    T.check("a missing delivery_confirmed field is not definite",
        status(request, new JSONObject().put("draft_id", "dca-" + id).put("state", "submitted")).contains("could not be confirmed"));
    T.check("a missing state is not definite",
        status(request, new JSONObject().put("draft_id", "dca-" + id).put("delivery_confirmed", false)).contains("could not be confirmed"));
    T.done();
  }

  private static boolean accepts(String conversation, String provider, String body) {
    try {
      new TextReviewRequest(conversation, provider, body);
      return true;
    } catch (IllegalArgumentException e) {
      return false;
    }
  }

  private static String status(TextReviewRequest request, JSONObject body) {
    return request.checkReviewStatus(new CommsClient((json, limit) ->
        frame(new JSONObject(json).getString("request_id"), body).toString()));
  }

  private static JSONObject frame(String id, JSONObject result) {
    return new JSONObject().put("v", 1).put("ok", true).put("state", "completed").put("request_id", id).put("result", result);
  }

  private static CommsCodec.Reply reply(String id, JSONObject result) {
    return CommsCodec.parse(frame(id, result).toString());
  }
}
