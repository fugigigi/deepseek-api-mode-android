package local.apk2.apimode;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Calendar;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.function.LongSupplier;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Immutable local API conversation tree. Every mutation returns a new instance; message order in
 * {@code messages} is creation order and is used for sibling order and host row IDs.
 */
public final class Conversation {
    static final int SCHEMA = 2;
    /** A single prompt may not exceed the context left after the unmeasured margin. */
    private static final long MAX_PROMPT_TOKENS = Pricing.CONTEXT_TOKENS - Pricing.CONTEXT_MARGIN;
    /** A recomputed window keeps this share of the budget so later turns can reuse it and hit the cache. */
    private static final double REFILL = 0.7;
    private static final String[] WEEKDAYS = {"星期日", "星期一", "星期二", "星期三", "星期四", "星期五", "星期六"};
    /** Wall clock for latest_reminder; tests replace it, and null leaves new prompts without one. */
    static LongSupplier clock = System::currentTimeMillis;
    private final JSONObject snapshot;
    private final Map<String, JSONObject> messages;
    private final List<String> order;

    /** A file attached to a user turn. {@code fileId} is set once the Files API accepted it. */
    public static final class Attachment {
        public final String name;
        public final String mime;
        public final String uri;
        public final String fileId;
        /** Size shown on the message row; 0 when unknown (imported or older records). */
        public final long bytes;

        public Attachment(String name, String mime, String uri, String fileId) {
            this(name, mime, uri, fileId, 0);
        }

        public Attachment(String name, String mime, String uri, String fileId, long bytes) {
            this.name = name == null || name.isEmpty() ? "file" : name;
            this.mime = mime == null ? "" : mime;
            this.uri = uri;
            this.fileId = fileId;
            this.bytes = Math.max(bytes, 0);
        }

        JSONObject json() throws JSONException {
            JSONObject out = new JSONObject().put("name", name).put("mime", mime);
            if (uri != null) out.put("uri", uri);
            if (fileId != null) out.put("file_id", fileId);
            if (bytes > 0) out.put("bytes", bytes);
            out.put("state", fileId != null || uri != null ? "ready" : "missing");
            return out;
        }

        static Attachment from(JSONObject json) {
            String state = json.optString("state");
            return new Attachment(json.optString("name"), json.optString("mime"),
                    "missing".equals(state) ? null : json.optString("uri", null),
                    "missing".equals(state) ? null : json.optString("file_id", null), json.optLong("bytes"));
        }

        public boolean missing() { return uri == null && fileId == null; }
        boolean image() { return mime.startsWith("image/"); }
    }

    /** The part of a branch sent with one request. {@code from} is null when the whole branch fits. */
    public static final class Window {
        public final String from;
        public final long tokens;
        public final int keptTurns;
        public final int totalTurns;

        Window(String from, long tokens, int keptTurns, int totalTurns) {
            this.from = from;
            this.tokens = tokens;
            this.keptTurns = keptTurns;
            this.totalTurns = totalTurns;
        }

        public boolean truncated() { return from != null; }
    }

    /** A completed or interrupted assistant reply. */
    public static final class Reply {
        public final String text;
        public final String reasoning;
        public final String finishReason;
        public final JSONArray annotations;
        public final JSONArray serverToolCalls;
        public final String model;
        private final boolean observedToolEvent;
        private final int replayStart;

        public Reply(String text, String reasoning, String finishReason, JSONArray annotations,
                     JSONArray serverToolCalls, String model) {
            this(text, reasoning, finishReason, annotations, serverToolCalls, model, false);
        }

        /** A tool event may arrive even if the stream stops before the final tool-call records. */
        public Reply(String text, String reasoning, String finishReason, JSONArray annotations,
                     JSONArray serverToolCalls, String model, boolean observedToolEvent) {
            this(text, reasoning, finishReason, annotations, serverToolCalls, model, observedToolEvent, -1);
        }

        public Reply(String text, String reasoning, String finishReason, JSONArray annotations,
                     JSONArray serverToolCalls, String model, boolean observedToolEvent, int replayStart) {
            this.replayStart = replayStart;
            this.observedToolEvent = observedToolEvent;
            this.text = text == null ? "" : text;
            this.reasoning = reasoning == null ? "" : reasoning;
            this.finishReason = finishReason;
            this.annotations = annotations;
            this.serverToolCalls = serverToolCalls;
            this.model = model;
        }
    }

    private Conversation(JSONObject snapshot) throws JSONException {
        if (snapshot.getInt("schema") == 1) migrate(snapshot);
        if (snapshot.getInt("schema") != SCHEMA) throw new JSONException("Unsupported snapshot schema");
        this.snapshot = snapshot;
        messages = new HashMap<>();
        order = new ArrayList<>();
        UUID.fromString(snapshot.getString("id"));
        JSONArray rows = snapshot.getJSONArray("messages");
        for (int i = 0; i < rows.length(); i++) {
            JSONObject row = rows.getJSONObject(i);
            String id = row.getString("id");
            String role = row.getString("role");
            if (!role.equals("user") && !role.equals("assistant")) throw new JSONException("Unsupported message role");
            if (id.isEmpty() || messages.put(id, row) != null) throw new JSONException("Duplicate or empty message ID");
            order.add(id);
            row.getString("content");
            if (!row.has("parent")) throw new JSONException("Message is missing its parent field");
            if (!row.isNull("parent")) row.getString("parent");
            if (row.has("attachments")) row.getJSONArray("attachments");
        }
        String head = snapshot.optString("head");
        if (!head.isEmpty() && !messages.containsKey(head)) throw new JSONException("Unknown head message");
    }

    private static void migrate(JSONObject v1) throws JSONException {
        v1.put("schema", SCHEMA);
        if (!v1.has("confirmed")) v1.put("confirmed", false);
        JSONArray rows = v1.getJSONArray("messages");
        for (int i = 0; i < rows.length(); i++) {
            JSONObject row = rows.getJSONObject(i);
            if (!row.has("status")) row.put("status", "done");
        }
    }

    /** Starts an empty API-only chat (opened from the new-chat page). */
    public static Conversation create(String title) throws JSONException {
        return new Conversation(new JSONObject().put("schema", SCHEMA).put("id", UUID.randomUUID().toString())
                .put("source", "").put("title", title == null ? "" : title).put("head", "").put("draft", "")
                .put("partial", false).put("confirmed", false).put("messages", new JSONArray()));
    }

    /** Host input is a read-only copy of already loaded state, never an API credential. */
    public static Conversation importSnapshot(String json) throws JSONException {
        JSONObject input = new JSONObject(json);
        if (input.getInt("schema") != 1) throw new JSONException("Unsupported import schema");
        JSONObject local = new JSONObject();
        local.put("schema", SCHEMA);
        local.put("id", UUID.randomUUID().toString());
        local.put("source", input.getString("source"));
        local.put("title", input.getString("title"));
        local.put("head", input.getString("head"));
        local.put("draft", input.optString("draft", ""));
        local.put("confirmed", false);
        JSONArray rows = input.getJSONArray("messages");
        JSONArray cleanRows = new JSONArray();
        for (int i = 0; i < rows.length(); i++) {
            JSONObject row = rows.getJSONObject(i);
            if (!row.has("parent")) throw new JSONException("Message is missing its parent field");
            JSONObject clean = node(row.getString("id"), row.isNull("parent") ? null : row.getString("parent"),
                    row.getString("role"), row.getString("content")).put("status", "done").put("imported", true);
            JSONArray refs = row.optJSONArray("attachments");
            JSONArray cleanRefs = new JSONArray();
            if (refs != null) for (int j = 0; j < refs.length(); j++) {
                JSONObject ref = refs.getJSONObject(j);
                // No official file IDs, storage paths, credentials or session objects are retained.
                cleanRefs.put(new JSONObject().put("name", ref.getString("name")).put("state", "missing"));
            }
            clean.put("attachments", cleanRefs);
            cleanRows.put(clean);
        }
        local.put("messages", cleanRows);
        local.put("partial", false);
        Conversation result = new Conversation(local);
        local.put("partial", input.optBoolean("partial", false) || !result.allChainsComplete());
        return result;
    }

    public static Conversation load(String json) throws JSONException { return new Conversation(new JSONObject(json)); }
    public String id() { return snapshot.optString("id"); }
    public String source() { return snapshot.optString("source"); }
    public String title() { return snapshot.optString("title"); }
    public String head() { return snapshot.optString("head"); }
    public boolean partial() { return snapshot.optBoolean("partial"); }
    public String draft() { return snapshot.optString("draft"); }
    /** Check all branches, including an API continuation appended to an imported assistant row. */
    public boolean hasApiHistory() {
        for (JSONObject node : messages.values()) {
            if (!node.optBoolean("imported") || node.has("model")) return true;
        }
        return false;
    }

    public boolean confirmed() { return snapshot.optBoolean("confirmed"); }
    /** First message of the window the last confirmed request used, or null for the whole branch. */
    public String contextFrom() { return snapshot.isNull("context_from") ? null : snapshot.optString("context_from", null); }
    public boolean isEmpty() { return order.isEmpty(); }
    /** A fresh API chat gets an ID on entry, before it has anything to save. */
    public boolean hasSnapshotContent() {
        return !isEmpty() || !source().isEmpty() || draft().codePoints().anyMatch(
                c -> !Character.isWhitespace(c) && !Character.isSpaceChar(c));
    }

    public String serialize() { return snapshot.toString(); }
    /** Creation-ordered message IDs. */
    public List<String> order() { return Collections.unmodifiableList(order); }

    public Conversation withDraft(String draft) throws JSONException { return copyWith("draft", draft); }
    public Conversation withConfirmed() throws JSONException { return copyWith("confirmed", true); }
    public Conversation withTitle(String title) throws JSONException { return copyWith("title", title); }
    public Conversation withContextFrom(String from) throws JSONException {
        if (from != null) row(from);
        return copyWith("context_from", from == null ? JSONObject.NULL : from);
    }

    private Conversation copyWith(String key, Object value) throws JSONException {
        return new Conversation(new JSONObject(serialize()).put(key, value));
    }

    // ---- Row accessors (return copies or primitives so callers cannot mutate the tree) ----

    public boolean has(String id) { return id != null && messages.containsKey(id); }
    public String role(String id) { return row(id).optString("role"); }
    public String parent(String id) { JSONObject r = row(id); return r.isNull("parent") ? null : r.optString("parent"); }
    public String content(String id) { return row(id).optString("content"); }
    public String reasoning(String id) { return row(id).optString("reasoning"); }
    /** {@code done}, {@code length}, {@code stopped}, {@code failed} or {@code filtered}. */
    public String status(String id) { return row(id).optString("status", "done"); }
    public boolean imported(String id) { return row(id).optBoolean("imported"); }
    public boolean usedTools(String id) {
        JSONObject message = row(id);
        JSONArray calls = message.optJSONArray("server_tool_calls");
        return message.optBoolean("observed_tool_event") || (calls != null && calls.length() > 0);
    }
    public JSONArray annotations(String id) throws JSONException { return copy(row(id).optJSONArray("annotations")); }
    public JSONArray serverToolCalls(String id) throws JSONException { return copy(row(id).optJSONArray("server_tool_calls")); }

    /** Every Files API ID recorded in this conversation, on any branch. */
    public Set<String> fileIds() {
        Set<String> ids = new LinkedHashSet<>();
        for (String id : order) for (Attachment a : attachments(id)) if (a.fileId != null) ids.add(a.fileId);
        return ids;
    }

    public List<Attachment> attachments(String id) {
        List<Attachment> out = new ArrayList<>();
        JSONArray refs = row(id).optJSONArray("attachments");
        if (refs != null) for (int i = 0; i < refs.length(); i++) {
            JSONObject ref = refs.optJSONObject(i);
            if (ref != null) out.add(Attachment.from(ref));
        }
        return out;
    }

    private JSONObject row(String id) {
        JSONObject r = id == null ? null : messages.get(id);
        if (r == null) throw new IllegalArgumentException("Unknown message");
        return r;
    }

    private static JSONArray copy(JSONArray value) throws JSONException {
        return value == null ? null : new JSONArray(value.toString());
    }

    // ---- Tree navigation ----

    public boolean chainComplete(String head) {
        try { chain(head); return true; }
        catch (IllegalArgumentException e) { return false; }
    }

    private boolean allChainsComplete() {
        if (!messages.containsKey(head())) return false;
        Set<String> checked = new HashSet<>();
        for (String id : messages.keySet()) {
            Set<String> visiting = new HashSet<>();
            while (id != null && !checked.contains(id)) {
                JSONObject row = messages.get(id);
                if (row == null || !visiting.add(id)) return false;
                id = row.isNull("parent") ? null : row.optString("parent");
            }
            checked.addAll(visiting);
        }
        return true;
    }

    private List<JSONObject> chain(String head) {
        if (head == null || head.isEmpty()) throw new IllegalArgumentException("No selected message");
        List<JSONObject> rows = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (String id = head; id != null;) {
            JSONObject row = messages.get(id);
            if (row == null || !seen.add(id)) throw new IllegalArgumentException("Incomplete message branch");
            rows.add(row);
            id = row.isNull("parent") ? null : row.optString("parent");
        }
        Collections.reverse(rows);
        return rows;
    }

    /** IDs on the visible branch from root to {@code head}; empty for a new chat. */
    public List<String> path(String head) {
        List<String> ids = new ArrayList<>();
        if (head == null || head.isEmpty()) return ids;
        for (JSONObject row : chain(head)) ids.add(row.optString("id"));
        return ids;
    }

    /** Messages sharing {@code id}'s parent and role, in creation order (includes {@code id}). */
    public List<String> siblings(String id) {
        String parent = parent(id);
        String role = role(id);
        List<String> out = new ArrayList<>();
        for (String other : order) {
            JSONObject r = messages.get(other);
            String p = r.isNull("parent") ? null : r.optString("parent");
            if (role.equals(r.optString("role")) && (parent == null ? p == null : parent.equals(p))) out.add(other);
        }
        return out;
    }

    /** The newest descendant reached by always following the most recent child. */
    public String leaf(String id) {
        row(id);
        Set<String> seen = new HashSet<>();
        String cursor = id;
        while (seen.add(cursor)) {
            String next = null;
            for (String other : order) {
                JSONObject r = messages.get(other);
                if (!r.isNull("parent") && cursor.equals(r.optString("parent"))) next = other;
            }
            if (next == null) return cursor;
            cursor = next;
        }
        throw new IllegalArgumentException("Cyclic branch");
    }

    public Conversation withHead(String head) throws JSONException {
        chain(head);
        return copyWith("head", head);
    }

    // ---- Request assembly ----

    public List<String> missingAttachments(String head) { return missingAttachments(head, null); }

    /** Imported attachments whose content is unavailable, within the window starting at {@code from}. */
    public List<String> missingAttachments(String head, String from) {
        List<String> names = new ArrayList<>();
        if (head == null || head.isEmpty()) return names;
        for (JSONObject row : window(head, from)) {
            JSONArray refs = row.optJSONArray("attachments");
            if (refs != null) for (int i = 0; i < refs.length(); i++) {
                JSONObject ref = refs.optJSONObject(i);
                if (ref != null && Attachment.from(ref).missing()) names.add(ref.optString("name"));
            }
        }
        return Collections.unmodifiableList(names);
    }

    public boolean hasFiles(String head) { return hasFiles(head, null); }

    public boolean hasFiles(String head, String from) {
        if (head == null || head.isEmpty()) return false;
        for (JSONObject row : window(head, from)) {
            JSONArray refs = row.optJSONArray("attachments");
            if (refs != null) for (int i = 0; i < refs.length(); i++) {
                JSONObject ref = refs.optJSONObject(i);
                if (ref != null && !Attachment.from(ref).missing()) return true;
            }
        }
        return false;
    }

    public List<String[]> pendingUploads(String head) { return pendingUploads(head, null); }

    /** Attachments in the window that still need a Files API upload. Files outside it are not uploaded. */
    public List<String[]> pendingUploads(String head, String from) {
        List<String[]> out = new ArrayList<>();
        for (JSONObject row : window(head, from)) {
            JSONArray refs = row.optJSONArray("attachments");
            if (refs != null) for (int i = 0; i < refs.length(); i++) {
                Attachment a = Attachment.from(refs.optJSONObject(i));
                if (a.fileId == null && a.uri != null) out.add(new String[]{row.optString("id"), Integer.toString(i), a.uri, a.name, a.mime});
            }
        }
        return out;
    }

    /** Rows from {@code from} (inclusive) to {@code head}; the whole branch when {@code from} is null. */
    private List<JSONObject> window(String head, String from) {
        List<JSONObject> rows = chain(head);
        if (from == null) return rows;
        for (int i = 0; i < rows.size(); i++) if (from.equals(rows.get(i).optString("id"))) return rows.subList(i, rows.size());
        throw new IllegalArgumentException("Context window is not on this branch");
    }

    public Conversation withFileId(String messageId, int index, String fileId) throws JSONException {
        JSONObject updated = new JSONObject(serialize());
        JSONArray rows = updated.getJSONArray("messages");
        for (int i = 0; i < rows.length(); i++) {
            JSONObject row = rows.getJSONObject(i);
            if (row.getString("id").equals(messageId)) {
                row.getJSONArray("attachments").getJSONObject(index).put("file_id", fileId).put("state", "ready");
                return new Conversation(updated);
            }
        }
        throw new IllegalArgumentException("Unknown message");
    }

    /**
     * Builds the wire messages for the branch ending at {@code head}, which must be a user message
     * (new reply) or an assistant message when {@code prefix} continues it.
     */
    public JSONArray requestMessages(String head, boolean confirmSkipAttachments, boolean prefix) throws JSONException {
        return requestMessages(head, confirmSkipAttachments, prefix, null);
    }

    /** Same, sending only the window that starts at message {@code from}. */
    public JSONArray requestMessages(String head, boolean confirmSkipAttachments, boolean prefix, String from) throws JSONException {
        return assembleMessages(window(head, from), head, confirmSkipAttachments, prefix, null);
    }

    /** Preflight the whole branch before consent or upload; returns its estimated input tokens. */
    public long validateForSend(String head, boolean prefix) {
        long total = 0;
        for (long cost : costs(chain(head), head, prefix)) total += cost;
        return total;
    }

    /**
     * Chooses the oldest turn that still fits {@code budget} estimated input tokens. The whole branch
     * is used when it fits. Otherwise a previously confirmed start is kept while it fits, so repeated
     * requests share a prefix and hit the cache; a new start leaves room for later turns.
     */
    public Window contextWindow(String head, boolean prefix, long budget) {
        List<JSONObject> rows = chain(head);
        long[] costs = costs(rows, head, prefix);
        int n = rows.size();
        long[] suffix = new long[n + 1];
        for (int i = n - 1; i >= 0; i--) suffix[i] = suffix[i + 1] + costs[i];
        int required = requiredStart(rows);
        if (suffix[required] > budget) throw new IllegalArgumentException("Latest turn too large");
        int start = 0;
        if (suffix[0] > budget) {
            int stored = indexOf(rows, contextFrom());
            if (stored > 0 && stored <= required && isUser(rows.get(stored)) && suffix[stored] <= budget) {
                start = stored;
            } else {
                start = required;
                for (int i = 1; i < required; i++) {
                    if (isUser(rows.get(i)) && suffix[i] <= budget * REFILL) { start = i; break; }
                }
            }
        }
        int total = 0, kept = 0;
        for (int i = 0; i < n; i++) if (isUser(rows.get(i))) { total++; if (i >= start) kept++; }
        return new Window(start == 0 ? null : rows.get(start).optString("id"), suffix[start], kept, total);
    }

    private long[] costs(List<JSONObject> rows, String head, boolean prefix) {
        long[] costs = new long[rows.size()];
        try { assembleMessages(rows, head, true, prefix, costs); }
        catch (JSONException e) { throw new IllegalArgumentException("Invalid conversation history", e); }
        return costs;
    }

    /** The last prompt, plus the reply it continues when the prompt is a tool-reply continuation. */
    private static int requiredStart(List<JSONObject> rows) {
        int last = rows.size() - 1;
        while (last > 0 && !isUser(rows.get(last))) last--;
        if (last > 1 && rows.get(last).optBoolean("continuation") && !isUser(rows.get(last - 1))) {
            for (int i = last - 2; i >= 0; i--) if (isUser(rows.get(i))) return i;
            return 0;
        }
        return Math.max(last, 0);
    }

    private static boolean isUser(JSONObject row) { return "user".equals(row.optString("role")); }

    private static int indexOf(List<JSONObject> rows, String id) {
        if (id == null) return -1;
        for (int i = 0; i < rows.size(); i++) if (id.equals(rows.get(i).optString("id"))) return i;
        return -1;
    }

    /** Tool steps carry their own reasoning. The top-level field carries the remaining suffix. */
    private static String reasoningForReplay(JSONObject row) {
        if (row.isNull("reasoning")) return null;
        String full = row.optString("reasoning");
        int start = row.optInt("replay_start", -1);
        if (start >= 0 && start <= full.length()) return full.substring(start);
        if (full.isEmpty()) return null;
        // Older snapshots only stored display text. Strip steps only if every prefix matches.
        JSONArray steps = row.optJSONArray("server_tool_calls");
        int offset = 0;
        if (steps != null) for (int i = 0; i < steps.length(); i++) {
            JSONObject step = steps.optJSONObject(i);
            Object part = step == null ? null : step.opt("reasoning_content");
            if (!(part instanceof String) || !full.startsWith((String) part, offset)) return full;
            offset += ((String) part).length();
        }
        return full.substring(offset);
    }

    /** Builds the wire messages, or with {@code costs} only validates and estimates each row's input tokens. */
    private JSONArray assembleMessages(List<JSONObject> rows, String head, boolean confirmSkipAttachments, boolean prefix,
                                       long[] costs) throws JSONException {
        if (rows.isEmpty()) throw new IllegalArgumentException("Empty branch");
        String last = rows.get(rows.size() - 1).getString("role");
        if (prefix ? !last.equals("assistant") : !last.equals("user")) throw new IllegalArgumentException("Unexpected branch end");
        if (prefix && usedTools(head)) throw new IllegalArgumentException("Tool replies require a new user turn");
        JSONArray output = new JSONArray();
        for (int index = 0; index < rows.size(); index++) {
            JSONObject row = rows.get(index);
            String content = row.getString("content");
            String role = row.getString("role");
            JSONObject wire = new JSONObject().put("role", role);
            JSONArray refs = row.optJSONArray("attachments");
            List<String> files = new ArrayList<>();
            int missing = 0, images = 0;
            boolean pendingFile = false;
            if (refs != null) for (int i = 0; i < refs.length(); i++) {
                Attachment a = Attachment.from(refs.getJSONObject(i));
                if (!a.missing() && a.image()) images++;
                if (a.fileId != null) files.add(a.fileId);
                else if (a.uri != null) {
                    if (costs == null) throw new IllegalStateException("Attachment has not been uploaded");
                    pendingFile = true;
                }
                else {
                    if (!confirmSkipAttachments) throw new IllegalArgumentException("Attachment confirmation required");
                    missing++;
                }
            }
            if (missing > 0) {
                // Wire-only context. Never present a filename, guessed summary or official ID as file content.
                String notice = "[本地会话提示：本条消息有 " + missing + " 个附件内容不可用。]";
                content = content.isEmpty() ? notice : notice + "\n\n" + content;
            }
            String reasoning = role.equals("assistant") && !(prefix && row.getString("id").equals(head))
                    ? reasoningForReplay(row) : null;
            JSONArray calls = role.equals("assistant") ? row.optJSONArray("server_tool_calls") : null;
            if (calls != null && calls.length() == 0) calls = null;
            // The beta prefix endpoint is not documented to accept latest_reminder; it only continues text.
            String reminder = role.equals("user") && !prefix && !row.isNull("reminder") ? row.optString("reminder", null) : null;
            if (role.equals("user") && files.isEmpty() && !pendingFile && content.isEmpty()) throw new IllegalArgumentException("Empty prompt");
            if (costs != null) {
                costs[index] = 4 + Pricing.estimateTokens(content) + Pricing.estimateTokens(reasoning)
                        + (calls == null ? 0 : Pricing.estimateTokens(calls.toString()))
                        + (reminder == null ? 0 : 4 + Pricing.estimateTokens(reminder)) + images * Pricing.IMAGE_TOKENS;
                continue;
            }
            if (role.equals("user") && !files.isEmpty()) {
                JSONArray parts = new JSONArray();
                for (String file : files) parts.put(new JSONObject().put("type", "file").put("file_id", file));
                if (!content.isEmpty()) parts.put(new JSONObject().put("type", "text").put("text", content));
                wire.put("content", parts);
            } else {
                wire.put("content", content);
            }
            if (reasoning != null) wire.put("reasoning_content", reasoning);
            if (calls != null) wire.put("server_tool_calls", copy(calls));
            // The reminder must come directly before the user message it belongs to.
            if (reminder != null) output.put(new JSONObject().put("role", "latest_reminder").put("content", reminder));
            output.put(wire);
        }
        if (costs == null && prefix) output.getJSONObject(output.length() - 1).put("prefix", true);
        return output;
    }

    // ---- Mutations ----

    /** Creates the visible user turn for a normal continuation, preserving any unrelated composer draft. */
    public Conversation addContinuationTurn(String assistantId) throws JSONException {
        if (!"assistant".equals(role(assistantId))) throw new IllegalArgumentException("Continuation must follow an assistant reply");
        Conversation turn = addUser(assistantId, "请从上一条回复停下的地方继续，避免重复已经给出的内容。", null, false);
        // Marks the turn so a shortened context still carries the reply being continued.
        JSONObject updated = new JSONObject(turn.serialize());
        JSONArray rows = updated.getJSONArray("messages");
        rows.getJSONObject(rows.length() - 1).put("continuation", true);
        return new Conversation(updated);
    }

    /** latest_reminder content: date, weekday, empty location, platform, language. */
    static String reminder(long millis) {
        Calendar now = Calendar.getInstance();
        now.setTimeInMillis(millis);
        return String.format(Locale.ROOT, "%04d-%02d-%02d,%s,,App,中文", now.get(Calendar.YEAR), now.get(Calendar.MONTH) + 1,
                now.get(Calendar.DAY_OF_MONTH), WEEKDAYS[now.get(Calendar.DAY_OF_WEEK) - 1]);
    }

    /** Adds a user turn below {@code parent} (null for the first message) and selects it. */
    public Conversation addUser(String parent, String prompt, List<Attachment> files) throws JSONException {
        return addUser(parent, prompt, files, true);
    }

    private Conversation addUser(String parent, String prompt, List<Attachment> files, boolean fromComposer) throws JSONException {
        if (parent != null) chain(parent);
        boolean hasFiles = files != null && !files.isEmpty();
        if ((prompt == null || prompt.trim().isEmpty()) && !hasFiles) throw new IllegalArgumentException("Empty prompt");
        if (Pricing.estimateTokens(prompt) > MAX_PROMPT_TOKENS) throw new IllegalArgumentException("Prompt too large; shorten it before sending");
        JSONObject updated = new JSONObject(serialize());
        String id = localMessageId();
        // Stamped once at send time and replayed unchanged, so later requests keep the same prefix.
        JSONObject user = node(id, parent, "user", prompt == null ? "" : prompt).put("status", "done");
        if (clock != null) user.put("reminder", reminder(clock.getAsLong()));
        JSONArray refs = new JSONArray();
        if (hasFiles) for (Attachment file : files) refs.put(file.json());
        user.put("attachments", refs);
        updated.getJSONArray("messages").put(user);
        updated.put("head", id);
        if (fromComposer) updated.put("draft", "");
        if (fromComposer && title().isEmpty() && prompt != null) updated.put("title", shortTitle(prompt));
        return new Conversation(updated);
    }

    /** Adds an empty assistant reply below the user message {@code parent}; returns the new tree. */
    public Conversation addAssistant(String parent) throws JSONException {
        if (!"user".equals(role(parent))) throw new IllegalArgumentException("Replies must follow a user message");
        JSONObject updated = new JSONObject(serialize());
        String id = localMessageId();
        updated.getJSONArray("messages").put(node(id, parent, "assistant", "").put("status", "pending"));
        return new Conversation(updated.put("head", id));
    }

    /** Stores a final or interrupted reply in assistant message {@code id}. Appends when continuing. */
    public Conversation finishAssistant(String id, Reply reply, String status, boolean append) throws JSONException {
        if (!"assistant".equals(role(id))) throw new IllegalArgumentException("Not an assistant message");
        JSONObject updated = new JSONObject(serialize());
        JSONArray rows = updated.getJSONArray("messages");
        for (int i = 0; i < rows.length(); i++) {
            JSONObject row = rows.getJSONObject(i);
            if (!row.getString("id").equals(id)) continue;
            row.put("content", append ? row.getString("content") + reply.text : reply.text);
            if (!reply.reasoning.isEmpty() || !append) row.put("reasoning", append ? row.optString("reasoning") + reply.reasoning : reply.reasoning);
            // Beta prefix completion only appends text and preserves the original reasoning boundary.
            if (!append) {
                if (reply.replayStart >= 0) row.put("replay_start", reply.replayStart);
                else row.remove("replay_start");
            }
            if (reply.annotations != null) row.put("annotations", copy(reply.annotations));
            if (reply.serverToolCalls != null) row.put("server_tool_calls", copy(reply.serverToolCalls));
            if (reply.observedToolEvent) row.put("observed_tool_event", true);
            if (reply.model != null) row.put("model", reply.model);
            row.put("status", status);
            return new Conversation(updated);
        }
        throw new IllegalArgumentException("Unknown message");
    }

    /** Removes an assistant reply that never produced text (failed before streaming). */
    public Conversation dropEmptyAssistant(String id) throws JSONException {
        if (!has(id) || !"assistant".equals(role(id)) || !content(id).isEmpty() || !reasoning(id).isEmpty()) return this;
        return dropLeaf(id);
    }

    /** Removes a message without children, e.g. a user turn whose request never started. */
    public Conversation dropLeaf(String id) throws JSONException {
        if (!has(id)) return this;
        for (String other : order) if (id.equals(parentOrNull(other))) return this;
        JSONObject updated = new JSONObject(serialize());
        JSONArray rows = updated.getJSONArray("messages");
        JSONArray kept = new JSONArray();
        for (int i = 0; i < rows.length(); i++) if (!rows.getJSONObject(i).getString("id").equals(id)) kept.put(rows.get(i));
        updated.put("messages", kept);
        if (id.equals(head())) updated.put("head", parent(id) == null ? "" : parent(id));
        return new Conversation(updated);
    }

    private String parentOrNull(String id) {
        JSONObject r = messages.get(id);
        return r == null || r.isNull("parent") ? null : r.optString("parent");
    }

    private String localMessageId() {
        String id;
        do { id = "local-" + UUID.randomUUID(); } while (messages.containsKey(id));
        return id;
    }

    private static String shortTitle(String prompt) {
        String line = prompt.trim().replace('\n', ' ');
        return line.length() <= 40 ? line : line.substring(0, 40) + "…";
    }

    private static JSONObject node(String id, String parent, String role, String content) throws JSONException {
        return new JSONObject().put("role", role).put("content", content).put("id", id)
                .put("parent", parent == null ? JSONObject.NULL : parent);
    }
}
