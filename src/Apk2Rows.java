import android.net.Uri;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import local.apk2.apimode.Conversation;
import org.json.JSONArray;
import org.json.JSONObject;

/** Builds host message rows and attachment objects for local API conversations. */
final class Apk2Rows {
    // jy short-constructor default masks copied from host call sites (tw1 USER, hfc ASSISTANT minus default fragments).
    private static final int USER_MASK = 8355760;
    private static final int ASSISTANT_MASK = 8353664;
    static final String FINISHED = "FINISHED";
    static final String WIP = "WIP";
    static final String INCOMPLETE = "INCOMPLETE";
    static final String FILTERED = "CONTENT_FILTER";

    private Apk2Rows() {}

    static String hostStatus(String local) {
        switch (local) {
            case "done": return FINISHED;
            case "filtered": return FILTERED;
            default: return INCOMPLETE;
        }
    }

    static jy user(int id, Integer parent, String text, List<Object> files) {
        List<?> fragments = (List<?>) (Object) ty1.b(text, files);
        return new jy(id, parent, "USER", now(), false, false, FINISHED, false, 0, Collections.emptyList(),
                null, null, fragments, null, null, null, null, USER_MASK);
    }

    static jy assistant(int id, Integer parent, String status, String reasoning, boolean thinking, String text) {
        List<Object> fragments = new ArrayList<>(2);
        if (thinking || (reasoning != null && !reasoning.isEmpty())) {
            fragments.add(new gia("THINK", 1, reasoning == null ? "" : reasoning, null, Collections.emptyList(), null));
        }
        fragments.add(new zha("RESPONSE", 2, text, Collections.emptyList(), null));
        return new jy(id, parent, "ASSISTANT", now(), false, false, status, false, 0, Collections.emptyList(),
                null, null, fragments, null, null, null, null, ASSISTANT_MASK);
    }

    /** Converts an assistant row to the host's mutable streaming form. */
    static ly live(jy row) { return new ly(row); }

    /** Mutable text holders of a streaming row: [THINK or null, RESPONSE]. */
    static Object[] holders(ly row) {
        Object think = null, response = null;
        for (Object fragment : (List<?>) (Object) row.n) {
            if (fragment instanceof m54) think = ((m54) fragment).d;
            else if (fragment instanceof k54) response = ((k54) fragment).d;
        }
        return new Object[]{think, response};
    }

    static Object thinkSeconds(ly row) {
        for (Object fragment : (List<?>) (Object) row.n) if (fragment instanceof m54) return ((m54) fragment).f;
        return null;
    }

    static void set(Object holder, Object value) {
        if (holder != null) ((wga) holder).j(value);
    }

    static Object attachment(String displayId, String name, long size, Uri uri) {
        return new ls(displayId, hy1.d, name, size, 0.0, 0.0, null, true, false, null, false, null, null, null, null, null,
                uri == null ? null : new kx2(uri, null, null, 26), null);
    }

    static List<Object> attachments(String messageId, List<Conversation.Attachment> files) {
        List<Object> out = new ArrayList<>();
        for (Conversation.Attachment a : files) {
            String displayId = "apk2-attachment:" + messageId + ":" + out.size();
            out.add(attachment(displayId, a.name, a.bytes, a.uri == null ? null : Uri.parse(a.uri)));
        }
        return out;
    }

    /** Appends citations as Markdown links; the stored reply text stays unchanged for later requests. */
    static String display(String content, JSONArray annotations, JSONArray toolCalls) {
        if (annotations == null || annotations.length() == 0) return content;
        StringBuilder refs = new StringBuilder();
        List<String> seen = new ArrayList<>();
        for (int i = 0; i < annotations.length(); i++) {
            JSONObject a = annotations.optJSONObject(i);
            JSONObject cite = a == null ? null : a.optJSONObject("url_citation");
            String url = cite == null ? null : cite.optString("url", null);
            if (url == null || seen.contains(url) || !url.matches("(?i)https?://\\S+")) continue;
            seen.add(url);
            String title = cite.optString("title", url).replace("[", "(").replace("]", ")");
            refs.append('\n').append(seen.size()).append(". [").append(title).append("](").append(url.replace(")", "%29")).append(')');
        }
        return seen.isEmpty() ? content : content + "\n\n---\n**参考来源**" + refs;
    }

    private static double now() { return System.currentTimeMillis() / 1000.0; }
}
