import com.victorious.bots.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Victorious Framework: two threads asking through one CommsFollowUp. CommsClient allows one outstanding request per app, so
 * the second ask must be refused as "not_sent" before anything is built or sent, must not touch the waiting state, and must
 * not cause a second transport exchange. The first ask's outcome is the one that is remembered.
 */
public final class CommsFollowUpConcurrentTest {
  static final String CAP = "communications.list_conversations";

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

    ExecutorService pool = Executors.newFixedThreadPool(2);
    Future<CommsCodec.Reply> first = pool.submit(() -> f.ask(c, CAP, args, null, "r"));
    T.check("the first ask reached the transport", inTransport.await(10, TimeUnit.SECONDS));
    T.check("the gate is held while it waits", CommsClient.busy());
    T.eq("nothing is remembered before the first answer", null, f.waitingId());

    CommsCodec.Reply second = pool.submit(() -> f.ask(c, CAP, args, null, "r")).get(10, TimeUnit.SECONDS);
    T.eq("the second ask is refused as not_sent", "not_sent", second.transport);
    T.eq("only one exchange happened", 1, exchanges.get());
    T.eq("the refusal did not create a waiting id", null, f.waitingId());

    release.countDown();
    CommsCodec.Reply r1 = first.get(10, TimeUnit.SECONDS);
    T.check("the first ask got its answer", r1.transport.isEmpty() && r1.parsed && r1.ok);
    T.eq("the first ask's request is the one remembered", ids.get(0), f.waitingId());
    T.check("the gate is released afterwards", !CommsClient.busy());

    // Once free, the next tap re-sends the same id, as in the single-thread case.
    CommsCodec.Reply r3 = f.ask(c, CAP, args, null, "r");
    T.check("a later ask is answered", r3.parsed && r3.ok);
    T.eq("and re-sends the remembered id", ids.get(0), ids.get(1));
    T.eq("two exchanges in total", 2, exchanges.get());
    pool.shutdownNow();
    T.done();
  }
}
