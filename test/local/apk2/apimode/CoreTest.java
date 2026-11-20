package local.apk2.apimode;

import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

public final class CoreTest {
    private static final String SOURCE = "{\"schema\":1,\"source\":\"official-id\",\"title\":\"Test\",\"head\":\"2\",\"draft\":\"unsent\",\"messages\":["
            + "{\"id\":\"1\",\"parent\":null,\"role\":\"user\",\"content\":\"root\"},"
            + "{\"id\":\"2\",\"parent\":\"1\",\"role\":\"assistant\",\"content\":\"branch A\",\"attachments\":[{\"name\":\"old.pdf\",\"id\":\"official-file\"}]},"
            + "{\"id\":\"3\",\"parent\":\"1\",\"role\":\"assistant\",\"content\":\"branch B\"}]}";
    private static final DeepSeekClient.Options PLAIN = new DeepSeekClient.Options(DeepSeekClient.FLASH, false, "high", false);

    public static void main(String[] args) throws Exception {
        // These cases check message structure; PricingTest covers latest_reminder.
        Conversation.clock = null;
        snapshots();
        snapshotSaveBoundary();
        tree();
        missingAttachmentHistory();
        requests();
        searchContinuation();
        replayHistory();
        streaming();
        System.out.println("PASS: snapshots, migration, branches, edit/regenerate trees, missing attachment history, search continuation, request options, streaming and cancellation");
    }

    private static void snapshots() throws Exception {
        Conversation source = Conversation.importSnapshot(SOURCE);
        check(!source.partial() && source.draft().equals("unsent") && !source.confirmed());
        check(!source.id().equals(Conversation.importSnapshot(SOURCE).id()));
        check(!source.serialize().contains("official-file"));
        check(source.missingAttachments("2").equals(Arrays.asList("old.pdf")));
        check(source.imported("1") && source.status("2").equals("done"));
        check(!source.hasApiHistory() && !source.withConfirmed().hasApiHistory());
        Conversation.Reply localReply = new Conversation.Reply("local", "", "stop", null, null, DeepSeekClient.FLASH);
        check(source.finishAssistant("2", localReply, "done", true).withHead("3").hasApiHistory());
        check(source.addUser("2", "new branch", null).withHead("3").hasApiHistory());

        Conversation incomplete = Conversation.importSnapshot(SOURCE.replace("\"parent\":\"1\",\"role\":\"assistant\",\"content\":\"branch A\"", "\"parent\":\"missing\",\"role\":\"assistant\",\"content\":\"branch A\""));
        check(incomplete.partial() && !incomplete.chainComplete("2") && incomplete.chainComplete("3"));
        Conversation cycle = Conversation.importSnapshot(SOURCE.replace("\"parent\":null", "\"parent\":\"2\""));
        check(cycle.partial() && !cycle.chainComplete("3"));
        expect(JSONException.class, () -> Conversation.importSnapshot(SOURCE.replace("\"parent\":null,", "")));
        expect(JSONException.class, () -> Conversation.importSnapshot(SOURCE.replace("\"id\":\"3\"", "\"id\":\"2\"")));

        // Schema 1 records written by the previous build load and migrate.
        JSONObject v1 = new JSONObject(source.serialize()).put("schema", 1);
        v1.remove("confirmed");
        Conversation migrated = Conversation.load(v1.toString());
        check(migrated.id().equals(source.id()) && !migrated.confirmed() && migrated.head().equals("2"));
        check(source.withDraft("changed").draft().equals("changed") && source.draft().equals("unsent"));
        check(source.withConfirmed().confirmed() && !source.confirmed());
    }

    private static void snapshotSaveBoundary() throws Exception {
        Conversation fresh = Conversation.create("");
        check(!fresh.hasSnapshotContent());
        check(!fresh.withDraft(" \t\n\u3000").hasSnapshotContent());
        check(fresh.withDraft("  unfinished  ").hasSnapshotContent());
        check(fresh.addUser(null, "hello", null).hasSnapshotContent());
        Conversation.Attachment file = new Conversation.Attachment("notes.pdf", "application/pdf", "content://test/notes", null);
        check(fresh.addUser(null, "", Arrays.asList(file)).hasSnapshotContent());

        Conversation imported = Conversation.importSnapshot(SOURCE).withDraft("");
        check(!imported.hasApiHistory() && imported.hasSnapshotContent());
        // Historical empty snapshots remain readable by ID.
        check(Conversation.load(fresh.serialize()).id().equals(fresh.id()));
    }

    private static void tree() throws Exception {
        Conversation fresh = Conversation.create("");
        check(fresh.isEmpty() && fresh.path(fresh.head()).isEmpty() && fresh.missingAttachments("").isEmpty());
        expect(IllegalArgumentException.class, () -> fresh.addUser(null, "  ", null));

        Conversation c = fresh.addUser(null, "hello there", null);
        String user = c.head();
        check(c.title().equals("hello there") && c.role(user).equals("user") && c.parent(user) == null);
        c = c.addAssistant(user);
        String first = c.head();
        check(c.status(first).equals("pending") && c.path(first).equals(Arrays.asList(user, first)));
        c = c.finishAssistant(first, new Conversation.Reply("hi", "think", "stop", null, null, DeepSeekClient.FLASH), "done", false);
        check(c.content(first).equals("hi") && c.reasoning(first).equals("think"));

        // Regenerate: a sibling reply under the same user message.
        c = c.withHead(user).addAssistant(user);
        String second = c.head();
        c = c.finishAssistant(second, new Conversation.Reply("hey", "", "stop", null, null, null), "done", false);
        check(c.siblings(second).equals(Arrays.asList(first, second)));
        check(c.leaf(user).equals(second));

        // Edit: a sibling user message under the same parent (root here).
        Conversation edited = c.addUser(null, "edited", null);
        String editedUser = edited.head();
        check(edited.siblings(editedUser).equals(Arrays.asList(user, editedUser)));
        check(edited.withHead(edited.leaf(user)).head().equals(second));

        // Continue: append to an interrupted reply.
        Conversation cont = c.finishAssistant(second, new Conversation.Reply(" more", "", "stop", null, null, null), "done", true);
        check(cont.content(second).equals("hey more"));

        // Failed before streaming: placeholder is removed and head returns to the user turn.
        Conversation failed = c.withHead(user).addAssistant(user);
        Conversation dropped = failed.dropEmptyAssistant(failed.head());
        check(dropped.head().equals(user) && dropped.siblings(first).size() == 2);

        Conversation reloaded = Conversation.load(cont.serialize());
        check(reloaded.order().equals(cont.order()) && reloaded.content(second).equals("hey more"));
    }

    private static void missingAttachmentHistory() throws Exception {
        JSONObject snapshot = new JSONObject(SOURCE);
        JSONObject oldUser = snapshot.getJSONArray("messages").getJSONObject(0);
        oldUser.put("content", "").put("attachments", new JSONArray().put(new JSONObject()
                .put("name", "private-name.pdf").put("id", "old-handle").put("uri", "content://old")));
        Conversation imported = Conversation.importSnapshot(snapshot.toString());
        Conversation next = imported.addUser("3", "next", null);
        expect(IllegalArgumentException.class, () -> next.requestMessages(next.head(), false, false));
        JSONArray wire = next.requestMessages(next.head(), true, false);
        check(wire.length() == 3 && wire.getJSONObject(0).getString("role").equals("user"));
        String notice = wire.getJSONObject(0).getString("content");
        check(notice.contains("1 个附件") && notice.contains("内容不可用"));
        check(wire.getJSONObject(1).getString("role").equals("assistant") && wire.getJSONObject(1).getString("content").equals("branch B"));
        check(wire.getJSONObject(2).getString("role").equals("user") && wire.getJSONObject(2).getString("content").equals("next"));
        check(!wire.toString().contains("private-name") && !wire.toString().contains("old-handle") && !wire.toString().contains("content://"));
        check(imported.content("1").isEmpty() && !next.hasFiles(next.head()) && next.pendingUploads(next.head()).isEmpty());
        check(imported.requestMessages("1", true, false).getJSONObject(0).getString("content").equals(notice));

        oldUser.put("content", "original caption");
        Conversation caption = Conversation.importSnapshot(snapshot.toString());
        String withNotice = caption.requestMessages("1", true, false).getJSONObject(0).getString("content");
        check(withNotice.contains(notice) && withNotice.contains("original caption") && caption.content("1").equals("original caption"));
        // A missing file neither hides a real file nor makes a pending local upload look ready.
        Conversation.Attachment missing = new Conversation.Attachment("missing", "", null, null);
        Conversation.Attachment local = new Conversation.Attachment("image.png", "image/png", "content://image", null);
        Conversation mixed = Conversation.create("").addUser(null, "caption", Arrays.asList(missing, local));
        expect(IllegalStateException.class, () -> mixed.requestMessages(mixed.head(), true, false));
        // Estimated tokens: the notice and caption, one image, plus message and reminder overhead.
        check(mixed.validateForSend(mixed.head(), false) > Pricing.IMAGE_TOKENS + Pricing.estimateTokens(notice + "\n\ncaption"));
        Conversation ready = mixed.withFileId(mixed.head(), 1, "test-upload");
        JSONArray parts = ready.requestMessages(ready.head(), true, false).getJSONObject(0).getJSONArray("content");
        check(parts.length() == 2 && parts.getJSONObject(0).getString("file_id").equals("test-upload"));
        check(parts.getJSONObject(1).getString("text").equals(notice + "\n\ncaption"));
        oldUser.put("content", "").remove("attachments");
        Conversation empty = Conversation.importSnapshot(snapshot.toString());
        expect(IllegalArgumentException.class, () -> empty.requestMessages("1", true, false));
    }

    private static void requests() throws Exception {
        Conversation source = Conversation.importSnapshot(SOURCE);
        Conversation a = source.addUser("2", "next", null);
        expect(IllegalArgumentException.class, () -> a.requestMessages(a.head(), false, false));
        JSONArray wire = a.requestMessages(a.head(), true, false);
        check(wire.length() == 3 && wire.getJSONObject(1).getString("content").endsWith("branch A"));
        check(!wire.toString().contains("official-id"));
        Conversation b = source.addUser("3", "next", null);
        JSONArray branch = b.requestMessages(b.head(), false, false);
        check(branch.length() == 3 && branch.getJSONObject(1).getString("content").equals("branch B"));
        // A single prompt is limited by tokens, not characters: 256,001 ASCII characters is fine now.
        Conversation longPrompt = source.addUser("3", "x".repeat(256_001), null);
        check(longPrompt.content(longPrompt.head()).length() == 256_001);
        expect(IllegalArgumentException.class, () -> source.addUser("3", "长".repeat(1_700_000), null));

        // Attachments: pending upload blocks the request until a file ID is recorded.
        Conversation.Attachment pdf = new Conversation.Attachment("doc.pdf", "application/pdf", "content://doc", null);
        Conversation f = Conversation.create("").addUser(null, "summarize", Collections.singletonList(pdf));
        check(f.hasFiles(f.head()) && f.pendingUploads(f.head()).size() == 1);
        expect(IllegalStateException.class, () -> f.requestMessages(f.head(), false, false));
        Conversation uploaded = f.withFileId(f.head(), 0, "file-api-1");
        JSONArray parts = uploaded.requestMessages(uploaded.head(), false, false).getJSONObject(0).getJSONArray("content");
        check(parts.getJSONObject(0).getString("type").equals("file") && parts.getJSONObject(0).getString("file_id").equals("file-api-1"));
        check(parts.getJSONObject(1).getString("text").equals("summarize"));
        check(uploaded.pendingUploads(uploaded.head()).isEmpty());
        Conversation fileOnly = Conversation.create("").addUser(null, "", Collections.singletonList(pdf));
        check(fileOnly.attachments(fileOnly.head()).size() == 1);

        // Plain-text replies can use beta prefix completion.
        Conversation t = Conversation.create("").addUser(null, "q", null);
        String u = t.head();
        t = t.addAssistant(u);
        String r = t.head();
        t = t.finishAssistant(r, new Conversation.Reply("answer", "", "stop", null, null, null), "done", false);
        check(!t.usedTools(r));
        JSONArray prefix = t.requestMessages(r, false, true);
        check(prefix.getJSONObject(1).getBoolean("prefix"));
        Conversation tt = t;
        expect(IllegalArgumentException.class, () -> tt.requestMessages(u, false, true));

        JSONObject request = DeepSeekClient.request(branch, PLAIN, false);
        check(request.getString("model").equals("deepseek-flash") && !request.has("max_tokens") && !request.has("tools"));
        check(request.getJSONObject("thinking").getString("type").equals("disabled") && !request.has("reasoning_effort"));
        check(request.getJSONObject("stream_options").getBoolean("include_usage"));
        DeepSeekClient.Options rich = new DeepSeekClient.Options(DeepSeekClient.PRO, true, "max", true);
        JSONObject thinking = DeepSeekClient.request(branch, rich, false);
        check(thinking.getString("model").equals("deepseek-v4-pro") && thinking.getString("reasoning_effort").equals("max"));
        check(thinking.getJSONObject("thinking").getString("type").equals("enabled"));
        check(thinking.getJSONArray("tools").getJSONObject(0).getString("type").equals("deepseek_web_search"));
        check(rich.forFlashFeatures(false).model.equals(DeepSeekClient.FLASH));
        check(new DeepSeekClient.Options(DeepSeekClient.PRO, false, "x", false).forFlashFeatures(false).model.equals(DeepSeekClient.PRO));
        check(new DeepSeekClient.Options(DeepSeekClient.PRO, false, "x", false).forFlashFeatures(true).model.equals(DeepSeekClient.FLASH));
        JSONObject cont = DeepSeekClient.request(prefix, rich, true);
        check(cont.getJSONObject("thinking").getString("type").equals("disabled") && !cont.has("tools"));

        check(DeepSeekClient.purpose("a.pdf", "application/pdf").equals("rich_layout_recognition"));
        check(DeepSeekClient.purpose("a.docx", "").equals("rich_layout_recognition"));
        check(DeepSeekClient.purpose("a.png", "image/png").equals("user_data"));
        check(DeepSeekClient.purpose("a.txt", "text/plain").equals("user_data"));
        DeepSeekClient.Balance balance = DeepSeekClient.parseBalance(new JSONObject("{\"is_available\":true,\"balance_infos\":[{\"currency\":\"CNY\",\"total_balance\":\"110.00\",\"granted_balance\":\"10.00\",\"topped_up_balance\":\"100.00\"}]}"));
        check(balance.available && balance.summary.startsWith("CNY 110.00"));
        check(balance.total.equals("¥110.00"));
        DeepSeekClient.Balance mixed = DeepSeekClient.parseBalance(new JSONObject("{\"is_available\":false,\"balance_infos\":[{\"currency\":\"CNY\",\"total_balance\":\"0.00\"},{\"currency\":\"USD\",\"total_balance\":\"1.50\"}]}"));
        check(!mixed.available && mixed.total.equals("¥0.00 / $1.50"));
        check(DeepSeekClient.parseBalance(new JSONObject("{\"is_available\":true}")).total.equals("无余额信息"));
    }

    private static void searchContinuation() throws Exception {
        Conversation source = Conversation.importSnapshot(SOURCE);
        JSONArray calls = new JSONArray().put(new JSONObject().put("index", 0).put("calls", new JSONArray().put(
                new JSONObject().put("kind", "web_search").put("signature", "opaque-test-value"))));
        JSONArray citations = new JSONArray().put(new JSONObject().put("type", "url_citation"));
        Conversation selected = source.finishAssistant("3", new Conversation.Reply("partial result", "private reasoning", "length",
                citations, calls, DeepSeekClient.FLASH), "length", false);
        // Continue branch B even though the current head is on branch A.
        check(selected.head().equals("2") && selected.usedTools("3"));
        expect(IllegalArgumentException.class, () -> selected.requestMessages("3", true, true));
        expect(IllegalArgumentException.class, () -> selected.addContinuationTurn("1"));
        Conversation follow = selected.addContinuationTurn("3");
        String user = follow.head();
        check(follow.path(user).equals(Arrays.asList("1", "3", user)) && follow.role(user).equals("user"));
        check(follow.draft().equals("unsent") && follow.content("3").equals("partial result") && follow.status("3").equals("length"));
        check(follow.annotations("3").toString().equals(citations.toString()));
        JSONArray wire = follow.requestMessages(user, false, false);
        check(wire.length() == 3 && wire.getJSONObject(0).getString("content").equals("root"));
        JSONObject previous = wire.getJSONObject(1);
        check(previous.getString("role").equals("assistant") && previous.getString("content").equals("partial result"));
        check(previous.getJSONArray("server_tool_calls").toString().equals(calls.toString()));
        check(!wire.toString().contains("prefix") && !wire.toString().contains("branch A"));
        check(previous.getString("reasoning_content").equals("private reasoning"));
        check(wire.getJSONObject(2).getString("role").equals("user") && wire.getJSONObject(2).getString("content").equals(follow.content(user)));
        check(follow.content(user).contains("继续"));
        JSONObject body = DeepSeekClient.request(wire, PLAIN, false);
        check(body.getString("model").equals(DeepSeekClient.FLASH) && !body.has("tools"));
        check(!previous.has("annotations") && !previous.has("observed_tool_event"));
        Conversation reply = follow.addAssistant(user);
        check(reply.parent(reply.head()).equals(user) && reply.content("3").equals("partial result"));
        // An observed search in an interrupted stream is sufficient to avoid an invalid prefix request.
        Conversation stopped = source.finishAssistant("3", new Conversation.Reply("partial", "", null,
                null, null, DeepSeekClient.FLASH, true), "stopped", false);
        Conversation reopened = Conversation.load(stopped.serialize());
        check(reopened.usedTools("3"));
        expect(IllegalArgumentException.class, () -> reopened.requestMessages("3", false, true));
        Conversation retry = reopened.addContinuationTurn("3");
        JSONArray afterStop = retry.requestMessages(retry.head(), false, false);
        check(afterStop.getJSONObject(1).getString("content").equals("partial") && !afterStop.getJSONObject(1).has("server_tool_calls"));
        previous.getJSONArray("server_tool_calls").getJSONObject(0).put("index", 99);
        check(follow.serverToolCalls("3").toString().equals(calls.toString()));
    }

    private static void replayHistory() throws Exception {
        Conversation tree = Conversation.importSnapshot(SOURCE).addUser("3", "new", null);
        String user = tree.head();
        tree = tree.addAssistant(user);
        String first = tree.head();
        tree = tree.finishAssistant(first, new Conversation.Reply("a", " first ", null, null, null, null), "stopped", false);
        JSONArray prefix = tree.requestMessages(first, false, true);
        JSONObject last = prefix.getJSONObject(3);
        check(last.getBoolean("prefix") && !last.has("reasoning_content"));
        tree = tree.finishAssistant(first, new Conversation.Reply("b", "", "stop", null, null, null), "done", true);
        tree = tree.addAssistant(user);
        String second = tree.head();
        JSONArray calls = new JSONArray().put(new JSONObject().put("reasoning_content", "step1"))
                .put(new JSONObject().put("reasoning_content", "step2").put("signature", "opaque"));
        tree = tree.finishAssistant(second, new Conversation.Reply("other", "step1step2end", "stop", null,
                calls, DeepSeekClient.FLASH, true, 10), "done", false);
        tree = Conversation.load(tree.serialize());
        Conversation follow = tree.addUser(first, "next", null);
        DeepSeekClient.Options search = new DeepSeekClient.Options(DeepSeekClient.FLASH, true, "high", true);
        JSONObject body = DeepSeekClient.request(follow.requestMessages(follow.head(), false, false), search, false);
        JSONArray wire = body.getJSONArray("messages");
        check(body.has("tools") && !wire.getJSONObject(1).has("reasoning_content"));
        check(wire.getJSONObject(3).getString("reasoning_content").equals(" first "));
        check(wire.getJSONObject(3).getString("content").equals("ab") && !wire.toString().contains("step1"));
        Conversation edited = follow.addUser("3", "edited", null);
        check(edited.requestMessages(edited.head(), false, false).length() == 3);
        follow = edited.addUser(second, "next", null);
        wire = follow.requestMessages(follow.head(), false, false);
        check(wire.getJSONObject(3).getString("reasoning_content").equals("end"));
        check(wire.getJSONObject(3).getJSONArray("server_tool_calls").toString().equals(calls.toString()));
        check(!wire.toString().contains(" first "));
        long chars = follow.validateForSend(follow.head(), false);
        JSONObject legacy = new JSONObject(follow.serialize());
        JSONArray rows = legacy.getJSONArray("messages");
        JSONObject reply = null;
        for (int i = 0; i < rows.length(); i++)
            if (rows.getJSONObject(i).getString("id").equals(second)) reply = rows.getJSONObject(i);
        reply.remove("replay_start");
        check(Conversation.load(legacy.toString()).validateForSend(follow.head(), false) == chars);
        check(Conversation.load(legacy.toString()).requestMessages(follow.head(), false, false)
                .getJSONObject(3).getString("reasoning_content").equals("end"));
        reply.put("reasoning", "step1step2").put("replay_start", 10);
        check(Conversation.load(legacy.toString()).requestMessages(follow.head(), false, false)
                .getJSONObject(3).getString("reasoning_content").isEmpty());
        reply.remove("reasoning");
        reply.remove("replay_start");
        Conversation old = Conversation.load(legacy.toString());
        check(old.validateForSend(follow.head(), false) == chars - Pricing.estimateTokens("end"));
        check(!old.requestMessages(follow.head(), false, false).getJSONObject(3).has("reasoning_content"));
    }

    private static class Collect implements DeepSeekClient.Listener {
        int replayStart = -1;
        @Override public void onReplayStart(int offset) { replayStart = offset; }
        final List<String> text = new ArrayList<>();
        final List<String> reasoning = new ArrayList<>();
        final List<String> events = new ArrayList<>();
        @Override public void onReasoning(String delta) { reasoning.add(delta); }
        @Override public void onText(String delta) { text.add(delta); }
        @Override public void onToolEvent(JSONObject event) { events.add(event.optString("type")); }
    }

    private static void streaming() throws Exception {
        String textEvent = "data: {\"choices\":[{\"delta\":{\"content\":\"hello\"}}]}\r\n\r\n";
        String thinkEvent = "data: {\"choices\":[{\"delta\":{\"reasoning_content\":\"hmm\",\"content\":null}}]}\n\n";
        String toolEvent = "data: {\"choices\":[{\"delta\":{},\"server_tool_event\":{\"type\":\"call_started\",\"step\":0}}]}\n\n";
        String finalEvent = "data: {\"choices\":[{\"finish_reason\":\"stop\",\"delta\":{\"annotations\":[{\"type\":\"url_citation\"}],\"server_tool_calls\":[{\"index\":0}]}}]}\n\n";
        String usageEvent = "data: {\"choices\":[],\n"
                + "data: \"usage\":{\"prompt_cache_hit_tokens\":2,\"prompt_cache_miss_tokens\":7,\"completion_tokens\":3,\"completion_tokens_details\":{\"reasoning_tokens\":1}}}\n\n";
        Collect seen = new Collect();
        DeepSeekClient.Result result = DeepSeekClient.readStream(new StringReader(": keepalive\n\n" + thinkEvent + toolEvent
                + textEvent + finalEvent + usageEvent + "data: [DONE]\n\n"), new AtomicBoolean(), seen);
        check(result.text.equals("hello") && seen.text.equals(Arrays.asList("hello")) && result.finishReason.equals("stop"));
        check(result.reasoning.equals("hmm") && seen.reasoning.equals(Arrays.asList("hmm")));
        check(seen.events.equals(Arrays.asList("call_started")));
        check(result.annotations.length() == 1 && result.serverToolCalls.length() == 1);
        Collect steps = new Collect();
        String boundary = toolEvent.replace("call_started", "step_reasoning_done");
        DeepSeekClient.Result multi = DeepSeekClient.readStream(new StringReader(thinkEvent + boundary
                + thinkEvent + boundary + thinkEvent + finalEvent + "data: [DONE]"), new AtomicBoolean(), steps);
        check(steps.replayStart == 6 && multi.reasoning.substring(steps.replayStart).equals("hmm"));
        check(result.usage.cachedInput == 2 && result.usage.uncachedInput == 7 && result.usage.output == 3 && result.usage.reasoning == 1);
        check(DeepSeekClient.readStream(new StringReader(textEvent + "data: [DONE]"), new AtomicBoolean(), new Collect()).usage == null);
        try {
            DeepSeekClient.readStream(new StringReader(thinkEvent + textEvent), new AtomicBoolean(), new Collect());
            throw new AssertionError("Expected interruption");
        } catch (DeepSeekClient.Interrupted partial) {
            check(partial.text.equals("hello") && partial.reasoning.equals("hmm"));
        }
        AtomicBoolean cancelled = new AtomicBoolean();
        expect(IOException.class, () -> DeepSeekClient.readStream(new StringReader(textEvent + textEvent + "data: [DONE]\n\n"), cancelled,
                new Collect() { @Override public void onText(String d) { cancelled.set(true); } }));
        expect(IOException.class, () -> DeepSeekClient.readStream(new StringReader("data: {\"error\":{}}\n\n"), new AtomicBoolean(), new Collect()));

        DeepSeekClient.Call alreadyCancelled = new DeepSeekClient.Call();
        alreadyCancelled.cancel();
        JSONArray one = new JSONArray().put(new JSONObject().put("role", "user").put("content", "x"));
        expect(IOException.class, () -> alreadyCancelled.chat("test-key-only", one, PLAIN, false, new Collect()));
        expect(IllegalStateException.class, () -> alreadyCancelled.chat("test-key-only", one, PLAIN, false, new Collect()));
        DeepSeekClient.Call invalid = new DeepSeekClient.Call();
        expect(IllegalArgumentException.class, () -> invalid.chat("x\r\n\r\n", one, PLAIN, false, new Collect()));
    }

    private static void check(boolean ok) { if (!ok) throw new AssertionError(); }
    private interface Action { void run() throws Exception; }
    private static void expect(Class<? extends Exception> type, Action action) throws Exception {
        try { action.run(); }
        catch (Exception error) { if (type.isInstance(error)) return; throw error; }
        throw new AssertionError("Expected " + type.getSimpleName());
    }
}
