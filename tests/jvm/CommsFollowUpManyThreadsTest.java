import com.victorious.bots.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Victorious Framework: many threads asking through one CommsFollowUp while the first exchange is blocked. Extends
 * CommsFollowUpConcurrentTest (two threads) to eight: exactly one reaches the transport, every other ask is refused as
 * "not_sent", and the waiting state is not touched by any refusal.
 */
public final class CommsFollowUpManyThreadsTest {
  static final String CAP = "communications.list_conversations";
  static final int EXTRA = 7;

  public static void main(String[] a) throws Exception {
    final CountDownLatch inTransport = new CountDownLatch(1);
    final CountDownLatch release = new CountDownLatch(1);
    final AtomicInteger exchanges = new AtomicInteger();
    final List<String> ids = Collections.synchronizedList(new ArrayList<String>());
    CommsClient c = new CommsClient((json, timeout) -> {
      org.json.JSONObject o = new org.json.JSONObject(json);
      exchanges.incrementAndGet();
      ids.add(o.getString("request_id"));
      inTransport.countDown();
      if (!release.await(10, TimeUnit.SECONDS)) throw new CommsClient.NoReplyException("test timeout");
      return "{\"v\":1,\"ok\":true,\"state\":\"pending_approval\",\"request_id\":\"" + o.getString("request_id") + "\"}";
    });
    final CommsFollowUp f = new CommsFollowUp();
    final Map<String, String> args = new LinkedHashMap<>();
    args.put("limit", "10");

    ExecutorService pool = Executors.newFixedThreadPool(EXTRA + 1);
    Future<CommsCodec.Reply> first = pool.submit(() -> f.ask(c, CAP, args, null, "r"));
    T.check("the first ask reached the transport", inTransport.await(10, TimeUnit.SECONDS));
    T.check("the gate is held while it waits", CommsClient.busy());

    // Start the rest together so they race for the gate.
    final CountDownLatch go = new CountDownLatch(1);
    List<Future<CommsCodec.Reply>> others = new ArrayList<>();
    for (int i = 0; i < EXTRA; i++) {
      others.add(pool.submit(() -> { go.await(); return f.ask(c, CAP, args, null, "r"); }));
    }
    go.countDown();
    int refused = 0;
    for (Future<CommsCodec.Reply> o : others) {
      CommsCodec.Reply r = o.get(10, TimeUnit.SECONDS);
      if ("not_sent".equals(r.transport)) refused++;
    }
    T.eq("every other ask is refused as not_sent", EXTRA, refused);
    T.eq("only one exchange happened", 1, exchanges.get());
    T.eq("no refusal created a waiting id", null, f.waitingId());

    release.countDown();
    CommsCodec.Reply r1 = first.get(10, TimeUnit.SECONDS);
    T.check("the first ask got its answer", r1.transport.isEmpty() && r1.parsed && r1.ok);
    T.eq("the first ask's request is the one remembered", ids.get(0), f.waitingId());
    T.check("the gate is released afterwards", !CommsClient.busy());
    T.eq("still one exchange in total", 1, exchanges.get());
    pool.shutdownNow();
    T.done();
  }
}
