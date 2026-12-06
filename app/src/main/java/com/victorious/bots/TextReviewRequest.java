package com.victorious.bots;

import java.util.LinkedHashMap;
import java.util.Map;
import org.json.JSONException;
import org.json.JSONObject;

/** One explicit owner handoff into the VictorSMS review queue, never a send or a bot job. */
public final class TextReviewRequest {
  private final String conversation, body;
  private String requestId;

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
      return id.equals(result.opt("draft_id")) && "awaiting_owner".equals(result.opt("state"))
          && Boolean.TRUE.equals(result.opt("awaiting_owner")) && Boolean.FALSE.equals(result.opt("sent")) ? id : null;
    } catch (JSONException e) {
      return null;
    }
  }
}
