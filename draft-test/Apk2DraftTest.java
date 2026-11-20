import android.net.Uri;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import local.apk2.apimode.Conversation;
import local.apk2.apimode.Conversation.Attachment;

/** Exercise the production helper on the JVM with isolated host state. No device or network. */
public final class Apk2DraftTest {
    public static void main(String[] args) throws Exception {
        wk2 host = new wk2();
        Object officialText = new Object();
        host.c0().o().b.setValue(officialText);
        Object officialFile = new Object();
        host.c0().o().a.add(officialFile);
        db7 officialEdit = new db7(new zr(), "official");
        host.c0().l.j(officialEdit);
        Apk2Draft draft = Apk2Draft.enter(host, "chat-A");
        check(draft.composer().c().isEmpty() && draft.editing() == eb7.a, "enter starts independent");
        draft.composer().d("pending API text");
        y12 pending = draft.add(Uri.parse("content://pending"), "pending", 4);
        zr edited = new zr();
        List<Attachment> saved = Arrays.asList(
            new Attachment("same.pdf", "application/pdf", null, "file-old-1"),
            new Attachment("same.pdf", "application/pdf", "content://same", "file-old-2"),
            new Attachment("gone", null, null, "apk2-local"),
            new Attachment("retry", null, "content://retry", "invalid/id"));
        draft.edit(edited, "edit", "changed", saved);
        check(((db7)draft.editing()).a == edited, "exact edit target");
        check(host.c0().o().b.getValue() == officialText && host.c0().l.getValue() == officialEdit
                && host.c0().o().a.equals(Collections.singletonList(officialFile)), "official draft isolated during edit");
        y12 first = (y12) draft.composer().a.get(0);
        y12 second = (y12) draft.composer().a.get(1);
        draft.remove(second);
        y12 fresh = draft.add(Uri.parse("content://same"), "same.pdf", 1);
        List<Attachment> files = draft.files(draft.composer().a, null);
        check(files.size() == 4 && files.get(0).fileId.equals("file-old-1") && files.get(0).uri == null, "id-only attachment");
        check(files.get(1).missing() && files.get(2).fileId == null && files.get(3).fileId == null, "placeholders and new picks");
        check(files.get(3).uri.equals("content://same"), "same-URI replacement still needs upload");
        reject(() -> draft.files(Collections.singletonList(second), null), "removed chip");
        reject(() -> draft.files(Collections.singletonList(officialFile), null), "official chip");
        Conversation c = Conversation.create("").addUser(null, "edited", files);
        check(c.pendingUploads(c.head()).size() == 2, "only valid URI-only chips await upload");
        c = c.withFileId(c.head(), 2, "new-retry").withFileId(c.head(), 3, "new-pick");
        check(c.requestMessages(c.head(), true, false).toString().contains("file-old-1"), "wire contains original id");
        Apk2Draft.Ticket confirmation = draft.ticket();
        draft.composer().d("newer edit");
        check(!confirmation.current() && confirmation.clear() == null, "late confirmation discarded");
        Apk2Draft.Ticket rollback = draft.ticket().clear();
        check(draft.editing() == eb7.a && draft.composer().a.get(0) == pending, "accepted edit reveals unsent draft");
        check(rollback.restore() && !rollback.restore(), "rollback is single-use");
        check(((db7)draft.editing()).a == edited && draft.composer().c().equals("newer edit")
                && draft.composer().a.get(0) == first && draft.composer().a.get(3) == fresh, "edit + attachment order restored");
        draft.cancelEdit();
        check(draft.composer().c().equals("pending API text") && draft.composer().a.get(0) == pending, "cancel restores prior API draft");
        rollback = draft.ticket().clear();
        draft.composer().d("another message");
        check(!rollback.restore(), "late failure cannot overwrite new text");
        rollback = draft.ticket().clear();
        draft.add(Uri.parse("content://new"), "new", 1);
        check(!rollback.restore(), "late failure cannot overwrite new chip");
        Apk2Draft.Ticket stale = draft.ticket();
        host.Y().a = "chat-B";
        check(!stale.current(), "navigation invalidates outstanding callback");
        host.Y().a = "chat-A";
        check(!stale.current(), "invalidated ticket stays dead");
        Apk2Draft reopened = Apk2Draft.enter(host, "chat-A");
        stale = reopened.ticket();
        reopened.close();
        check(!stale.current(), "mode exit invalidates callback");
        check(host.c0().o().b.getValue() == officialText && host.c0().l.getValue() == officialEdit
                && host.c0().o().a.get(0) == officialFile, "complete official state on exit");
        System.out.println("Apk2DraftTest passed");
    }

    static void reject(Runnable call, String label) {
        try { call.run(); } catch (IllegalArgumentException expected) { return; }
        throw new AssertionError(label);
    }
    static void check(boolean ok, String label) { if (!ok) throw new AssertionError(label); }
}

// Minimal runtime doubles for exactly the b297 member signatures the helper reads and writes.
class wga {
    private Object value;
    wga(Object value) { this.value = value; }
    Object getValue() { return value; }
    void j(Object next) { value = next; }
}
class dgb { static wga p(Object value) { return new wga(value); } }
class vb8 {
    private Object value;
    vb8(Object value) { this.value = value; }
    Object getValue() { return value; }
    void setValue(Object next) { value = next; }
}
class wk2 {
    final at official = new at();
    final p82 draft = new p82();
    at Y() { return official; }
    p82 c0() { return draft; }
}
class at { String a = "chat-A"; }
class p82 {
    final xm2 official = new xm2();
    final wga l = dgb.p(eb7.a);
    String g() { return "modelKey"; }
    xm2 o() { return official; }
}
class kda extends ArrayList<Object> {}
class xm2 {
    final kda a = new kda();
    final vb8 b = new vb8(""), c = new vb8(false);
    void d(String s) { b.setValue(s); }
    String c() { return (String)b.getValue(); }
}
interface fb7 {}
class eb7 implements fb7 { static final eb7 a = new eb7(); }
class zr {}
class db7 implements fb7 {
    final zr a;
    db7(zr row, String source) { a = row; }
}
class kx2 { kx2(Object uri, Object w, Object h, int kind) {} }
class pd3 {}
class ls {}
class t12 { t12(ls file) {} }
class y12 {
    private final wga ready = dgb.p(null);
    y12(String name, long size, int kind, String source, kx2 uri, Long time, pd3 scope, String id) {}
    wga i(String key) { return ready; }
}
class Apk2Rows { static Object attachment(String displayId, String name, long size, Uri uri) { return new ls(); } }

