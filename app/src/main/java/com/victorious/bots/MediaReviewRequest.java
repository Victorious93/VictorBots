package com.victorious.bots;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** One explicit owner-selected media draft, not a background bot job. No automatic retry. */
public final class MediaReviewRequest {
  private final Map<String, String> args;
  private final String botId;
  private String requestId;
  private String state = "new";

  public MediaReviewRequest(String conversation, CommsCodec.SharedEntry entry, String body, String botId) {
    if (conversation == null || !conversation.matches("[a-f0-9]{32}") || !CommsCodec.canReviewMedia(entry) ||
        body == null || body.length() > 1600) throw new IllegalArgumentException("Choose a supported media file and a caption of at most 1600 characters.");
    this.botId = botId;
    Map<String, String> input = new LinkedHashMap<>();
    input.put("conversation", conversation);
    input.put("attachment_ref", entry.ref);
    input.put("body", body);
    input.put("provider", "mms");
    args = Collections.unmodifiableMap(input);
  }

  public synchronized CommsCodec.Reply step(CommsClient client) {
    if ("done".equals(state)) return CommsCodec.notSent("This review request has finished. Check VictorSMS.");
    if (requestId == null) requestId = client.newRequestId();
    boolean receipt = "receipt".equals(state);
    CommsCodec.Reply reply = receipt ? client.receipt(requestId)
        : client.call(requestId, "communications.send_mms", args, botId, "approval", "Owner selected a shared file for VictorSMS review");
    if ("not_sent".equals(reply.transport)) return reply;
    if ("no_reply".equals(reply.transport) || !reply.parsed || "unknown".equals(reply.state)) {
      state = "receipt";
    } else if (reply.ok && "pending_approval".equals(reply.state) && !receipt) {
      state = "approval";
    } else if (reply.ok && "running".equals(reply.state)) {
      state = "receipt";
    } else if (receipt && !"completed".equals(reply.state) && !"refused".equals(reply.state) && !"failed".equals(reply.state)) {
      // Missing or unreadable receipt is not evidence that the request never ran.
      state = "receipt";
    } else {
      state = "done";
    }
    return reply;
  }

  public synchronized boolean canCheck() { return !"done".equals(state); }
  public synchronized boolean receiptOnly() { return "receipt".equals(state); }
  public synchronized String requestId() { return requestId; }
}
