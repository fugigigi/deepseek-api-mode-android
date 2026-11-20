import android.content.Context;
import android.net.Uri;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.WeakHashMap;
import local.apk2.apimode.Conversation.Attachment;

/** Main-thread composer for one activation. wk2.y/F select its flows while API mode is visible. */
final class Apk2Draft {
    final wga composerFlow = dgb.p(new xm2());
    final wga editFlow = dgb.p(eb7.a);
    private final WeakReference<wk2> host;
    private final String source;
    // Host y12 has Object identity equality. Removed chips can be collected while the chat stays open.
    private final WeakHashMap<y12, Attachment> origins = new WeakHashMap<>();
    private Snapshot beforeEdit;
    private boolean closed;
    private long revision;

    private Apk2Draft(wk2 host, String source) {
        this.host = new WeakReference<>(host);
        this.source = source;
    }

    static Apk2Draft enter(wk2 host, String boundSource) { return new Apk2Draft(host, boundSource); }
    xm2 composer() { return (xm2) composerFlow.getValue(); }
    fb7 editing() { return (fb7) editFlow.getValue(); }

    boolean active() {
        if (closed) return false;
        wk2 screen = host.get();
        at official = screen == null ? null : screen.Y();
        if (screen == null || !source.equals(official == null || official.a == null ? "" : official.a)) close();
        return !closed;
    }

    void close() {
        closed = true;
        origins.clear();
        beforeEdit = null;
    }

    private y12 chip(Attachment value, long size, String modelKey) {
        Uri uri = value.uri == null ? null : Uri.parse(value.uri);
        String chipId = UUID.randomUUID().toString();
        y12 file = new y12(value.name, size, 9, null, uri == null ? null : new kx2(uri, null, null, 26),
                null, null, chipId);
        // The native toolbar indexes attachment readiness by model key, not chat/session id.
        file.i(modelKey).j(new t12((ls) Apk2Rows.attachment(chipId, value.name, size, uri)));
        origins.put(file, value);
        return file;
    }

    y12 add(Uri uri, String name, long size) {
        if (uri == null || !active()) return null;
        y12 file = chip(new Attachment(name, null, uri.toString(), null, size), size, host.get().c0().g());
        composer().a.add(file);
        revision++;
        return file;
    }

    void remove(Object file) {
        if (active() && origins.containsKey(file) && composer().a.remove(file)) revision++;
    }

    void edit(zr row, String editSource, String text, List<Attachment> originals) {
        if (!active()) return;
        // Session validates the row against its own row objects before passing it here.
        String modelKey = host.get().c0().g();
        xm2 next = new xm2();
        next.d(text);
        for (Attachment item : originals) {
            String id = item.fileId;
            // Same wire-id alphabet and length as DeepSeekClient.Call.upload. Never use ls.a
            // (a host placeholder), the chip's UUID, a matching display name or a URI as an id.
            if (id != null && (!id.matches("[A-Za-z0-9_-]{1,200}") || "apk2-local".equals(id) || "null".equals(id))) id = null;
            String uri = item.uri == null || item.uri.isEmpty() || "null".equals(item.uri) ? null : item.uri;
            next.a.add(chip(new Attachment(item.name, item.mime, uri, id, item.bytes), item.bytes, modelKey));
        }
        if (beforeEdit == null) beforeEdit = new Snapshot(this);
        show(next, new db7(row, editSource));
    }

    void cancelEdit() {
        if (active() && beforeEdit != null) leaveEditOrClear();
    }

    private void leaveEditOrClear() {
        Snapshot previous = beforeEdit;
        beforeEdit = null;
        if (previous == null) show(new xm2(), eb7.a);
        else previous.apply(this);
    }

    private void show(xm2 model, fb7 edit) {
        revision++;
        composerFlow.j(model);
        editFlow.j(edit);
    }

    List<Attachment> files(List<?> selected, Context context) {
        if (!active()) throw new IllegalStateException("Draft closed");
        List<Attachment> out = new ArrayList<>();
        for (Object entry : selected) {
            Attachment item = origins.get(entry);
            if (item == null || !composer().a.contains(entry)) throw new IllegalArgumentException("Stale attachment");
            if (item.fileId == null && item.uri != null && item.mime.isEmpty() && context != null) {
                String mime = null;
                try { mime = context.getContentResolver().getType(Uri.parse(item.uri)); }
                catch (SecurityException ignored) { /* Keep the chip so a failed read can be reported. */ }
                item = new Attachment(item.name, mime, item.uri, null, item.bytes);
            }
            out.add(item);
        }
        return out;
    }

    Ticket ticket() { return new Ticket(this, null); }

    /** Includes the host text/selection value, microphone state and ordered chip identities. */
    private static final class Snapshot {
        final Object text, voice;
        final List<Object> files;
        final fb7 edit;
        final Snapshot previous;

        Snapshot(Apk2Draft owner) {
            xm2 model = owner.composer();
            text = model.b.getValue();
            voice = model.c.getValue();
            files = new ArrayList<>(model.a.size());
            for (int i = 0; i < model.a.size(); ++i) files.add(model.a.get(i));
            edit = owner.editing();
            previous = owner.beforeEdit;
        }

        boolean matches(Apk2Draft owner) {
            xm2 model = owner.composer();
            if (model.b.getValue() != text || model.c.getValue() != voice || owner.editing() != edit
                    || model.a.size() != files.size()) return false;
            for (int i = 0; i < files.size(); ++i) if (model.a.get(i) != files.get(i)) return false;
            return true;
        }

        void apply(Apk2Draft owner) {
            xm2 model = new xm2();
            model.b.setValue(text);
            model.c.setValue(voice);
            model.a.addAll(files);
            owner.beforeEdit = previous;
            owner.show(model, edit);
        }
    }

    /** Capture before prompting. Clear only at acceptance. Restore via the returned ticket on failure. */
    static final class Ticket {
        private final Apk2Draft owner;
        private final long revision;
        private final Snapshot captured, undo;

        private Ticket(Apk2Draft owner, Snapshot undo) {
            this.owner = owner;
            this.revision = owner.revision;
            this.captured = new Snapshot(owner);
            this.undo = undo;
        }

        boolean current() { return owner.active() && revision == owner.revision && captured.matches(owner); }

        Ticket clear() {
            if (!current()) return null;
            owner.leaveEditOrClear();
            return new Ticket(owner, captured);
        }

        boolean restore() {
            if (undo == null || !current()) return false;
            undo.apply(owner);
            return true;
        }
    }
}
