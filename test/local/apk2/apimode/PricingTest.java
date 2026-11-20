package local.apk2.apimode;

import java.util.Calendar;
import java.util.List;
import java.util.TimeZone;
import org.json.JSONArray;
import org.json.JSONObject;

/** Price math, token estimates, the context window, latest_reminder and request options. */
public final class PricingTest {
    public static void main(String[] args) throws Exception {
        pricing();
        reminders();
        windows();
        requestOptions();
        System.out.println("PASS: pricing, token estimates, latest_reminder, context window and request options");
    }

    private static void pricing() {
        check(Pricing.estimateTokens("") == 0 && Pricing.estimateTokens(null) == 0);
        check(Pricing.estimateTokens("中文字") == 2);             // 3 × 0.6 = 1.8
        check(Pricing.estimateTokens("abcdefghij") == 3);         // 10 × 0.3
        // 2026-11-20 is a Friday: 10:00 peak, 13:00 lunch, 20:00 evening, Saturday 10:00 off-peak.
        check(Pricing.peak(beijing(2026, 11, 20, 10)) && !Pricing.peak(beijing(2026, 11, 20, 13)));
        check(!Pricing.peak(beijing(2026, 11, 20, 20)) && !Pricing.peak(beijing(2026, 11, 21, 10)));
        check(Pricing.peak(beijing(2026, 11, 20, 17)) && !Pricing.peak(beijing(2026, 11, 20, 18)));
        // flash peak: 150k miss input × ¥2/M + 8192 output × ¥8/M.
        close(Pricing.maxCost(DeepSeekClient.FLASH, 150_000, 8_192, true), 0.3 + 0.065536);
        close(Pricing.maxCost(DeepSeekClient.FLASH, 150_000, 8_192, false), (0.3 + 0.065536) / 2);
        close(Pricing.maxCost(DeepSeekClient.PRO, 1_000_000, 0, true), 9.0);
        close(Pricing.actualCost(DeepSeekClient.FLASH, 1_000_000, 1_000_000, 1_000_000, true), 0.04 + 2 + 8);
        close(Pricing.actualCost(DeepSeekClient.PRO, 1_000_000, 0, 0, false), 0.15);
        check(Pricing.yuan(0.3655).equals("¥0.37") && Pricing.yuan(0.0123).equals("¥0.012") && Pricing.yuan(0).equals("¥0.000"));
        check(Pricing.yuan(0.0004).equals("<¥0.001"));
        check(Pricing.tokens(8_000).equals("8,000 token") && Pricing.tokens(152_000).equals("15.2 万 token"));
        check(Pricing.defaultOutput(false, "high") == 8_192 && Pricing.defaultOutput(true, "high") == 65_536
                && Pricing.defaultOutput(true, "max") == 131_072);
        check(Pricing.contextBudget(65_536) == 1_000_000 - 65_536 - 64_000);
    }

    private static void reminders() throws Exception {
        long friday = beijing(2026, 11, 20, 10);
        TimeZone saved = TimeZone.getDefault();
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Shanghai"));
        try {
            check(Conversation.reminder(friday).equals("2026-11-20,星期五,,App,中文"));
            Conversation.clock = () -> friday;
            Conversation c = Conversation.create("").addUser(null, "今天几号？", null);
            String user = c.head();
            JSONArray wire = c.requestMessages(user, false, false);
            check(wire.length() == 2 && wire.getJSONObject(0).getString("role").equals("latest_reminder")
                    && wire.getJSONObject(0).getString("content").equals("2026-11-20,星期五,,App,中文")
                    && wire.getJSONObject(1).getString("role").equals("user"));
            // Replayed unchanged on a later day, and placed before each prompt it belongs to.
            Conversation.clock = () -> friday + 86_400_000L;
            Conversation done = c.addAssistant(user);
            done = done.finishAssistant(done.head(), new Conversation.Reply("20 号", "", "stop", null, null, DeepSeekClient.FLASH), "done", false);
            Conversation next = done.addUser(done.head(), "明天呢？", null);
            wire = next.requestMessages(next.head(), false, false);
            check(wire.length() == 5 && wire.getJSONObject(0).getString("content").startsWith("2026-11-20")
                    && wire.getJSONObject(2).getString("role").equals("assistant")
                    && wire.getJSONObject(3).getString("content").startsWith("2026-11-21,星期六")
                    && wire.getJSONObject(4).getString("role").equals("user"));
            // Prefix continuation goes to the beta endpoint without reminders.
            JSONArray prefix = done.requestMessages(done.head(), false, true);
            for (int i = 0; i < prefix.length(); i++) check(!prefix.getJSONObject(i).getString("role").equals("latest_reminder"));
            // Imported rows carry no reminder.
            String source = "{\"schema\":1,\"source\":\"s\",\"title\":\"t\",\"head\":\"1\",\"messages\":[{\"id\":\"1\",\"parent\":null,\"role\":\"user\",\"content\":\"q\"}]}";
            check(Conversation.importSnapshot(source).requestMessages("1", false, false).length() == 1);
        } finally {
            TimeZone.setDefault(saved);
            Conversation.clock = System::currentTimeMillis;
        }
    }

    private static void windows() throws Exception {
        // Ten turns of about 600 tokens each (1,000 CJK characters).
        String body = new String(new char[1000]).replace('\0', '长');
        Conversation c = Conversation.create("");
        String parent = null;
        for (int i = 0; i < 10; i++) {
            c = c.addUser(parent, body + i, null);
            String user = c.head();
            c = c.addAssistant(user);
            c = c.finishAssistant(c.head(), new Conversation.Reply(body, "", "stop", null, null, DeepSeekClient.FLASH), "done", false);
            parent = c.head();
        }
        c = c.addUser(parent, "最后的问题", null);
        String head = c.head();
        long whole = c.validateForSend(head, false);
        Conversation.Window all = c.contextWindow(head, false, whole);
        check(!all.truncated() && all.tokens == whole && all.keptTurns == 11 && all.totalTurns == 11);

        // Half the budget: the window starts at a user row and keeps the newest turns within 70%.
        long budget = whole / 2;
        Conversation.Window half = c.contextWindow(head, false, budget);
        check(half.truncated() && half.tokens <= budget * 0.7 + 1 && half.keptTurns < 11 && half.totalTurns == 11);
        check(c.role(half.from).equals("user"));
        JSONArray wire = c.requestMessages(head, true, false, half.from);
        int users = 0;
        for (int i = 0; i < wire.length(); i++) if (wire.getJSONObject(i).getString("role").equals("user")) users++;
        check(users == half.keptTurns && wire.getJSONObject(wire.length() - 1).getString("content").equals("最后的问题"));
        // A confirmed start is reused while it still fits, so the next request shares its prefix.
        Conversation stored = c.withContextFrom(half.from);
        Conversation more = stored.addAssistant(head);
        more = more.finishAssistant(more.head(), new Conversation.Reply("ok", "", "stop", null, null, DeepSeekClient.FLASH), "done", false);
        more = more.addUser(more.head(), "再问一句", null);
        Conversation.Window reused = more.contextWindow(more.head(), false, budget);
        check(half.from.equals(reused.from));
        // When the stored start no longer fits, a new one is chosen.
        Conversation.Window moved = more.contextWindow(more.head(), false, half.tokens / 2);
        check(moved.truncated() && !moved.from.equals(half.from));
        // The latest prompt alone must fit.
        Conversation full = c;
        expectArgument(() -> full.contextWindow(head, false, 3), "Latest turn too large");
        // Files outside the window are neither uploaded nor counted.
        List<Conversation.Attachment> file = java.util.Collections.singletonList(new Conversation.Attachment("a.pdf", "application/pdf", "content://a", null));
        Conversation withFile = Conversation.create("").addUser(null, "看文件", file);
        String u = withFile.head();
        withFile = withFile.addAssistant(u);
        withFile = withFile.finishAssistant(withFile.head(), new Conversation.Reply(body, "", "stop", null, null, DeepSeekClient.FLASH), "done", false);
        withFile = withFile.addUser(withFile.head(), "下一个问题", null);
        String last = withFile.head();
        check(withFile.pendingUploads(last).size() == 1 && withFile.pendingUploads(last, last).isEmpty());
        check(withFile.hasFiles(last) && !withFile.hasFiles(last, last));
        // The picked size survives saving so sent rows can show it.
        Conversation sized = Conversation.load(Conversation.create("").addUser(null, "x",
                java.util.Collections.singletonList(new Conversation.Attachment("a.pdf", "application/pdf", "content://a", null, 681))).serialize());
        check(sized.attachments(sized.head()).get(0).bytes == 681);

        // A tool continuation keeps the reply it continues.
        Conversation tool = Conversation.create("").addUser(null, body, null);
        String tu = tool.head();
        tool = tool.addAssistant(tu);
        JSONArray calls = new JSONArray().put(new JSONObject().put("type", "search"));
        tool = tool.finishAssistant(tool.head(), new Conversation.Reply(body, "", "length", null, calls, DeepSeekClient.FLASH), "length", false);
        String reply = tool.head();
        tool = tool.addContinuationTurn(reply);
        String cont = tool.head();
        Conversation.Window kept = tool.contextWindow(cont, false, tool.validateForSend(cont, false));
        check(!kept.truncated());
        long withoutFirst = tool.validateForSend(cont, false) - 1;
        // Even when the budget is tight, the window may not start after the continued reply.
        Conversation finalTool = tool;
        expectArgument(() -> finalTool.contextWindow(cont, false, withoutFirst), "Latest turn too large");

        // Prefix continuation keeps the assistant row it continues.
        Conversation pre = c.addAssistant(head);
        pre = pre.finishAssistant(pre.head(), new Conversation.Reply("前半", "", "length", null, null, DeepSeekClient.FLASH), "length", false);
        Conversation.Window prefixWindow = pre.contextWindow(pre.head(), true, budget);
        JSONArray prefixWire = pre.requestMessages(pre.head(), true, true, prefixWindow.from);
        JSONObject tail = prefixWire.getJSONObject(prefixWire.length() - 1);
        check(tail.getString("role").equals("assistant") && tail.getBoolean("prefix"));
    }

    private static void requestOptions() throws Exception {
        JSONArray messages = new JSONArray().put(new JSONObject().put("role", "user").put("content", "hi"));
        DeepSeekClient.Options search = new DeepSeekClient.Options(DeepSeekClient.FLASH, true, "high", true, 16_384);
        JSONObject body = DeepSeekClient.request(messages, search, false);
        check(body.getInt("max_tokens") == 16_384);
        JSONArray tools = body.getJSONArray("tools");
        check(tools.length() == 2 && tools.getJSONObject(0).getString("type").equals("deepseek_web_search")
                && tools.getJSONObject(1).getString("type").equals("deepseek_read_url"));
        check(!DeepSeekClient.request(messages, search, true).has("tools"));
        DeepSeekClient.Options plain = new DeepSeekClient.Options(DeepSeekClient.PRO, true, "max", false);
        check(!DeepSeekClient.request(messages, plain, false).has("max_tokens") && plain.outputBudget() == 131_072);
        check(search.outputBudget() == 16_384 && search.forFlashFeatures(true).maxTokens == 16_384);
        check(plain.forFlashFeatures(true).model.equals(DeepSeekClient.FLASH) && plain.forFlashFeatures(true).effort.equals("max"));

        check(DeepSeekClient.purpose("a.pdf", "application/pdf").equals("rich_layout_recognition"));
        check(DeepSeekClient.purpose("b.docx", "").equals("rich_layout_recognition"));
        check(DeepSeekClient.purpose("c.png", "image/png").equals("user_data"));
        check(DeepSeekClient.purpose("d.csv", "text/csv").equals("user_data"));
        long mib = 1024L * 1024;
        check(DeepSeekClient.maxUploadBytes("c.png", "image/png") == 64 * mib);
        check(DeepSeekClient.maxUploadBytes("a.PDF", "") == 100 * mib);
        check(DeepSeekClient.maxUploadBytes("d.csv", "text/csv") == 32 * mib);
        check(DeepSeekClient.validFileId("file-abc_1") && !DeepSeekClient.validFileId("../x") && !DeepSeekClient.validFileId(null));
    }

    private interface Attempt { Object run() throws Exception; }

    private static void expectArgument(Attempt attempt, String message) throws Exception {
        try { attempt.run(); }
        catch (IllegalArgumentException e) {
            if (message == null || message.equals(e.getMessage())) return;
            throw new AssertionError("Unexpected message: " + e.getMessage());
        }
        throw new AssertionError("Expected IllegalArgumentException");
    }

    private static long beijing(int year, int month, int day, int hour) {
        Calendar c = Calendar.getInstance(TimeZone.getTimeZone("Asia/Shanghai"));
        c.clear();
        c.set(year, month - 1, day, hour, 0, 0);
        return c.getTimeInMillis();
    }

    private static void close(double actual, double expected) {
        if (Math.abs(actual - expected) > 1e-9) throw new AssertionError(actual + " != " + expected);
    }

    private static void check(boolean condition) {
        if (!condition) throw new AssertionError("Check failed");
    }
}
