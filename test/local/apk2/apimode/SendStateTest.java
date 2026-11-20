package local.apk2.apimode;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URL;
import java.net.URLConnection;
import java.net.URLStreamHandler;
import java.security.cert.Certificate;
import java.util.Collections;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONObject;

/** Standalone JVM test. The HTTPS handler never creates a socket. */
public final class SendStateTest {
    public static void main(String[] args) throws Exception {
        Conversation.clock = null;
        admission();
        plans();
        rollback();
        stopDuringUpload();
        System.out.println("PASS: single admission, stale approval and release, closed session, frozen request plans, exact rollback with historical file IDs, upload disconnect, no subsequent requests");
    }

    private static void admission() throws Exception {
        SendState state = new SendState();
        SendState.Ticket pending = state.reserve();
        check(state.busy() && state.reserve() == null, "double tap during lookup");
        state.stop();
        SendState.Ticket next = state.reserve();
        check(next != null && !state.approve(pending), "stale approval");
        state.release(pending);
        check(state.approve(next) && !state.approve(next) && state.owns(next), "stale cancellation or duplicate OK");
        DeepSeekClient.Call upload = next.nextCall();
        state.close();
        state.close();
        check(upload.cancelled() && !state.busy() && state.reserve() == null, "closed while active");
        try { next.nextCall(); throw new AssertionError("next stage accepted"); } catch (IOException expected) {}
        SendState other = new SendState();
        SendState.Ticket awaitingDialog = other.reserve();
        other.close();
        check(!other.approve(awaitingDialog), "dialog OK after close");
    }

    private static void plans() throws Exception {
        Conversation tree = Conversation.create("").addUser(null, "hello", null);
        String user = tree.head();
        tree = tree.addAssistant(user);
        String assistant = tree.head();
        tree = tree.finishAssistant(assistant, new Conversation.Reply("partial", "reasoning", "length", null, null, null), "length", false);
        DeepSeekClient.Options selected = new DeepSeekClient.Options(DeepSeekClient.PRO, true, "max", true);
        SendPlan prefix = new SendPlan(tree, assistant, true, selected, false);
        JSONObject body = DeepSeekClient.request(prefix.messages(tree), prefix.options, prefix.prefix);
        check(prefix.tokens == tree.validateForSend(assistant, true) && !prefix.window.truncated()
                && !prefix.options.thinking && !prefix.options.search, "prefix preview");
        check(prefix.options.model.equals(DeepSeekClient.PRO) && body.getString("model").equals(prefix.options.model), "prefix effective model");
        check(body.getJSONObject("thinking").getString("type").equals("disabled") && !body.has("tools") && !body.has("reasoning_effort"), "prefix wire settings");
        check(body.getJSONArray("messages").getJSONObject(1).getBoolean("prefix"), "prefix absent");
        Conversation follow = tree.addContinuationTurn(assistant);
        SendPlan normal = new SendPlan(follow, follow.head(), false, selected, true);
        body = DeepSeekClient.request(normal.messages(follow), normal.options, normal.prefix);
        check(normal.toolContinuation && !normal.prefix && !normal.options.search && body.getString("model").equals(DeepSeekClient.FLASH)
                && !body.has("tools") && body.getJSONArray("messages").getJSONObject(2).getString("role").equals("user"), "tool continuation");
        Conversation missing = tree.addUser(assistant, "", Collections.singletonList(new Conversation.Attachment("missing.pdf", null, null, null)));
        SendPlan notice = new SendPlan(missing, missing.head(), false, selected, false);
        String wireNotice = notice.messages(missing).getJSONObject(2).getString("content");
        check(notice.skipped == 1 && notice.tokens > prefix.tokens + Pricing.estimateTokens(wireNotice)
                && !wireNotice.isEmpty(), "missing-file notice and replayed reasoning size");
        tree = tree.addUser(assistant, "file", Collections.singletonList(new Conversation.Attachment("a.pdf", "application/pdf", "content://test", null)));
        SendPlan files = new SendPlan(tree, tree.head(), false, selected, false);
        check(files.options.search && files.options.thinking && files.switchedToFlash && files.options.model.equals(DeepSeekClient.FLASH), "file effective settings");
        body = DeepSeekClient.request(files.messages(tree.withFileId(tree.head(), 0, "fake-file")), files.options, files.prefix);
        check(body.has("tools") && body.getString("reasoning_effort").equals("max") && body.toString().contains("fake-file"), "file wire settings");
    }

    private static void rollback() throws Exception {
        Conversation before = Conversation.create("").withDraft("unsent");
        Conversation prepared = before.addUser(null, "first prompt", null);
        SendPlan first = new SendPlan(prepared, prepared.head(), false,
                new DeepSeekClient.Options(DeepSeekClient.PRO, false, "max", false), false);
        check(first.rollback(before, prepared.withConfirmed()).serialize().equals(before.serialize()), "failed first send changed draft, title or consent");
        // A file uploaded for the discarded first prompt has no owner left and is queued for deletion.
        Conversation withFile = before.addUser(null, "doc", Collections.singletonList(new Conversation.Attachment("a.pdf", "application/pdf", "content://a", null)));
        SendPlan upload = new SendPlan(withFile, withFile.head(), false, first.options, false);
        check(upload.orphanedUploads(before, withFile.withFileId(withFile.head(), 0, "file-orphan")).equals(Collections.singletonList("file-orphan")),
                "orphaned upload not reported");

        Conversation user = before.addUser(null, "file", Collections.singletonList(new Conversation.Attachment("a", null, "content://a", null)));
        Conversation historical = user.addAssistant(user.head());
        String assistant = historical.head();
        historical = historical.finishAssistant(assistant, new Conversation.Reply("partial", "", "length", null, null, null), "length", false);
        Conversation branch = historical.withHead(user.head()).addAssistant(user.head());
        SendPlan regen = new SendPlan(branch, user.head(), false, first.options, false);
        Conversation restored = regen.rollback(historical, branch.withFileId(user.head(), 0, "file-from-test").withConfirmed());
        check(restored.head().equals(assistant) && !restored.has(branch.head()) && restored.status(assistant).equals("length"), "wrong branch after rollback");
        check(restored.attachments(user.head()).get(0).fileId.equals("file-from-test") && !restored.confirmed(), "lost historical upload or original consent");
    }

    private static void stopDuringUpload() throws Exception {
        AtomicInteger connections = new AtomicInteger();
        AtomicReference<FakeHttps> active = new AtomicReference<>();
        URL.setURLStreamHandlerFactory(protocol -> "https".equals(protocol) ? new URLStreamHandler() {
            @Override protected URLConnection openConnection(URL url) {
                connections.incrementAndGet();
                FakeHttps connection = new FakeHttps(url);
                active.set(connection);
                return connection;
            }
        } : null);
        CountDownLatch reading = new CountDownLatch(1), resume = new CountDownLatch(1);
        AtomicReference<Throwable> result = new AtomicReference<>();
        SendState state = new SendState();
        SendState.Ticket ticket = state.reserve();
        check(state.approve(ticket), "approve upload");
        Thread worker = new Thread(() -> {
            try {
                InputStream data = new ByteArrayInputStream(new byte[]{1}) {
                    @Override public int read(byte[] buffer, int off, int len) {
                        reading.countDown();
                        try { if (!resume.await(5, TimeUnit.SECONDS)) throw new AssertionError("test release timeout"); }
                        catch (InterruptedException e) { throw new AssertionError(e); }
                        return super.read(buffer, off, len);
                    }
                };
                ticket.nextCall().upload("offline-key", data, "a.pdf", "application/pdf");
                result.set(new AssertionError("cancelled upload succeeded"));
            } catch (Throwable e) { result.set(e); }
        });
        worker.start();
        try {
            check(reading.await(5, TimeUnit.SECONDS), "upload did not start");
            state.stop();
            check(active.get().disconnected, "in-flight upload not disconnected");
        } finally { resume.countDown(); }
        worker.join(5000);
        check(result.get() instanceof IOException && !worker.isAlive(), "upload worker result: " + result.get());
        check(active.get().requests == 0 && active.get().body.toByteArray()[active.get().body.size()-1] != 1, "continued upload");
        try { ticket.nextCall(); throw new AssertionError("next upload or chat accepted"); } catch (IOException expected) {}
        check(connections.get() == 1, "unexpected second connection");
    }

    private static final class FakeHttps extends HttpsURLConnection {
        final ByteArrayOutputStream body = new ByteArrayOutputStream();
        volatile boolean disconnected;
        int requests;
        FakeHttps(URL u) { super(u); }
        public void disconnect() { disconnected = true; }
        public void connect() {}
        public boolean usingProxy() { return false; }
        public String getCipherSuite() { return "offline"; }
        public Certificate[] getLocalCertificates() { return new Certificate[0]; }
        public Certificate[] getServerCertificates() { return new Certificate[0]; }
        public OutputStream getOutputStream() { return body; }
        public int getResponseCode() { requests++; return 200; }
    }

    private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
}
