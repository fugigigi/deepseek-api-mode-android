package local.apk2.apimode;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Read-only adapter for the exact host build checked by Build-ApiMode.ps1. */
public final class HostSnapshot {
    private static final String NOT_READY = "Conversation is still loading";

    private HostSnapshot() {}

    /** True when reading failed only because the host has not finished loading the conversation. */
    public static boolean notReady(Throwable error) {
        return error instanceof IllegalStateException && NOT_READY.equals(error.getMessage());
    }

    public static Conversation read(Object component, String title) throws ReflectiveOperationException, JSONException {
        if (component == null || !"wk2".equals(component.getClass().getName())) throw new IllegalArgumentException("Unsupported session");
        Object session = getter(component, "Y");
        if (session == null) throw new IllegalArgumentException("No session");
        String source = (String) getter(session, "n");
        Integer head = (Integer) getter(session, "D");
        List<?> visible = (List<?>) getter(session, "C");
        if (source == null || source.isEmpty() || head == null || visible == null || visible.isEmpty()) {
            throw new IllegalStateException(NOT_READY);
        }

        Class<?> rowClass = Class.forName("zr", false, component.getClass().getClassLoader());
        Method id = rowClass.getMethod("w");
        Method parent = rowClass.getMethod("y");
        Method role = rowClass.getMethod("C");
        Method text = rowClass.getMethod("j");
        Method files = rowClass.getMethod("p");
        Map<Integer, Object> byId = new HashMap<>();
        for (Object row : visible) {
            int messageId = (Integer) id.invoke(row);
            if (messageId > 0 && byId.put(messageId, row) != null) throw new IllegalArgumentException("Duplicate message ID");
        }
        List<Object> selected = new ArrayList<>();
        Set<Integer> seen = new HashSet<>();
        for (Integer cursor = head; cursor != null && cursor != Integer.MIN_VALUE;) {
            Object row = byId.get(cursor);
            // The host loads the whole history at once; a missing parent means it is still arriving.
            if (row == null) throw new IllegalStateException(NOT_READY);
            if (!seen.add(cursor)) throw new IllegalArgumentException("Cyclic visible branch");
            selected.add(row);
            cursor = (Integer) parent.invoke(row);
        }
        if (selected.isEmpty()) throw new IllegalStateException(NOT_READY);
        Collections.reverse(selected);

        // No length limit here: long conversations are imported whole and trimmed per request.
        JSONArray rows = new JSONArray();
        for (Object row : selected) {
            int messageId = (Integer) id.invoke(row);
            Integer parentId = (Integer) parent.invoke(row);
            boolean root = parentId == null || parentId == Integer.MIN_VALUE;
            String kind = (String) role.invoke(row);
            String wireRole;
            if ("USER".equals(kind)) wireRole = "user";
            else if ("ASSISTANT".equals(kind)) wireRole = "assistant";
            else throw new IllegalArgumentException("Unsupported role in visible branch");
            String content = (String) text.invoke(row);
            List<?> refs = (List<?>) files.invoke(row);
            JSONArray attachments = new JSONArray();
            if (refs != null) for (int i = 0; i < refs.size(); i++) {
                attachments.put(new JSONObject().put("name", "Attachment " + (i + 1)));
            }
            rows.put(new JSONObject().put("id", Integer.toString(messageId))
                    .put("parent", root ? JSONObject.NULL : parentId.toString())
                    .put("role", wireRole).put("content", content).put("attachments", attachments));
        }
        return Conversation.importSnapshot(new JSONObject().put("schema", 1).put("source", source)
                .put("title", title != null && !title.trim().isEmpty() ? title : fallbackTitle(rows)).put("head", head.toString()).put("partial", true)
                .put("messages", rows).toString());
    }

    private static String fallbackTitle(JSONArray rows) throws JSONException {
        String first = rows.getJSONObject(0).getString("content").trim().replace('\n', ' ');
        return first.isEmpty() ? "未命名会话" : first.substring(0, Math.min(48, first.length()));
    }

    private static Object getter(Object instance, String name) throws ReflectiveOperationException {
        return instance.getClass().getMethod(name).invoke(instance);
    }
}
