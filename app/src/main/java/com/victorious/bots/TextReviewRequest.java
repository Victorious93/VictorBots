package com.victorious.bots;

import java.util.LinkedHashMap;
import java.util.Map;
import org.json.JSONException;
import org.json.JSONObject;

/** One explicit owner handoff into the VictorSMS review queue, never a send or a bot job. */
public final class TextReviewRequest {
  private final String conversation, body;
  private String requestId;
  private String verifiedDraftId;

  public static boolean supportsProvider(String provider) {
    return "sms".equalsIgnoreCase(provider) || "sms-backup".equalsIgnoreCase(provider);
  }

  public TextReviewRequest(String conversation, String provider, String body) {
    if (!supportsProvider(provider) || conversation == null || !conversation.matches("[a-f0-9]{32}"))
      throw new IllegalArgumentException("Choose a native SMS conversation shared with the assistant.");
    if (body == null || body.trim().isEmpty() || body.length() > 1600)
      throw new IllegalArgumentException("Enter a draft of 1–1600 characters.");
    this.conversation = conversation;
    this.body = body;
  }

  public synchronized CommsCodec.Reply submit(CommsClient client) {
    if (requestId != null)
      return CommsCodec.notSent("This draft request has already been attempted. Check VictorSMS before making another request.");
    requestId = client.newRequestId();
    Map<String, String> args = new LinkedHashMap<>();
    args.put("conversation", conversation);
    args.put("body", body);
    return client.call(requestId, "communications.create_draft", args, null, null, "Owner reviewed text for the VictorSMS draft queue");
  }

  /** The broker can complete even for a declined or unknown draft; only this exact state confirms awaiting review. */
  public synchronized String confirmedDraftId(CommsCodec.Reply reply) {
    if (requestId == null || reply == null || !reply.parsed || !reply.ok || !reply.transport.isEmpty() ||
        !requestId.equals(reply.requestId) || !"completed".equals(reply.state)) return null;
    try {
      JSONObject result = new JSONObject(reply.resultJson);
      String id = "dca-" + requestId;
      if (!id.equals(result.opt("draft_id")) || !"awaiting_owner".equals(result.opt("state"))
          || !Boolean.TRUE.equals(result.opt("awaiting_owner")) || !Boolean.FALSE.equals(result.opt("sent"))) return null;
      verifiedDraftId = id;
      return id;
    } catch (JSONException e) {
      return null;
    }
  }

  /** A separate, owner-triggered read of only this confirmed draft. Never replays the handoff. */
  public String checkReviewStatus(CommsClient client) {
    final String id;
    synchronized (this) { id = verifiedDraftId; }
    if (id == null) return "No confirmed draft to check. Open VictorSMS to inspect its review queue.";
    String lookupId = client.newRequestId();
    CommsCodec.Reply reply = client.call(lookupId, "communications.get_delivery_status",
        java.util.Collections.singletonMap("message_id", id), null, null, "Owner checked a VictorSMS draft");
    if (!reply.parsed || !reply.ok || !reply.transport.isEmpty() ||
        !lookupId.equals(reply.requestId) || !"completed".equals(reply.state)) {
      return "VictorSMS review status could not be confirmed. Check its review queue directly.";
    }
    try {
      JSONObject result = new JSONObject(reply.resultJson);
      if (id.equals(result.opt("draft_id")) && Boolean.FALSE.equals(result.opt("delivery_confirmed"))) {
        switch (result.optString("state")) {
          case "awaiting_owner": return "Still waiting for review in VictorSMS.";
          case "declined":
            Object outcome = result.opt("review_outcome");
            if ("owner_declined".equals(outcome))
              return "VictorSMS reports that the owner declined the draft. It was not sent.";
            if ("expired".equals(outcome))
              return "VictorSMS reports that the draft expired without a decision. It was not sent.";
            return "VictorSMS reports that the draft was declined or expired. It was not sent.";
          case "submitted": return "VictorSMS reports that the owner submitted the draft. Delivery is not confirmed.";
          case "failed": return "VictorSMS reports a failed submission. Check VictorSMS for details.";
          case "unknown": break;
        }
      }
    } catch (JSONException ignored) {
      // An incomplete or unrelated frame never confirms a review result.
    }
    return "VictorSMS review status could not be confirmed. Check its review queue directly.";
  }
}
