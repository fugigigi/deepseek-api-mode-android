import android.app.Activity;
import android.content.Context;
import android.net.Uri;
import android.os.SystemClock;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import local.apk2.apimode.ApiViews;
import local.apk2.apimode.Conversation;
import local.apk2.apimode.FileCleanup;
import local.apk2.apimode.HostSnapshot;
import local.apk2.apimode.LocalStore;

/**
 * Static entry points called from the patched host smali. Every hook returns the host's own value
 * unless API mode is active for the chat screen that triggered it.
 */
public final class Apk2Hooks {
    private static final int CHIP_KEY = 0x3fd3ef10;
    /** Compose snapshot state; reading it inside a hook subscribes the calling composable. */
    private static final vb8 STATE = n27.B(null);
    private static final vb8 TOOLBAR_HOST = n27.B(null);
    private static WeakReference<Object> lastHost = new WeakReference<>(null);
    private static WeakReference<Context> lastContext = new WeakReference<>(null);
    private static String pendingOpen;
    // Only this activation may publish a session after its asynchronous storage read.
    private static Object activatingHost;
    private static long activationGeneration;

    private Apk2Hooks() {}

    /** Immutable state token; a new token forces dependent composables to recompose. */
    private static final class Token {
        final Apk2Session session;
        Token(Apk2Session session) { this.session = session; }
    }

    private static Apk2Session observed() {
        Object value = STATE.getValue();
        return value == null ? null : ((Token) value).session;
    }

    private static Apk2Session current() {
        Object value = STATE.getValue();
        return value == null ? null : ((Token) value).session;
    }

    /** Active session for this host screen, or null. Safe to call during composition. */
    private static Apk2Session activeFor(Object g72) {
        Apk2Session s = observed();
        if (s == null || g72 == null || s.host.get() != g72) return null;
        String official = officialId(g72);
        if (!s.boundSource.equals(official)) {
            // The user opened another official chat; leave API mode outside composition.
            ApiViews.MAIN.post(() -> { if (current() == s) deactivate(); });
            return null;
        }
        return s;
    }

    /** Main-thread guard for actions posted by an asynchronous session operation. */
    static boolean isCurrent(Apk2Session session) {
        Object owner = session.host.get();
        return current() == session && owner != null && lastHost.get() == owner
                && session.boundSource.equals(officialId(owner));
    }

    /** Called as the host leaves or disposes this particular chat component. */
    public static void hostLeft(Object owner) {
        if (activatingHost == owner) cancelActivation();
        Apk2Session s = current();
        if (s != null && s.host.get() == owner) deactivate();
        if (lastHost.get() == owner) showHost(null);
    }

    private static void showHost(Object owner) {
        if (lastHost.get() == owner) return;
        WeakReference<Object> next = new WeakReference<>(owner);
        lastHost = next;
        // The list and toolbar may compose in either order. Publish after composition.
        ApiViews.MAIN.post(() -> {
            if (lastHost == next) TOOLBAR_HOST.setValue(next);
        });
    }

    private static void cancelActivation() {
        activationGeneration++;
        activatingHost = null;
    }

    private static String officialId(Object g72) {
        at official = ((wk2) g72).Y();
        return official == null || official.a == null ? "" : official.a;
    }

    static void bump() {
        Apk2Session s = current();
        if (s != null) STATE.setValue(new Token(s));
    }

    // ---- Chat screen hooks ----

    /** Set when "new chat" leaves an API copy of an official chat; the next blank screen starts in API mode. */
    private static long freshApiUntil;

    /**
     * bf2.n(gd2), the top bar's "new chat", before the host's "already in a new chat" check. A local
     * session opened from the drawer or a blank chat sits on a blank host, which the host would refuse
     * to leave. In API mode the action starts a fresh API chat instead. Returns true when consumed.
     */
    public static boolean newChat(Object wk2Host) {
        Apk2Session s = activeFor(wk2Host);
        if (s == null) return false;
        if (!officialId(wk2Host).isEmpty()) {
            // The host opens a blank chat and hostLeft ends this session; sessionAt continues in API mode.
            freshApiUntil = SystemClock.uptimeMillis() + 3_000;
            return false;
        }
        if (s.isEmpty()) {
            toast("已经在新对话中");
            return true;
        }
        deactivate();
        activate(wk2Host, null);
        return true;
    }

    /** oy5.i (ChatSessionContent): substitutes the local session object. */
    public static Object sessionAt(Object g72, Object at) {
        showHost(g72 instanceof wk2 ? g72 : null);
        if (g72 instanceof wk2 && pendingOpen != null) ApiViews.MAIN.post(Apk2Hooks::openPending);
        if (g72 instanceof wk2 && freshApiUntil != 0 && officialId(g72).isEmpty() && current() == null) {
            boolean fresh = SystemClock.uptimeMillis() < freshApiUntil;
            freshApiUntil = 0;
            if (fresh) ApiViews.MAIN.post(() -> {
                if (current() == null && activatingHost == null && lastHost.get() == g72 && officialId(g72).isEmpty()) activate(g72, null);
            });
        }
        Apk2Session s = activeFor(g72);
        return s == null ? at : s.localAt;
    }

    /** oy5.i: whether to show the message list instead of the welcome page. */
    public static boolean sessionShown(Object g72, boolean shown) {
        Apk2Session s = activeFor(g72);
        return s == null ? shown : !s.isEmpty();
    }

    /** wz1 (composer action bar): session flow used for the send/stop button. */
    public static Object flow(Object g72, Object flow) {
        Apk2Session s = activeFor(g72);
        return s == null ? flow : s.atFlow;
    }

    public static Object sendAction(Object host, Object original) {
        Apk2Session session = activeFor(host);
        return session != null && session.generating() ? y22.a : original;
    }

    public static boolean localActionScreen(Object owner) { return activeFor(owner) != null; }

    /** The host input and action bar subscribe to these flows. The official composer stays live separately. */
    public static Object composerFlow(Object owner) {
        Apk2Session s = activeFor(owner);
        return s == null ? null : s.draft.composerFlow;
    }

    public static Object editFlow(Object owner) {
        Apk2Session s = activeFor(owner);
        return s == null ? null : s.draft.editFlow;
    }

    public static boolean cancelEdit(Object owner) {
        Apk2Session s = activeFor(owner);
        if (s == null) return false;
        s.draft.cancelEdit();
        return true;
    }

    /** s8b.n (feedback) and rz6.e (read aloud): true skips the button for local rows. */
    public static boolean localRow(Object row) {
        Apk2Session s = current();
        return s != null && s.owns(row);
    }

    /** wk2.V: message and composer events. Returns true when consumed. */
    public static boolean event(Object wk2Host, Object event) {
        Apk2Session s = activeFor(wk2Host);
        if (s == null) return false;
        if (event instanceof rj2) return true; // The displayed history is local.
        if (event instanceof nj2) return event != nj2.b; // Only the scroll signal belongs to the original list.
        wk2 w = (wk2) wk2Host;
        if (event instanceof vj2 || event instanceof kj2) {
            fb7 editing = s.draft.editing();
            String edited = editing instanceof db7 ? s.localId(((db7) editing).a) : null;
            if (s.busy()) return true;
            xm2 composer = s.draft.composer();
            String direct = event instanceof vj2 ? ((vj2) event).b : null;
            List<Object> files = direct != null ? new ArrayList<>() : new ArrayList<>((List<?>) (Object) composer.a);
            s.send(direct != null ? direct : composer.c(), files, edited, direct == null);
        } else if (event instanceof yj2) {
            if (!s.busy()) s.send(((yj2) event).a, new ArrayList<>(), null, false);
        } else if (event instanceof ak2) {
            s.stop();
        } else if (event instanceof sj2) {
            s.regenerate(((sj2) event).a);
        } else if (event instanceof jj2) {
            s.resume(((jj2) event).a);
        } else if (event instanceof tj2) {
            s.resume(((tj2) event).a);
        } else if (event instanceof bk2) {
            bk2 b = (bk2) event;
            s.switchBranch(b.a, b.c);
        } else if (event instanceof qj2) {
            toast("API 模式暂不支持朗读");
        }
        // Feedback, export, resend and citation events never reach the official service in API mode.
        return true;
    }

    /** wk2.W: citation clicks from official search cards. */
    public static boolean citation(Object wk2Host, Object event) {
        return activeFor(wk2Host) != null;
    }

    /** wk2.c: composer input actions (attachments, edit). */
    public static boolean input(Object wk2Host, Object action) {
        Apk2Session s = activeFor(wk2Host);
        if (s == null) return false;
        wk2 w = (wk2) wk2Host;
        if (action instanceof u72) {
            u72 edit = (u72) action;
            s.beginEdit(edit.a, edit.b);
            return true;
        }
        if (action instanceof a82) {
            for (Object pick : (List<?>) ((a82) action).a) addLocalFile(w, ((w72) pick).a, null, 0);
            return true;
        }
        if (action instanceof z72) {
            i73 image = ((z72) action).a;
            addLocalFile(w, image.a, image.b, image.c);
            return true;
        }
        if (action instanceof x72) {
            i73 image = ((x72) action).b;
            addLocalFile(w, image.a, image.b, image.c);
            return true;
        }
        if (action instanceof s72) {
            s.draft.remove(((s72) action).a);
            return true;
        }
        if (action instanceof y72 || action instanceof q72 || action instanceof t72) {
            if (action instanceof t72) toast("API 模式不支持此操作");
            return true;
        }
        return false;
    }

    /** wk2.k: UI actions; share becomes a plain system share. */
    public static boolean ui(Object wk2Host, Object action) {
        Apk2Session s = activeFor(wk2Host);
        if (s == null) return false;
        if (action instanceof jc2) {
            s.share(((jc2) action).a);
            return true;
        }
        return false;
    }

    /** wk2.t / wk2.h: camera and pasted images. Returns a local attachment instead of uploading. */
    public static Object attach(Object wk2Host, Object image, String source) {
        if (activeFor(wk2Host) == null) return null;
        i73 picked = (i73) image;
        return addLocalFile((wk2) wk2Host, picked.a, picked.b, picked.c);
    }

    private static Object addLocalFile(wk2 w, Uri uri, String name, long size) {
        Context context = appContext();
        if (uri == null || context == null) return null;
        String shown = name != null && !name.isEmpty() ? name : Apk2Session.displayName(context.getContentResolver(), uri, "file");
        long bytes = size > 0 ? size : Apk2Session.size(context.getContentResolver(), uri);
        Apk2Session s = activeFor(w);
        return s == null ? null : s.draft.add(uri, shown, bytes);
    }

    static void scroll(Object wk2Host) {
        if (wk2Host != null) ((wk2) wk2Host).V((ck2) (Object) nj2.b);
    }

    // ---- Mode switching ----

    static void toggle() {
        Apk2Session s = current();
        Object host = lastHost.get();
        if (s != null) {
            deactivate();
            // A session left behind by another chat screen: switch this screen on directly.
            if (s.host.get() == host) return;
        }
        if (activatingHost != null) { cancelActivation(); return; }
        if (host instanceof wk2) activate(host, null);
    }

    private static void deactivate() { deactivate(true); }

    private static void deactivate(boolean save) {
        Apk2Session s = current();
        cancelActivation();
        STATE.setValue(null);
        if (s != null) s.invalidate(save);
    }

    static void onSessionDeleted(String id) { onSessionDeleted(id, null); }

    /** The delete already queued the conversation's uploaded files; remove them from the API account now. */
    static void onSessionDeleted(String id, FileCleanup.Done after) {
        FileCleanup.run(appContext(), null, left -> {
            if (left > 0) toast("有 " + left + " 个附件未能从 API 账号删除，可在「设置 → API 模式」重试");
            if (after != null) after.remaining(left);
        });
        Apk2Drawer.reload();
        if (id.equals(pendingOpen)) pendingOpen = null;
        // A completed load may still be queued on the UI thread after the delete commits.
        cancelActivation();
        Apk2Session s = current();
        if (s != null && id.equals(s.conversation().id())) deactivate(false);
    }

    private static void openPending() {
        String id = pendingOpen;
        Object host = lastHost.get();
        if (id == null || !(host instanceof wk2)) return;
        pendingOpen = null;
        deactivate();
        activate(host, id);
    }

    private static void activate(Object host, String openId) {
        if (activatingHost != null) return;
        Context context = appContext();
        if (context == null) return;
        String bound = officialId(host);
        Conversation snapshot = null;
        if (openId == null && !bound.isEmpty()) {
            try { snapshot = HostSnapshot.read(host, (String) ((wk2) host).Y().g.getValue()); }
            catch (Exception | LinkageError e) {
                toast(HostSnapshot.notReady(e) ? "当前对话尚未加载完成，请稍后再试" : "这条对话暂时无法导入 API 模式");
                return;
            }
        }
        Conversation imported = snapshot;
        activatingHost = host;
        long generation = ++activationGeneration;
        ApiViews.IO.execute(() -> {
            Conversation chosen = null;
            boolean hasKey;
            try (LocalStore store = new LocalStore(context)) {
                try { hasKey = store.readKey() != null; } catch (Exception e) { hasKey = false; }
                if (openId != null) chosen = store.load(openId);
                else if (imported != null) chosen = reuse(store, imported);
                if (openId == null && chosen == null) chosen = imported != null ? imported : Conversation.create("");
                if (openId == null && chosen != null && !chosen.isEmpty()) store.save(chosen);
            } catch (Exception e) {
                hasKey = false;
                chosen = null;
            }
            Conversation result = chosen;
            boolean keyed = hasKey;
            ApiViews.MAIN.post(() -> {
                if (generation != activationGeneration) return;
                activatingHost = null;
                if (result == null) { toast("API 会话读取失败"); return; }
                if (lastHost.get() != host || !bound.equals(officialId(host))) return;
                STATE.setValue(new Token(new Apk2Session(host, bound, result)));
                if (!keyed) {
                    Activity activity = activity();
                    if (activity != null) ApiViews.editKey(activity, null);
                }
            });
        });
    }

    /** Reuses the newest local copy whose imported messages still match the official branch. */
    private static Conversation reuse(LocalStore store, Conversation imported) throws Exception {
        List<String> officialPath = imported.path(imported.head());
        for (String id : store.listSnapshots(imported.source())) {
            Conversation copy = store.load(id);
            if (copy == null) continue;
            boolean matches = true;
            for (String m : officialPath) {
                if (!copy.has(m) || !copy.imported(m) || !copy.content(m).equals(imported.content(m))) { matches = false; break; }
            }
            if (matches) return "Local API chat".equals(copy.title()) ? copy.withTitle(imported.title()) : copy;
        }
        return null;
    }

    // ---- Toolbar chip (official / API) ----

    /** f32: adds the API chip at the start of the tool row. */
    public static void chip(Object lazyRow) {
        lm6.g0((lm6) lazyRow, null, new f43(new ChipItem(), true, CHIP_KEY), 3);
    }

    static final class ChipItem implements mz4 {
        @Override public Object e(Object scope, Object composer, Object flags) {
            h25 h = (h25) composer;
            Object binding = TOOLBAR_HOST.getValue();
            if (binding != lastHost || lastHost.get() == null) return qjb.a;
            Object context = h.j((ew8) (Object) fe.b);
            if (context instanceof Context) lastContext = new WeakReference<>((Context) context);
            boolean selected = observed() != null && observed().host.get() == lastHost.get();
            t27.c(kr1.e(96f, 68f), pac.N(CHIP_KEY + 1, new ChipBody(selected), h), h, 0);
            return qjb.a;
        }
    }

    static final class ChipBody implements lz4 {
        final boolean selected;
        ChipBody(boolean selected) { this.selected = selected; }
        @Override public Object q(Object composer, Object flags) {
            h25 h = (h25) composer;
            f43 icon = pac.N(CHIP_KEY + 2, new ChipIcon(), h);
            f43 label = pac.N(CHIP_KEY + 3, (hz4) (Object) new z5("API", 12), h);
            s37.i(selected, true, icon, label, new ChipClick(), null, h, 0);
            return qjb.a;
        }
    }

    static final class ChipIcon implements lz4 {
        @Override public Object q(Object composer, Object flags) {
            h25 h = (h25) composer;
            ll5.a(r47.U(0x7f0700db, 0, h), null, s9a.n((em7) (Object) bm7.a, 16f), 0L, h, 0, 8);
            return qjb.a;
        }
    }

    static final class ChipClick implements vy4 {
        @Override public Object v() {
            toggle();
            return qjb.a;
        }
    }

    // ---- Settings ----

    /** The first native settings group supplies the same navigation controller as its neighbours. */
    public static void settings(Object navigationAction, Object composer) {
        Apk2Settings.entry(((e6) navigationAction).b, (h25) composer);
    }

    /** c0 (settings navigation graph): registers the API mode page and its session list. */
    public static void route(Object builder, Object nav, Object enter, Object exit) {
        t27.p((ws7) builder, (ia6) b69.a.b(Apk2Route.class), (xy4) enter, (xy4) exit,
                new f43(new PageContent(nav, "API 模式", false), true, 0x3fd3ef20));
        t27.p((ws7) builder, (ia6) b69.a.b(Apk2SessionsRoute.class), (xy4) enter, (xy4) exit,
                new f43(new PageContent(nav, "本地会话", true), true, 0x3fd3ef24));
    }

    /** Same Scaffold and centred top bar as the host's data controls and personalization pages. */
    static final class PageContent implements nz4 {
        final Object nav;
        final String title;
        final boolean sessions;
        PageContent(Object nav, String title, boolean sessions) { this.nav = nav; this.title = title; this.sessions = sessions; }
        @Override public Object m(Object scope, Object entry, Object composer, Object flags) {
            h25 h = (h25) composer;
            long background = ((so3) h.j((ew8) (Object) g1b.c)).d.g;
            f43 top = pac.N(0x3fd3ef21, new TopBar(nav, title), h);
            f43 body = pac.N(0x3fd3ef22, new PageBody(nav, sessions), h);
            g27.b(null, (lz4) (Object) top, null, null, null, 0, background, 0L, lz9.a(h), body, h, 805306416, 189);
            return qjb.a;
        }
    }

    static final class TopBar implements lz4 {
        final Object nav;
        final String title;
        TopBar(Object nav, String title) { this.nav = nav; this.title = title; }
        @Override public Object q(Object composer, Object flags) {
            h25 h = (h25) composer;
            x4b.b(null, new Back(nav), null, (lz4) (Object) new f43(new Title(title), false, 0x3fd3ef23), h, 3072, 21);
            return qjb.a;
        }
    }

    static final class Title implements lz4 {
        final String title;
        Title(String title) { this.title = title; }
        @Override public Object q(Object composer, Object flags) {
            mza.b(title, null, 0L, null, 0L, null, 0L, null, 0L, 2, false, 1, 0, null, null, (h25) composer, 0, 24960, 241662);
            return qjb.a;
        }
    }

    static final class Back implements vy4 {
        final Object nav;
        Back(Object nav) { this.nav = nav; }
        @Override public Object v() {
            t10.R((zs7) nav);
            return qjb.a;
        }
    }

    static final class PageBody implements mz4 {
        final Object nav;
        final boolean sessions;
        PageBody(Object nav, boolean sessions) { this.nav = nav; this.sessions = sessions; }
        @Override public Object e(Object padding, Object composer, Object flags) {
            h25 h = (h25) composer;
            Context context = (Context) h.j((ew8) (Object) fe.b);
            lastContext = new WeakReference<>(context);
            if (sessions) Apk2Settings.sessionsPage(context, (zs7) nav, (m98) padding, h);
            else Apk2Settings.page(context, (zs7) nav, (m98) padding, h);
            return qjb.a;
        }
    }

    static String activeDrawerId() {
        Apk2Session session = current();
        return session == null ? null : session.conversation().id();
    }

    static void drawerRenamed(String id, String title) {
        Apk2Session session = current();
        if (session != null && id.equals(session.conversation().id())) session.rename(title);
    }

    public static boolean drawerSelect(at item) {
        String id = Apk2Drawer.localId(item);
        if (id == null) {
            pendingOpen = null;
            if (current() != null || activatingHost != null) deactivate();
            return false;
        }
        if (!id.equals(activeDrawerId())) {
            pendingOpen = id;
            openPending();
        }
        return true;
    }

    /** Pops the session list, the API page and the settings page back to the chat. */
    static void openLocalConversation(zs7 nav, String id) {
        pendingOpen = id;
        nav.f();
        nav.f();
        nav.f();
    }

    // ---- Context helpers ----

    static Context appContext() {
        Context context = lastContext.get();
        if (context != null) return context.getApplicationContext();
        try {
            Object app = Class.forName("android.app.ActivityThread").getMethod("currentApplication").invoke(null);
            return (Context) app;
        } catch (Exception e) {
            return null;
        }
    }

    static Activity activity() {
        Context context = lastContext.get();
        Activity activity = context == null ? null : ApiViews.activity(context);
        return activity == null || activity.isFinishing() ? null : activity;
    }

    static void toast(String message) {
        Context context = appContext();
        if (context != null) ApiViews.MAIN.post(() -> ApiViews.toast(context, message));
    }

    static void status(String message) { toast(message); }

}
