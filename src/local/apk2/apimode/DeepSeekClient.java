package local.apk2.apimode;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.Reader;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

public final class DeepSeekClient {
    public static final String FLASH = "deepseek-flash";
    public static final String PRO = "deepseek-v4-pro";
    private static final String BASE = "https://api.deepseek.com";
    private static final String BETA = "https://api.deepseek.com/beta";
    private static final int MAX_REPLY_CHARS = 512_000;
    private static final long MIB = 1024L * 1024;

    private DeepSeekClient() {}

    /** Request settings chosen from the composer toggles and API-mode settings. */
    public static final class Options {
        public final String model;
        public final boolean thinking;
        public final String effort;
        public final boolean search;
        /** {@code max_tokens}; 0 leaves it to the API default. */
        public final int maxTokens;

        public Options(String model, boolean thinking, String effort, boolean search) {
            this(model, thinking, effort, search, 0);
        }

        public Options(String model, boolean thinking, String effort, boolean search, int maxTokens) {
            this.model = PRO.equals(model) ? PRO : FLASH;
            this.thinking = thinking;
            this.effort = "low".equals(effort) || "max".equals(effort) ? effort : "high";
            this.search = search;
            this.maxTokens = Math.max(maxTokens, 0);
        }

        /** Web search and uploaded files are documented for deepseek-flash only. */
        public Options forFlashFeatures(boolean files) {
            return (search || files) && !FLASH.equals(model) ? with(FLASH, thinking, search) : this;
        }

        public Options with(String model, boolean thinking, boolean search) {
            return new Options(model, thinking, effort, search, maxTokens);
        }

        /** Output tokens this request may produce, for the context budget and the cost upper bound. */
        public long outputBudget() { return maxTokens > 0 ? maxTokens : Pricing.defaultOutput(thinking, effort); }
    }

    public interface Listener {
        void onReasoning(String delta);
        void onText(String delta);
        /** One {@code server_tool_event} object, e.g. {@code call_started} or {@code call_completed}. */
        void onToolEvent(JSONObject event);
        default void onReplayStart(int offset) { }
        default void onServerToolCalls(JSONArray calls) { }
    }

    public static final class Usage {
        public final long cachedInput;
        public final long uncachedInput;
        public final long output;
        public final long reasoning;

        Usage(JSONObject json) throws JSONException {
            cachedInput = json.getLong("prompt_cache_hit_tokens");
            uncachedInput = json.getLong("prompt_cache_miss_tokens");
            output = json.getLong("completion_tokens");
            JSONObject details = json.optJSONObject("completion_tokens_details");
            reasoning = details == null ? 0 : details.optLong("reasoning_tokens");
            if (cachedInput < 0 || uncachedInput < 0 || output < 0) throw new JSONException("Invalid usage");
        }
    }

    public static final class Result {
        public final String text;
        public final String reasoning;
        public final String finishReason;
        public final Usage usage;
        public final JSONArray annotations;
        public final JSONArray serverToolCalls;

        Result(String text, String reasoning, String finishReason, Usage usage, JSONArray annotations, JSONArray serverToolCalls) {
            this.text = text;
            this.reasoning = reasoning;
            this.finishReason = finishReason;
            this.usage = usage;
            this.annotations = annotations;
            this.serverToolCalls = serverToolCalls;
        }
    }

    /** Thrown when the stream breaks; carries whatever was received so it can be kept as an interrupted reply. */
    public static final class Interrupted extends IOException {
        public final String text;
        public final String reasoning;

        Interrupted(String message, CharSequence text, CharSequence reasoning) {
            super(message);
            this.text = text.toString();
            this.reasoning = reasoning.toString();
        }
    }

    public static final class ApiError extends IOException {
        public final int httpStatus;

        ApiError(int status) {
            super(status == 401 ? "Invalid API key" : status == 402 ? "Insufficient API balance"
                    : status == 429 ? "API rate limit reached" : "DeepSeek API HTTP " + status);
            httpStatus = status;
        }
    }

    public static final class Balance {
        public final boolean available;
        public final String summary;
        /** Total per currency for a settings value slot, e.g. "¥110.00". */
        public final String total;

        Balance(boolean available, String summary, String total) { this.available = available; this.summary = summary; this.total = total; }
    }

    static void checkKey(String apiKey) {
        if (apiKey == null || !apiKey.matches("[A-Za-z0-9_\\-]{8,256}")) throw new IllegalArgumentException("Invalid API key format");
    }

    /** A single cancellable request. */
    public static final class Call {
        private final AtomicBoolean started = new AtomicBoolean();
        private final AtomicBoolean cancelled = new AtomicBoolean();
        private volatile HttpsURLConnection connection;

        public void cancel() {
            cancelled.set(true);
            HttpsURLConnection active = connection;
            if (active != null) active.disconnect();
        }

        public boolean cancelled() { return cancelled.get(); }

        /** Blocking chat completion; {@code prefix} continues the last assistant message via the beta endpoint. */
        public Result chat(String apiKey, JSONArray messages, Options options, boolean prefix, Listener listener)
                throws IOException, JSONException {
            begin(apiKey);
            byte[] body = request(messages, options, prefix).toString().getBytes(StandardCharsets.UTF_8);
            HttpsURLConnection active = open((prefix ? BETA : BASE) + "/chat/completions", apiKey);
            try {
                active.setRequestMethod("POST");
                active.setReadTimeout(120_000);
                active.setDoOutput(true);
                active.setFixedLengthStreamingMode(body.length);
                active.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
                active.setRequestProperty("Accept", "text/event-stream");
                checkCancelled();
                try (OutputStream out = active.getOutputStream()) {
                    checkCancelled();
                    out.write(body);
                }
                checkCancelled();
                int status = active.getResponseCode();
                checkCancelled();
                if (status != 200) throw new ApiError(status);
                String contentType = active.getContentType();
                if (contentType == null || !contentType.toLowerCase(java.util.Locale.ROOT).startsWith("text/event-stream")) {
                    throw new IOException("Unexpected response type");
                }
                try (Reader reader = new InputStreamReader(active.getInputStream(), StandardCharsets.UTF_8)) {
                    return readStream(reader, cancelled, listener);
                }
            } catch (IOException error) {
                // Keep partial output from a broken stream; otherwise report cancellation uniformly.
                if (!(error instanceof Interrupted)) checkCancelled();
                throw error;
            } finally {
                active.disconnect();
                connection = null;
            }
        }

        /** Uploads one file and returns its {@code file_id}. Parsing is synchronous on the server. */
        public String upload(String apiKey, InputStream data, String name, String mime) throws IOException, JSONException {
            begin(apiKey);
            String boundary = "----apk2api" + UUID.randomUUID().toString().replace("-", "");
            String safeName = name.replaceAll("[\\r\\n\"\\\\]", "_");
            String type = mime == null || mime.isEmpty() || mime.contains("\r") || mime.contains("\n") ? "application/octet-stream" : mime;
            // The Files API requires purpose to precede the file part.
            byte[] head = ("--" + boundary + "\r\nContent-Disposition: form-data; name=\"purpose\"\r\n\r\n" + purpose(name, type)
                    + "\r\n--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"" + safeName
                    + "\"\r\nContent-Type: " + type + "\r\n\r\n").getBytes(StandardCharsets.UTF_8);
            byte[] tail = ("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8);
            HttpsURLConnection active = open(BASE + "/files", apiKey);
            try {
                active.setRequestMethod("POST");
                active.setReadTimeout(180_000);
                active.setDoOutput(true);
                active.setChunkedStreamingMode(64 * 1024);
                active.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);
                active.setRequestProperty("Accept", "application/json");
                checkCancelled();
                try (OutputStream out = active.getOutputStream()) {
                    checkCancelled();
                    out.write(head);
                    byte[] buffer = new byte[64 * 1024];
                    long total = 0;
                    long limit = maxUploadBytes(name, type);
                    while (true) {
                        checkCancelled();
                        int n = data.read(buffer);
                        checkCancelled();
                        if (n < 0) break;
                        total += n;
                        if (total > limit) throw new IOException("File too large");
                        out.write(buffer, 0, n);
                    }
                    out.write(tail);
                }
                checkCancelled();
                int status = active.getResponseCode();
                checkCancelled();
                if (status != 200) throw new ApiError(status);
                String id = new JSONObject(readSmall(active.getInputStream())).getString("id");
                if (!validFileId(id)) throw new IOException("Unexpected file ID");
                return id;
            } catch (IOException error) {
                checkCancelled();
                throw error;
            } finally {
                active.disconnect();
                connection = null;
            }
        }

        public Balance balance(String apiKey) throws IOException, JSONException {
            begin(apiKey);
            HttpsURLConnection active = open(BASE + "/user/balance", apiKey);
            try {
                active.setRequestMethod("GET");
                active.setReadTimeout(20_000);
                active.setRequestProperty("Accept", "application/json");
                int status = active.getResponseCode();
                if (status != 200) throw new ApiError(status);
                return parseBalance(new JSONObject(readSmall(active.getInputStream())));
            } finally {
                active.disconnect();
                connection = null;
            }
        }

        /** Deletes an uploaded file. A file that is already gone counts as deleted. */
        public void deleteFile(String apiKey, String fileId) throws IOException {
            if (!validFileId(fileId)) throw new IllegalArgumentException("Unexpected file ID");
            begin(apiKey);
            HttpsURLConnection active = open(BASE + "/files/" + fileId, apiKey);
            try {
                active.setRequestMethod("DELETE");
                active.setReadTimeout(20_000);
                active.setRequestProperty("Accept", "application/json");
                int status = active.getResponseCode();
                if (status != 200 && status != 404) throw new ApiError(status);
            } finally {
                active.disconnect();
                connection = null;
            }
        }

        private void begin(String apiKey) throws IOException {
            if (!started.compareAndSet(false, true)) throw new IllegalStateException("Call already used");
            checkCancelled();
            checkKey(apiKey);
        }

        private HttpsURLConnection open(String url, String apiKey) throws IOException {
            HttpsURLConnection active = (HttpsURLConnection) URI.create(url).toURL().openConnection();
            connection = active;
            if (cancelled.get()) { active.disconnect(); throw new IOException("Request cancelled; usage unknown"); }
            active.setInstanceFollowRedirects(false);
            active.setConnectTimeout(15_000);
            active.setRequestProperty("Authorization", "Bearer " + apiKey);
            return active;
        }

        private void checkCancelled() throws IOException {
            if (cancelled.get()) throw new IOException("Request cancelled; usage unknown");
        }
    }

    static boolean validFileId(String id) { return id != null && id.matches("[A-Za-z0-9_\\-]{1,200}"); }

    /** PDF, Word and PowerPoint use layout parsing so their figures reach the model, as on the web version. */
    static String purpose(String name, String mime) {
        if (mime.startsWith("image/")) return "user_data";
        return document(name, mime) ? "rich_layout_recognition" : "user_data";
    }

    /** Files API limits: images 64 MiB, parsed documents 100 MiB, other files 32 MiB. */
    static long maxUploadBytes(String name, String mime) {
        if (mime.startsWith("image/")) return 64 * MIB;
        return document(name, mime) ? 100 * MIB : 32 * MIB;
    }

    private static boolean document(String name, String mime) {
        String lower = name.toLowerCase(java.util.Locale.ROOT);
        return mime.equals("application/pdf") || lower.endsWith(".pdf") || lower.matches(".*\\.(docx?|pptx?)$")
                || mime.contains("wordprocessingml") || mime.contains("presentationml") || mime.equals("application/msword")
                || mime.equals("application/vnd.ms-powerpoint");
    }

    static Balance parseBalance(JSONObject json) throws JSONException {
        StringBuilder text = new StringBuilder();
        StringBuilder total = new StringBuilder();
        JSONArray infos = json.optJSONArray("balance_infos");
        if (infos != null) for (int i = 0; i < infos.length(); i++) {
            JSONObject info = infos.getJSONObject(i);
            String currency = info.optString("currency");
            if (text.length() > 0) { text.append('\n'); total.append(" / "); }
            text.append(currency).append(' ').append(info.optString("total_balance"))
                    .append("（赠金 ").append(info.optString("granted_balance")).append("，充值 ")
                    .append(info.optString("topped_up_balance")).append('）');
            String symbol = "CNY".equals(currency) ? "¥" : "USD".equals(currency) ? "$" : currency + " ";
            total.append(symbol).append(info.optString("total_balance"));
        }
        boolean available = json.optBoolean("is_available");
        return new Balance(available, (text.length() == 0 ? "无余额信息" : text.toString()) + (available ? "" : "\n当前不可用于 API 调用"),
                total.length() == 0 ? "无余额信息" : total.toString());
    }

    private static String readSmall(InputStream input) throws IOException {
        try (InputStream in = input) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            for (int n; (n = in.read(buffer)) != -1;) {
                if (out.size() + n > 1_000_000) throw new IOException("Response too large");
                out.write(buffer, 0, n);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    static JSONObject request(JSONArray messages, Options options, boolean prefix) throws JSONException {
        JSONObject body = new JSONObject().put("model", options.model).put("messages", messages).put("stream", true)
                .put("stream_options", new JSONObject().put("include_usage", true));
        // Prefix continuation is plain text completion; keep it out of thinking and tool modes.
        boolean thinking = options.thinking && !prefix;
        body.put("thinking", new JSONObject().put("type", thinking ? "enabled" : "disabled"));
        if (thinking) body.put("reasoning_effort", options.effort);
        if (options.maxTokens > 0) body.put("max_tokens", options.maxTokens);
        // One search switch declares both server tools; the model decides whether to search or read a link.
        if (options.search && !prefix) body.put("tools", new JSONArray().put(new JSONObject().put("type", "deepseek_web_search"))
                .put(new JSONObject().put("type", "deepseek_read_url")));
        return body;
    }

    static Result readStream(Reader reader, AtomicBoolean cancelled, Listener listener) throws IOException, JSONException {
        BufferedReader lines = new BufferedReader(reader);
        StringBuilder data = new StringBuilder();
        StringBuilder text = new StringBuilder();
        StringBuilder reasoning = new StringBuilder();
        String finish = null;
        Usage usage = null;
        JSONArray annotations = null;
        JSONArray toolCalls = null;
        while (true) {
            if (cancelled.get()) throw new Interrupted("Request cancelled; usage unknown", text, reasoning);
            String line;
            try { line = lines.readLine(); }
            catch (IOException error) { throw new Interrupted("API stream broke; usage unknown", text, reasoning); }
            if (line != null && !line.isEmpty()) {
                if (line.startsWith("data:")) {
                    if (data.length() != 0) data.append('\n');
                    int start = line.startsWith("data: ") ? 6 : 5;
                    if ((long) data.length() + line.length() - start > 4_000_000) throw new IOException("SSE event too large");
                    data.append(line, start, line.length());
                }
                continue;
            }
            if (data.length() != 0) {
                String value = data.toString();
                data.setLength(0);
                if (value.equals("[DONE]")) return new Result(text.toString(), reasoning.toString(), finish, usage, annotations, toolCalls);
                JSONObject chunk = new JSONObject(value);
                if (chunk.has("error")) throw new Interrupted("DeepSeek sent a stream error", text, reasoning);
                JSONObject reported = chunk.optJSONObject("usage");
                if (reported != null) usage = new Usage(reported);
                JSONArray choices = chunk.optJSONArray("choices");
                if (choices != null && choices.length() != 0) {
                    JSONObject choice = choices.getJSONObject(0);
                    if (!choice.isNull("finish_reason")) finish = choice.getString("finish_reason");
                    JSONObject event = choice.optJSONObject("server_tool_event");
                    JSONObject delta = choice.optJSONObject("delta");
                    if (delta != null) {
                        JSONArray a = delta.optJSONArray("annotations");
                        if (a != null) annotations = a;
                        JSONArray calls = delta.optJSONArray("server_tool_calls");
                        if (calls != null) {
                            toolCalls = calls;
                            listener.onServerToolCalls(calls);
                        }
                        if (event == null) event = delta.optJSONObject("server_tool_event");
                        String r = delta.isNull("reasoning_content") ? null : delta.optString("reasoning_content", null);
                        if (r != null && !r.isEmpty()) {
                            if ((long) reasoning.length() + r.length() > MAX_REPLY_CHARS) throw new Interrupted("API reasoning too large", text, reasoning);
                            reasoning.append(r);
                            listener.onReasoning(r);
                        }
                        String c = delta.isNull("content") ? null : delta.optString("content", null);
                        if (c != null && !c.isEmpty()) {
                            if ((long) text.length() + c.length() > MAX_REPLY_CHARS) throw new Interrupted("API reply too large", text, reasoning);
                            if (cancelled.get()) throw new Interrupted("Request cancelled; usage unknown", text, reasoning);
                            text.append(c);
                            listener.onText(c);
                        }
                    }
                    if (event != null) {
                        if ("step_reasoning_done".equals(event.optString("type"))) listener.onReplayStart(reasoning.length());
                        listener.onToolEvent(event);
                    }
                }
            }
            if (line == null) throw new Interrupted("API stream ended before completion; usage unknown", text, reasoning);
        }
    }
}
