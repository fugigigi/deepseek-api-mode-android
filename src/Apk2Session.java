import android.app.Activity;
import android.app.AlertDialog;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.SystemClock;
import android.provider.OpenableColumns;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import local.apk2.apimode.ApiViews;
import local.apk2.apimode.Conversation;
import local.apk2.apimode.DeepSeekClient;
import local.apk2.apimode.FileCleanup;
import local.apk2.apimode.LocalStore;
import local.apk2.apimode.Pricing;
import local.apk2.apimode.SendPlan;
import local.apk2.apimode.SendState;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * One local API conversation shown inside one host chat screen. All host objects are touched on
 * the main thread; network and storage work runs on {@link ApiViews} executors.
 */
final class Apk2Session {
    final WeakReference<Object> host;
    /** Official session id when API mode was turned on; a different id means the user left. */
    final String boundSource;
    final Object localAt;
    final Object atFlow;
    final Apk2Draft draft;
    private Conversation conv;
    private final Map<String, Integer> hostIds = new HashMap<>();
    private final Map<Integer, String> localIds = new HashMap<>();
    private final Map<String, Object> rows = new HashMap<>();
    private final SendState sends = new SendState();
    private Operation running;
    private AlertDialog confirmation;
    private boolean closed;
    private int nextHostId = 1;

    Apk2Session(Object wk2Host, String boundSource, Conversation conversation) {
        this.host = new WeakReference<>(wk2Host);
        this.boundSource = boundSource;
        this.conv = conversation;
        draft = Apk2Draft.enter((wk2) wk2Host, boundSource);
        at official = ((wk2) wk2Host).Y();
        localAt = new at("apk2-" + conversation.id(), conversation.title(), null, 0.0, 0.0, null, null, 5, false,
                official.d, new rs(null, 7));
        atFlow = dgb.p(localAt);
        for (String id : conversation.order()) addRow(id, hostRow(id));
        refresh();
    }

    boolean isEmpty() { return conv.isEmpty(); }
    boolean generating() { return running != null; }
    boolean busy() { return sends.busy(); }
    Conversation conversation() { return conv; }

    // ---- Host row bookkeeping ----

    private Object hostRow(String id) {
        Integer parent = conv.parent(id) == null ? null : hostIds.get(conv.parent(id));
        int hostId = rowHostId(id);
        if ("user".equals(conv.role(id))) {
            return Apk2Rows.user(hostId, parent, conv.content(id), Apk2Rows.attachments(id, conv.attachments(id)));
        }
        String text = Apk2Rows.display(conv.content(id), safe(() -> conv.annotations(id)), null);
        return Apk2Rows.assistant(hostId, parent, Apk2Rows.hostStatus(conv.status(id)), conv.reasoning(id), false, text);
    }

    private void addRow(String id, Object row) {
        rows.put(id, row);
        ((at) localAt).a((zr) row, true);
    }

    private void replaceRow(String id, Object row) {
        rows.put(id, row);
        ((at) localAt).A((zr) row);
    }

    private void removeRow(String id) {
        Object row = rows.remove(id);
        if (row != null) ((at) localAt).c((zr) row, false);
        Integer hostId = hostIds.remove(id);
        if (hostId != null) localIds.remove(hostId);
    }

    private void refresh() {
        String head = conv.head();
        Integer hostHead = head.isEmpty() ? null : hostIds.get(head);
        ((at) localAt).x(false, hostHead);
    }

    boolean owns(Object row) { return localId(row) != null; }

    String localId(Object zrRow) {
        if (!(zrRow instanceof zr)) return null;
        String id = localIds.get(((zr) zrRow).w());
        return id != null && rows.get(id) == zrRow ? id : null;
    }

    // ---- Sending ----

    /** Plain send, or edited resend when {@code editedUser} is the local id being edited. */
    void send(String text, List<Object> draftFiles, String editedUser, boolean fromComposer) {
        if (busy()) return;
        String parent = editedUser != null ? conv.parent(editedUser) : (conv.head().isEmpty() ? null : conv.head());
        if (parent != null && "assistant".equals(conv.role(parent)) && !"done".equals(conv.status(parent))
                && conv.content(parent).isEmpty()) parent = conv.parent(parent);
        List<Conversation.Attachment> files;
        try { files = draft.files(draftFiles, Apk2Hooks.appContext()); }
        catch (IllegalArgumentException | IllegalStateException e) { return; }
        Conversation next;
        String user;
        try {
            next = conv.addUser(parent, text, files);
            user = next.head();
            next = next.addAssistant(user);
        } catch (Exception e) {
            Apk2Hooks.toast(e.getMessage() != null && e.getMessage().contains("large") ? "这条消息太长，请缩短后再发送" : "请输入内容");
            return;
        }
        Operation op = new Operation(next, next.head(), user, false, true, draft.ticket());
        op.clearComposer = fromComposer;
        confirmThen(op);
    }

    void regenerate(Object assistantRow) {
        String old = localId(assistantRow);
        if (busy() || old == null || !"assistant".equals(conv.role(old))) return;
        String user = conv.parent(old);
        Conversation next = safe(() -> conv.addAssistant(user));
        if (next != null) confirmThen(new Operation(next, next.head(), user, false, false, null));
    }

    void resume(Object assistantRow) {
        String id = localId(assistantRow);
        if (busy() || id == null || !"assistant".equals(conv.role(id))) return;
        if (conv.usedTools(id)) {
            Conversation turn = safe(() -> conv.addContinuationTurn(id));
            if (turn != null) {
                String user = turn.head();
                Conversation next = safe(() -> turn.addAssistant(user));
                if (next != null) {
                    Operation op = new Operation(next, next.head(), user, false, true, null);
                    op.toolContinuation = true;
                    confirmThen(op);
                }
            }
            return;
        }
        Conversation next = safe(() -> conv.withHead(id));
        if (next != null) confirmThen(new Operation(next, id, conv.parent(id), true, false, null));
    }

    void switchBranch(Object row, int target) {
        String id = localId(row);
        if (busy() || id == null) return;
        List<String> siblings = conv.siblings(id);
        if (target < 0 || target >= siblings.size()) return;
        Conversation next = safe(() -> conv.withHead(conv.leaf(siblings.get(target))), null);
        if (next == null) return;
        conv = next;
        refresh();
        persist();
    }

    void beginEdit(Object userRow, String source) {
        String id = localId(userRow);
        if (busy() || id == null || !"user".equals(conv.role(id))) return;
        draft.edit((zr) userRow, source, conv.content(id), conv.attachments(id));
    }

    void stop() {
        if (!busy()) return;
        sends.stop();
        dismissConfirmation();
        if (running != null) {
            interrupt(running, "stopped", Apk2Hooks.isCurrent(this));
            persist();
        }
    }

    void close() { invalidate(true); }

    /** Main thread. Invalidate callbacks before saving or handing the composer back to the host. */
    void invalidate(boolean save) {
        if (closed) return;
        closed = true;
        draft.close();
        sends.close();
        dismissConfirmation();
        if (running != null) interrupt(running, "stopped", false);
        if (save) enqueueSave();
    }

    private void dismissConfirmation() {
        AlertDialog dialog = confirmation;
        confirmation = null;
        if (dialog != null) {
            try { dialog.dismiss(); }
            catch (IllegalArgumentException ignored) { /* The activity already detached its window. */ }
        }
    }

    void share(Object row) {
        String id = localId(row);
        Activity activity = Apk2Hooks.activity();
        if (id == null || activity == null) return;
        Intent send = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, conv.content(id));
        activity.startActivity(Intent.createChooser(send, "分享"));
    }

    private final class Operation {
        final Conversation before = conv;
        final Conversation prepared;
        final String assistant, user;
        final boolean append, newUser;
        final Apk2Draft.Ticket beforeClear;
        Apk2Draft.Ticket cleared;
        volatile boolean observedToolEvent;
        volatile int replayStart = -1;
        volatile JSONArray serverToolCalls;
        boolean toolContinuation, clearComposer;
        final StringBuffer text = new StringBuffer(), reasoning = new StringBuffer();
        volatile Conversation uploaded;
        SendState.Ticket ticket;
        SendPlan plan;
        ly live;
        Object[] holders;
        Operation(Conversation next, String assistant, String user, boolean append, boolean newUser, Apk2Draft.Ticket beforeClear) {
            prepared = next;
            uploaded = next;
            this.assistant = assistant;
            this.user = user;
            this.append = append;
            this.newUser = newUser;
            this.beforeClear = beforeClear;
        }
        String prefixText() { return append ? prepared.content(assistant) : ""; }
        String prefixReasoning() { return append ? prepared.reasoning(assistant) : ""; }
    }

    private boolean current(Operation op) { return sends.owns(op.ticket) && Apk2Hooks.isCurrent(this); }

    private void confirmThen(Operation op) {
        if (!Apk2Hooks.isCurrent(this)) return;
        op.ticket = sends.reserve();
        if (op.ticket == null) return;
        Context context = Apk2Hooks.appContext();
        ApiViews.IO.execute(() -> {
            try (LocalStore store = new LocalStore(context)) {
                String key = store.readKey();
                ApiViews.Prefs prefs = ApiViews.Prefs.read(store);
                ApiViews.MAIN.post(() -> preview(op, key, prefs, context));
            } catch (Exception e) {
                ApiViews.MAIN.post(() -> reject(op, "无法读取 API 设置"));
            }
        });
    }

    private void reject(Operation op, String message) {
        boolean show = current(op);
        sends.release(op.ticket);
        if (show && message != null) ApiViews.toast(Apk2Hooks.appContext(), message);
    }

    private void preview(Operation op, String key, ApiViews.Prefs prefs, Context context) {
        Activity activity = Apk2Hooks.activity();
        if (!current(op) || activity == null || activity.isDestroyed()) { reject(op, null); return; }
        if (key == null) {
            reject(op, "请先保存 DeepSeek API 密钥");
            ApiViews.editKey(activity, null);
            return;
        }
        wk2 w = (wk2) host.get();
        if (w == null) { reject(op, null); return; }
        try {
            op.plan = new SendPlan(op.prepared, op.append ? op.assistant : op.user, op.append,
                    new DeepSeekClient.Options(prefs.model, w.c0().a.c(), prefs.effort, w.c0().a.a(), prefs.maxTokens),
                    op.toolContinuation);
        } catch (IllegalArgumentException e) {
            reject(op, "Latest turn too large".equals(e.getMessage()) ? "这条消息太长，请缩短后再发送"
                    : "无法发送这段上下文，请检查所选对话分支");
            return;
        }
        Runnable accept = () -> {
            if (!current(op) || activity != Apk2Hooks.activity() || activity.isDestroyed()) { reject(op, null); return; }
            if (!sends.approve(op.ticket)) return;
            confirmation = null;
            if (op.beforeClear != null && !op.beforeClear.current()) { reject(op, "草稿已更改，请重新发送"); return; }
            try {
                startReply(op, key, context);
            } catch (RuntimeException e) {
                if (running == op) interrupt(op, "failed", true);
                sends.release(op.ticket);
                if (Apk2Hooks.isCurrent(this)) ApiViews.toast(context, "未能开始发送");
            }
        };
        // A shortened context is always shown once, even in a confirmed conversation.
        if (conv.confirmed() && !prefs.confirmEach && !op.plan.windowChanged) { accept.run(); return; }
        try {
            Runnable cancel = () -> {
                if (!sends.owns(op.ticket) || running == op) return;
                confirmation = null;
                sends.release(op.ticket);
            };
            AlertDialog dialog = ApiViews.confirm(activity, summary(op.plan, prefs.confirmEach), accept, cancel);
            confirmation = dialog;
            dialog.setOnDismissListener(d -> { if (confirmation == dialog) cancel.run(); });
        } catch (RuntimeException e) { reject(op, "无法打开付费确认"); }
    }

    private static String summary(SendPlan plan, boolean confirmEach) {
        DeepSeekClient.Options options = plan.options;
        StringBuilder out = new StringBuilder();
        out.append("本次请求会直接发送到 api.deepseek.com，并按 token 从你的 API 余额扣费。\n\n");
        out.append("模型：").append(options.model).append('\n');
        out.append("深度思考：").append(options.thinking ? "开（" + options.effort + "）" : "关").append('\n');
        out.append("联网搜索：").append(options.search ? "开" : "关").append('\n');
        if (plan.toolContinuation) out.append("根据上条回复在新回合续写，本次不重新搜索。\n");
        out.append("上下文：约 ").append(Pricing.tokens(plan.tokens)).append('\n');
        boolean peak = Pricing.peak(System.currentTimeMillis());
        out.append("按当前上下文估算约 ").append(Pricing.yuan(plan.maxCost(peak))).append(peak ? "（高峰时段）" : "（空闲时段）");
        if (plan.hasFiles) out.append("\n附件解析出的内容未计入估算。");
        out.append("\n实际按用量扣费，以开放平台账单为准。");
        if (plan.window.truncated()) {
            out.append("\n\n对话较长，只带上最近 ").append(plan.window.keptTurns).append(" 轮（共 ")
                    .append(plan.window.totalTurns).append(" 轮）。更早的内容不会发给模型。");
        }
        if (plan.skipped > 0) out.append("\n\n导入的官方附件无法取回，将跳过 ").append(plan.skipped).append(" 个。");
        if (!confirmEach) out.append("\n\n同一会话后续发送不再确认，可在「设置 → API 模式」修改。");
        return out.toString();
    }

    private void startReply(Operation op, String key, Context context) {
        running = op;
        Conversation confirmed = op.prepared.confirmed() ? op.prepared : safe(op.prepared::withConfirmed, op.prepared);
        String from = op.plan.window.from;
        boolean same = from == null ? confirmed.contextFrom() == null : from.equals(confirmed.contextFrom());
        conv = same ? confirmed : safe(() -> confirmed.withContextFrom(from), confirmed);
        op.uploaded = conv;
        if (op.clearComposer) {
            op.cleared = op.beforeClear.clear();
            if (op.cleared == null) throw new IllegalStateException("Draft changed");
        }
        if (op.newUser) addRow(op.user, hostRow(op.user));
        op.live = Apk2Rows.live(Apk2Rows.assistant(rowHostId(op.assistant), hostIds.get(op.user), Apk2Rows.WIP,
                op.prefixReasoning(), op.plan.options.thinking, op.prefixText()));
        if (op.append) replaceRow(op.assistant, op.live); else addRow(op.assistant, op.live);
        refresh();
        ((at) localAt).H(ns.a);
        Apk2Hooks.scroll(host.get());
        op.holders = Apk2Rows.holders(op.live);
        Apk2Hooks.bump();
        if (op.plan.toolContinuation) ApiViews.toast(context, "使用 deepseek-flash 根据上条回复续写，本次不重新搜索");
        else if (op.plan.switchedToFlash) ApiViews.toast(context, "联网搜索和附件仅支持 deepseek-flash，本次已改用该模型");
        ApiViews.NET.execute(() -> run(op, key, context));
    }

    private int rowHostId(String id) {
        Integer existing = hostIds.get(id);
        if (existing != null) return existing;
        int hostId = nextHostId++;
        hostIds.put(id, hostId);
        localIds.put(hostId, id);
        return hostId;
    }

    private void run(Operation op, String key, Context context) {
        StringBuilder progress = new StringBuilder();
        long started = SystemClock.elapsedRealtime();
        long[] lastFrame = {0L}, thoughtFor = {-1L};
        try {
            for (String[] pending : op.plan.pendingUploads()) {
                DeepSeekClient.Call upload = op.ticket.nextCall();
                frame(op, null, "正在上传 " + pending[3] + "…");
                try (InputStream in = context.getContentResolver().openInputStream(Uri.parse(pending[2]))) {
                    if (in == null) throw new java.io.FileNotFoundException(pending[3]);
                    String id = upload.upload(key, in, pending[3], pending[4]);
                    op.uploaded = op.uploaded.withFileId(pending[0], Integer.parseInt(pending[1]), id);
                }
            }
            JSONArray messages = op.plan.messages(op.uploaded);
            frame(op, null, op.prefixText());
            DeepSeekClient.Result result = op.ticket.nextCall().chat(key, messages, op.plan.options, op.plan.prefix,
                    new DeepSeekClient.Listener() {
                @Override public void onReasoning(String delta) { op.reasoning.append(delta); maybeFrame(); }
                @Override public void onReplayStart(int offset) { op.replayStart = offset; }
                @Override public void onServerToolCalls(JSONArray calls) { op.serverToolCalls = calls; }
                @Override public void onText(String delta) {
                    if (thoughtFor[0] < 0 && op.reasoning.length() > 0) thoughtFor[0] = SystemClock.elapsedRealtime() - started;
                    op.text.append(delta);
                    maybeFrame();
                }
                @Override public void onToolEvent(JSONObject event) {
                    op.observedToolEvent = true;
                    String line = describe(event);
                    if (line != null) {
                        progress.append(progress.length() == 0 ? "" : "\n").append(line);
                        maybeFrame();
                    }
                }
                private void maybeFrame() {
                    long now = SystemClock.uptimeMillis();
                    if (now - lastFrame[0] < 60) return;
                    lastFrame[0] = now;
                    String body = op.text.length() == 0 && progress.length() > 0 ? "*" + progress + "*" : op.text.toString();
                    frame(op, op.prefixReasoning() + op.reasoning, op.prefixText() + body);
                }
            });
            String status = "stop".equals(result.finishReason) ? "done"
                    : "content_filter".equals(result.finishReason) ? "filtered" : "length";
            Conversation.Reply reply = new Conversation.Reply(result.text, result.reasoning, result.finishReason,
                    result.annotations, result.serverToolCalls, op.plan.options.model, op.observedToolEvent, op.replayStart);
            float seconds = (thoughtFor[0] < 0 ? SystemClock.elapsedRealtime() - started : thoughtFor[0]) / 1000f;
            ApiViews.MAIN.post(() -> {
                if (!current(op)) return;
                finish(op, reply, status, true);
                if (op.holders[0] != null) Apk2Rows.set(Apk2Rows.thinkSeconds(op.live), seconds);
                String usage = usage(result.usage, op.plan.options.model);
                if (usage != null) ApiViews.toast(context, usage);
                persist();
            });
        } catch (Exception error) {
            ApiViews.MAIN.post(() -> {
                if (!current(op)) return;
                interrupt(op, "failed", true);
                persist();
                ApiViews.toast(context, failure(error));
            });
        }
    }

    private void interrupt(Operation op, String status, boolean updateUi) {
        int replayStart = op.replayStart;
        String text = op.text.toString();
        String reasoning = op.reasoning.toString();
        if (!text.isEmpty() || !reasoning.isEmpty() || op.observedToolEvent || op.serverToolCalls != null) {
            finish(op, new Conversation.Reply(text, reasoning, null, null, op.serverToolCalls, op.plan.options.model,
                    op.observedToolEvent, replayStart), status, updateUi);
            return;
        }
        rollback(op, updateUi);
    }

    private void rollback(Operation op, boolean updateUi) {
        // Restore the exact previous branch, title, and confirmation state (including a failed first send).
        List<String> orphaned = safe(() -> op.plan.orphanedUploads(op.before, op.uploaded));
        if (orphaned != null && !orphaned.isEmpty()) FileCleanup.run(Apk2Hooks.appContext(), orphaned, null);
        conv = safe(() -> op.plan.rollback(op.before, op.uploaded), op.before);
        running = null;
        sends.release(op.ticket);
        if (updateUi) {
            if (op.append) replaceRow(op.assistant, hostRow(op.assistant)); else removeRow(op.assistant);
            if (op.newUser) removeRow(op.user);
            refresh();
            ((at) localAt).I();
            if (op.cleared != null) op.cleared.restore();
            Apk2Hooks.bump();
        }
    }

    private void finish(Operation op, Conversation.Reply reply, String status, boolean updateUi) {
        try {
            conv = op.uploaded.finishAssistant(op.assistant, reply, status, op.append);
            lastActivity = System.currentTimeMillis();
        } catch (Exception e) {
            rollback(op, updateUi);
            if (updateUi) ApiViews.toast(Apk2Hooks.appContext(), "无法保存本次回复");
            return;
        }
        running = null;
        sends.release(op.ticket);
        if (updateUi) {
            Apk2Rows.set(op.holders[0], conv.reasoning(op.assistant));
            Apk2Rows.set(op.holders[1], Apk2Rows.display(conv.content(op.assistant), safe(() -> conv.annotations(op.assistant)), null));
            String hostStatus = Apk2Rows.hostStatus(status);
            ((zr) (Object) op.live).W(hostStatus);
            ((zr) (Object) op.live).V(hostStatus);
            ((at) localAt).I();
            Apk2Hooks.bump();
        }
    }

    private void frame(Operation op, String reasoning, String text) {
        ApiViews.MAIN.post(() -> {
            if (!current(op)) return;
            if (reasoning != null) Apk2Rows.set(op.holders[0], reasoning);
            Apk2Rows.set(op.holders[1], text);
        });
    }

    private static String describe(JSONObject event) {
        String type = event.optString("type");
        JSONObject call = event.optJSONObject("call");
        JSONObject action = call == null ? null : call.optJSONObject("action");
        if (!"call_started".equals(type) || action == null) return null;
        String kind = action.optString("type");
        if ("search".equals(kind)) {
            JSONArray queries = action.optJSONArray("queries");
            StringBuilder q = new StringBuilder();
            if (queries != null) for (int i = 0; i < queries.length() && i < 3; i++) q.append(i == 0 ? "" : "、").append(queries.optString(i));
            return "正在搜索：" + q;
        }
        if ("open_page".equals(kind) || "read_link".equals(kind)) return "正在阅读：" + action.optString("url");
        if ("find_in_page".equals(kind)) return "正在页面中查找：" + action.optString("pattern");
        return null;
    }

    private static String usage(DeepSeekClient.Usage usage, String model) {
        if (usage == null) return null;
        double cost = Pricing.actualCost(model, usage.cachedInput, usage.uncachedInput, usage.output,
                Pricing.peak(System.currentTimeMillis()));
        return "API 用量：输入 " + (usage.cachedInput + usage.uncachedInput) + "（缓存命中 " + usage.cachedInput + "）· 输出 "
                + usage.output + " tokens · 本条约 " + Pricing.yuan(cost);
    }

    private static String failure(Exception error) {
        if (error instanceof DeepSeekClient.ApiError) {
            switch (((DeepSeekClient.ApiError) error).httpStatus) {
                case 400: return "请求被拒绝（400），请检查附件或模型设置";
                case 401: return "API 密钥无效（401）";
                case 402: return "API 余额不足（402）";
                case 413: return "文件过大（413）";
                case 422: return "请求参数无效（422）";
                case 429: return "请求过于频繁（429），请稍后再试";
                default: return "API 请求失败（HTTP " + ((DeepSeekClient.ApiError) error).httpStatus + "）";
            }
        }
        if (error instanceof IllegalStateException && "No API key".equals(error.getMessage())) return "请先保存 DeepSeek API 密钥";
        if (error instanceof IllegalArgumentException) return "上下文过长或内容为空，未发送";
        if (error instanceof java.io.FileNotFoundException) return "无法读取附件";
        return "网络中断，回复未完成";
    }

    // ---- Storage ----

    void persist() { if (!closed) enqueueSave(); }

    void rename(String title) {
        conv = safe(() -> conv.withTitle(title), conv);
        Apk2Rows.set(((at) localAt).g, title);
        Apk2Hooks.bump();
    }

    private long lastActivity;

    private void enqueueSave() {
        long activity = lastActivity;
        Conversation snapshot = conv;
        if (!snapshot.hasSnapshotContent()) return;
        Context context = Apk2Hooks.appContext();
        if (context == null) return;
        ApiViews.IO.execute(() -> {
            try (LocalStore store = new LocalStore(context)) { store.save(snapshot, activity); ApiViews.MAIN.post(Apk2Drawer::reload); } catch (Exception ignored) {}
        });
    }

    // ---- Helpers ----

    interface Attempt<T> { T get() throws Exception; }

    static <T> T safe(Attempt<T> attempt) { return safe(attempt, null); }

    static <T> T safe(Attempt<T> attempt, T fallback) {
        try { return attempt.get(); } catch (Exception e) { return fallback; }
    }

    static String displayName(ContentResolver resolver, Uri uri, String fallback) {
        try (Cursor c = resolver.query(uri, new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE}, null, null, null)) {
            if (c != null && c.moveToFirst() && !c.isNull(0)) return c.getString(0);
        } catch (Exception ignored) {}
        return fallback;
    }

    static long size(ContentResolver resolver, Uri uri) {
        try (Cursor c = resolver.query(uri, new String[]{OpenableColumns.SIZE}, null, null, null)) {
            if (c != null && c.moveToFirst() && !c.isNull(0)) return c.getLong(0);
        } catch (Exception ignored) {}
        return 0;
    }
}
