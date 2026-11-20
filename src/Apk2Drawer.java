import android.content.Context;
import android.text.InputType;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import local.apk2.apimode.ApiViews;
import local.apk2.apimode.LocalStore;

/** Presentation-only projection. Synthetic at objects never enter the host history repository. */
public final class Apk2Drawer {
    private static final String PREFIX = "apk2-drawer/";
    private static final String FOLDED = PREFIX + "folded";
    private static final String GROUP_TITLE = "API 对话";
    private static final int SLOT = 0x3fd3ef70;
    private static final vb8 state = n27.B(null), folded = n27.B(false), editor = n27.B(null);
    private static boolean loading, dirty;
    private static final vy4 NOOP = () -> qjb.a;
    private static final xy4 IGNORE = ignored -> qjb.a;
    private static final Group GROUP = new Group();

    private static final class Group implements al5 {
        public String b(h25 h) { return GROUP_TITLE; }
        public int g() { return 0; }
        public String getKey() { return PREFIX + "section"; }
        public int compareTo(Object other) { return this == other ? 0 : -1; }
    }
    private static final class Data {
        final boolean grouped;
        final List<at> rows = new ArrayList<>();
        final java.util.Map<String,List<String>> legacy = new java.util.HashMap<>();
        Data(List<LocalStore.Summary> items, boolean grouped) {
            this.grouped = grouped;
            for (LocalStore.Summary item : items) {
                if (item.legacyTitle) legacy.computeIfAbsent(item.source, key -> new ArrayList<>()).add(item.id);
                String title = item.title.isEmpty() ? "未命名会话" : item.title;
                rows.add(new at(PREFIX + item.id, "API · " + title, null, 0, item.saved / 1000.0, null, null, 5,
                        item.pinned > 0, dgb.p(null), new rs(null, 7)));
            }
        }
    }
    private static Data data() {
        Data result = (Data) state.getValue();
        if (result == null && !loading) reload();
        return result;
    }
    static void reload() {
        if (loading) { dirty = true; return; }
        Context context = Apk2Hooks.appContext();
        if (context == null) return;
        loading = true;
        ApiViews.IO.execute(() -> {
            try (LocalStore store = new LocalStore(context)) {
                List<LocalStore.Summary> items = store.listDrawer();
                boolean grouped = "group".equals(store.setting("drawer_layout", "mixed"));
                ApiViews.MAIN.post(() -> { state.setValue(new Data(items, grouped)); loaded(); });
            } catch (RuntimeException e) { ApiViews.MAIN.post(Apk2Drawer::loaded); }
        });
    }
    private static void loaded() {
        loading = false;
        if (dirty) { dirty = false; reload(); }
    }
    public static boolean empty(Collection<?> official) {
        Data d = data();
        return official.isEmpty() && (d == null || d.rows.isEmpty());
    }
    static String localId(at row) {
        return row.a != null && row.a.startsWith(PREFIX) ? row.a.substring(PREFIX.length()) : null;
    }
    /** Retain the host ordering among official rows and its own locale/timezone-aware date classifier. */
    public static vn2 groups(List<at> official) {
        Data d = data();
        if (d == null || d.rows.isEmpty()) return new vn2(official);
        if (!d.legacy.isEmpty()) repairTitles(d, official);
        List<at> mixed = new ArrayList<>(official);
        List<at> separate = new ArrayList<>();
        for (at item : d.rows) {
            if (d.grouped && !item.m()) separate.add(item);
            else mixed.add(item);
        }
        vn2 grouped = new vn2(mixed);
        LinkedHashMap<Object,List<at>> map = grouped.a;
        for (List<at> section : map.values()) {
            // Stable merge even when the host uses a different order inside its pinned section.
            List<at> locals = new ArrayList<>();
            for (at item : section) if (localId(item) != null) locals.add(item);
            if (locals.isEmpty()) continue;
            section.removeAll(locals);
            int pos = 0;
            for (at item : locals) {
                while (pos < section.size() && section.get(pos).c >= item.c) pos++;
                section.add(pos++, item);
            }
        }
        if (!separate.isEmpty()) {
            LinkedHashMap<Object,List<at>> rest = new LinkedHashMap<>(map);
            map.clear();
            if (rest.containsKey(yk5.a)) map.put(yk5.a, rest.remove(yk5.a));
            if (Boolean.TRUE.equals(folded.getValue())) {
                // The host draws a section header only for a non-empty section.
                separate = Collections.singletonList(new at(FOLDED, "", null, 0, 0, null, null, 5, false, dgb.p(null), new rs(null, 7)));
            }
            map.put(GROUP, separate);
            map.putAll(rest);
        }
        return grouped;
    }
    private static void repairTitles(Data d, List<at> official) {
        java.util.Map<String,String> found = new LinkedHashMap<>();
        for (at row : official) {
            if (!d.legacy.containsKey(row.a)) continue;
            String title = (String) row.g.getValue();
            if (title == null || title.trim().isEmpty()) continue;
            for (String id : d.legacy.remove(row.a)) found.put(id, title);
        }
        if (found.isEmpty()) return;
        Context context = Apk2Hooks.appContext();
        ApiViews.IO.execute(() -> {
            try (LocalStore store = new LocalStore(context)) {
                for (java.util.Map.Entry<String,String> entry : found.entrySet()) store.inheritTitle(entry.getKey(),entry.getValue());
                ApiViews.MAIN.post(Apk2Drawer::reload);
            } catch (RuntimeException ignored) { /* Retry on the next index refresh. */ }
        });
    }

    public static void header(String label, long color, em7 mod, boolean mode, vy4 action, vy4 extra, lz4 icon, h25 h, int flags, int def) {
        if (!GROUP_TITLE.equals(label)) { n27.h(label,color,mod,mode,action,extra,icon,h,flags,def); return; }
        boolean closed = Boolean.TRUE.equals(folded.getValue());
        py9.b(mod, () -> { folded.setValue(!closed); return qjb.a; }, true,false,0,null,null,null,0,
                (lz4) (Object) pac.N(SLOT, Apk2Settings.text(GROUP_TITLE + (closed ? "  ▸" : "  ▾")), h),h,0,8|16|32|64|128|256);
    }
    public static void row(at item, boolean batch, boolean selected, u4a flow, boolean current, vy4 tap, vy4 hold,
            xy4 rename, vy4 delete, xy4 pin, vy4 manage, em7 modifier, h25 h, int flags) {
        String id = localId(item);
        String active = Apk2Hooks.activeDrawerId();
        if (id == null) {
            sz6.g(item,batch,selected,flow,current && active == null,tap,hold,rename,delete,pin,manage,modifier,h,flags);
            return;
        }
        if (FOLDED.equals(item.a) || batch) return;
        Edit edit = (Edit) editor.getValue();
        if (edit != null && id.equals(edit.id)) { edit.draw(h); return; }
        vy4 open = () -> ((xy4) ((pn2) tap).e).j(item);
        sz6.g(item,false,false,flow,id.equals(active),open,NOOP,IGNORE,NOOP,IGNORE,NOOP,modifier,h,0);
    }
    private static void menuAction(String label, Runnable run, h25 h, int slot) {
        rz6.q(() -> { run.run(); return qjb.a; },null,false,0,null,null,null,
                (lz4) (Object) pac.N(SLOT+slot, Apk2Settings.text(label),h), h,0,2|4|8|16|32|64);
    }
    public static boolean menu(at item, c87 popup, h25 h) {
        String id = localId(item);
        if (id == null) return false;
        String label = ((String) item.g.getValue()).substring("API · ".length());
        menuAction("重命名", () -> { popup.c(); editor.setValue(new Edit(id,label,false)); },h,1);
        menuAction(item.m() ? "取消置顶" : "置顶", () -> { popup.c(); write(id,null,!item.m(),false); },h,2);
        menuAction("删除", () -> { popup.c(); editor.setValue(new Edit(id,label,true)); },h,3);
        return true;
    }
    private static void write(String id, String title, Boolean pin, boolean delete) {
        Context context = Apk2Hooks.appContext();
        if (context == null) return;
        ApiViews.IO.execute(() -> {
            try (LocalStore store = new LocalStore(context)) {
                if (delete) store.delete(id); else store.editDrawer(id,title,pin);
                ApiViews.MAIN.post(() -> {
                    if (delete) Apk2Hooks.onSessionDeleted(id);
                    else { if (title != null) Apk2Hooks.drawerRenamed(id,title); reload(); }
                });
            } catch (RuntimeException e) { Apk2Hooks.toast("更新会话失败，请重试"); }
        });
    }
    private static final class Edit {
        final String id, oldTitle;
        final boolean deleting;
        java.lang.ref.WeakReference<EditText> field = new java.lang.ref.WeakReference<>(null);
        Edit(String id, String title, boolean deleting) { this.id=id; oldTitle=title; this.deleting=deleting; }
        void draw(h25 h) {
            if (!deleting) rc3.b(context -> {
                EditText input = new EditText((Context) context);
                input.setSingleLine(true); input.setInputType(InputType.TYPE_CLASS_TEXT);
                input.setText(oldTitle); input.selectAll(); input.setContentDescription("会话名称");
                input.setImeOptions(EditorInfo.IME_ACTION_DONE);
                input.setOnEditorActionListener((v,action,event) -> { if(action!=EditorInfo.IME_ACTION_DONE) return false; commit(); return true; });
                field = new java.lang.ref.WeakReference<>(input); return input;
            },null,null,h,0,6);
            menuAction(deleting ? "确认删除「" + oldTitle + "」" : "保存名称",this::commit,h,4);
            menuAction("取消",() -> editor.setValue(null),h,5);
        }
        void commit() {
            EditText input = field.get();
            String title = deleting || input == null ? null : input.getText().toString().trim();
            if (!deleting && (title == null || title.isEmpty())) { Apk2Hooks.toast("请输入会话名称"); return; }
            editor.setValue(null);
            write(id,title,null,deleting);
        }
    }
}
