import android.app.Activity;
import android.content.Context;
import android.text.format.DateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import local.apk2.apimode.ApiViews;
import local.apk2.apimode.DeepSeekClient;
import local.apk2.apimode.FileCleanup;
import local.apk2.apimode.LocalStore;

/**
 * The settings entry, the API mode page and its local session list. The API page follows the host's
 * data controls page (untitled clipped groups 28dp apart, footnotes, switch in the value slot, choices
 * through the dark theme dialog); the session list follows its shared links page.
 */
final class Apk2Settings {
    private static final int LINK = 0x7f0700f9, ELLIPSIS = 0x7f0700cd, TRASH = 0x7f070151;
    private static final int EMPTY = 0x7f070109, FAILED = 0x7f0700ce;
    private static final int ARROW = -1;
    private static final int SLOT = 0x3fd3ef38;
    private static final float GAP = 28f;
    private static final em7 BASE = (em7) (Object) bm7.a;
    private static final String DELETE = "delete", MODEL = "model", EFFORT = "effort", OUTPUT = "output", DRAWER = "drawer";
    private static int dataVersion = 1;

    private Apk2Settings() {}

    static void entry(zs7 nav, h25 h) {
        row(h, "API 模式", "密钥与模型", LINK, () -> { if (resumed(nav)) nav.e(Apk2Route.INSTANCE); }, true);
    }

    /** t10.R uses the same check: only the resumed destination may navigate, so a double tap pushes once. */
    private static boolean resumed(zs7 nav) {
        es7 entry = nav.b.h();
        return entry != null && entry.k != null && entry.k.h == qo6.e;
    }

    // ---- Host building blocks ----

    private static lz4 slot(int key, lz4 content) {
        return (lz4) (Object) new f43(content, false, key);
    }

    static lz4 text(String value) {
        return (composer, flags) -> {
            // Inherit the typography and content color supplied by the enclosing slot.
            mza.b(value, null, 0L, null, 0L, null, 0L, null, 0L, 0, false, 0, 0, null, null,
                    (h25) composer, 0, 0, 262142);
            return qjb.a;
        };
    }

    private static lz4 icon(int drawable) {
        return (composer, flags) -> {
            h25 h = (h25) composer;
            if (drawable == ARROW) sz6.b(0, h);
            else ll5.a(r47.U(drawable, 0, h), null, null, 0L, h, 56, 12);
            return qjb.a;
        };
    }

    private static so3 colors(h25 h) {
        return (so3) h.j((ew8) (Object) g1b.c);
    }

    private static s0b style(h25 h, long color, int size, int lineHeight, int letterSpacing) {
        s0b base = ((xhb) h.j((ew8) (Object) yhb.a)).k;
        return s0b.f(base, color, s17.B(size), vs4.c, null, null, letterSpacing < 0 ? 0L : s17.B(letterSpacing), null, 0, 0,
                s17.B(lineHeight), null, 0, null, letterSpacing < 0 ? 16646136 : 16646008);
    }

    private static void label(h25 h, String value, s0b style, int maxLines) {
        mza.b(value, null, 0L, null, 0L, null, 0L, null, 0L, maxLines == 0 ? 0 : 2, false, maxLines, 0, null, style, h, 0, 0,
                maxLines == 0 ? 131070 : 110590);
    }

    /** Inline layout node, emitted in the same order as the host's inlined Column, Row and Box. */
    private static void node(h25 h, Object policy, em7 modifier) {
        int hash = Long.hashCode(nl9.H(h));
        qg8 locals = h.l();
        em7 materialized = thb.a0(h, modifier);
        h.l0();
        if (h.S) h.k((vy4) (Object) zi6.T0);
        else h.u0();
        f57.w((lz4) (Object) zrc.A, h, policy);
        f57.w((lz4) (Object) zrc.z, h, locals);
        f57.w((lz4) (Object) zrc.B, h, Integer.valueOf(hash));
        f57.v(h);
        f57.w((lz4) (Object) zrc.y, h, materialized);
    }
    private static void column(h25 h, Object arrangement, Object alignment, em7 modifier) {
        node(h, u13.a((k00) arrangement, (go0) alignment, h, 0), modifier);
    }
    private static void end(h25 h) { h.q(true); }

    /** remember { value } for objects whose identity the host compares across frames. */
    private static Object remembered(h25 h, Object value) {
        Object kept = h.T();
        if (kept == (Object) f63.a) { kept = value; h.r0(kept); }
        return kept;
    }

    private static jp7 interactions(h25 h) {
        Object value = h.T();
        if (value == (Object) f63.a) value = cx2.g(h);
        return (jp7) value;
    }

    /** widthIn(max = lz9.b).fillMaxWidth(), as every host settings section. */
    private static em7 width() {
        return s9a.e(s9a.u(BASE, 0f, 768f, 1), 1f);
    }

    private static void row(h25 h, String label, String value, int leading, Runnable click, boolean enabled) {
        vy4 action = click == null || !enabled ? null : () -> { click.run(); return qjb.a; };
        py9.b(null, action, enabled, false, 0L,
                leading == 0 ? null : slot(SLOT, icon(leading)),
                value == null ? null : slot(SLOT + 1, text(value)),
                slot(SLOT + 2, icon(ARROW)),
                0f, slot(SLOT + 3, text(label)), h, 0, 1 | 8 | 16 | 256);
    }

    /** SettingItem without a leading icon. A non-zero trailing size replaces the host's 16dp default. */
    private static void item(h25 h, String label, lz4 value, lz4 trailing, float trailingSize, Runnable click, boolean enabled) {
        vy4 action = click == null || !enabled ? null : () -> { click.run(); return qjb.a; };
        py9.b(null, action, enabled, false, 0L, null, value == null ? null : slot(SLOT + 1, value),
                trailing == null ? null : slot(SLOT + 2, trailing), trailingSize, slot(SLOT + 3, text(label)), h, 0,
                1 | 8 | 16 | (trailingSize == 0f ? 256 : 0));
    }

    /** AppLoadingIndicator in a 28dp trailing slot, as the host's voice row while it loads. */
    private static lz4 spinner() {
        return (composer, flags) -> {
            d41.I(0, 6, 0L, (h25) composer, s9a.n(BASE, 28f), null);
            return qjb.a;
        };
    }

    /** TrainingSwitchSection: 52dp switch in the value slot with the host track colors. */
    private static lz4 toggle(String label, Boolean checked, Runnable flip) {
        return (composer, flags) -> {
            h25 h = (h25) composer;
            so3 colors = colors(h);
            if (checked == null) {
                h.h0(SLOT + 10);
                node(h, kr0.d((ga) (Object) zrc.c, false), s9a.s(BASE, 52f));
                d41.I(0, 2, colors.a.e, h, (em7) (Object) pr0.a.a(BASE, (ga) (Object) zrc.h), null);
                end(h);
                h.q(false);
            } else {
                h.h0(SLOT + 11);
                lz4 control = (inner, unused) -> {
                    h25 ih = (h25) inner;
                    so3 c = colors(ih);
                    iqa track = iqa.a(g27.l(ih), ((tmc) c.f.c).b, nw7.u, ((lw) c.h.b).a, a13.g, 0L, 0L, 0L, 0L, 0L, 0L, 65421);
                    em7 size = ss9.b(s9a.s(BASE, 52f), false, (xy4) (Object) new yf0(checked ? "开" : "关", label, 1));
                    qgc.u(checked, (xy4) value -> { flip.run(); return qjb.a; }, size, false, track, new NoPress(), ih, 0, 24);
                    return qjb.a;
                };
                z7c.f(((ew8) (Object) sx5.c).a(new t04(32f)), (lz4) (Object) pac.N(SLOT + 12, control, h), h, 0);
                h.q(false);
            }
            return qjb.a;
        };
    }

    /** The host passes an inert interaction source (hl3) so the switch thumb does not react to presses. */
    static final class NoPress implements jp7 {
        public ul4 a() { return (ul4) (Object) y94.a; }
        public Object b(ox5 interaction, nc3 continuation) { return qjb.a; }
        public boolean c(ox5 interaction) { return true; }
    }

    // ---- Pages ----

    private static Page remember(Context context, zs7 nav, boolean sessionsOnly, h25 h) {
        // Remember per destination instance. Background results update only this page's state.
        h.h0(SLOT + 4);
        Object saved = h.T();
        Page p;
        if (saved instanceof Page && ((Page) saved).context == context && ((Page) saved).nav == nav
                && ((Page) saved).sessionsOnly == sessionsOnly) p = (Page) saved;
        else {
            p = new Page(context, nav, sessionsOnly);
            h.r0(p);
        }
        h.q(false);
        // A deletion on the session list also refreshes the count on the API page below it.
        if (p.seen != dataVersion) { p.seen = dataVersion; p.load(); }
        return p;
    }

    private static void list(h25 h, m98 insets, xy4 content) {
        em7 fill = kr1.I(s9a.c(BASE, 1f), insets);
        // Host defaults for state, arrangement, fling, scrolling and overscroll; centered within lz9.b.
        s8b.l(fill, null, lz9.a, null, zrc.p, null, false, null, content, h, 0, 2 | 8 | 16 | 64 | 128 | 256);
    }

    static void page(Context context, zs7 nav, m98 insets, h25 h) {
        Page p = remember(context, nav, false, h);
        p.revision.getValue();
        List<Item> items = p.items();
        p.shown = items;
        list(h, insets, scope -> {
            for (int i = 0; i < items.size(); i++) {
                String key = items.get(i).key;
                lm6.g0((lm6) scope, key, new f43((mz4) (ignored, composer, flags) -> {
                    h25 ch = (h25) composer;
                    // The lazy list keeps the first item lambda for a key, so read the current row here.
                    p.revision.getValue();
                    List<Item> now = p.shown;
                    int at = 0;
                    while (at < now.size() && !now.get(at).key.equals(key)) at++;
                    if (at == now.size()) return qjb.a;
                    Item item = now.get(at);
                    Item prev = at == 0 ? null : now.get(at - 1);
                    Item next = at + 1 == now.size() ? null : now.get(at + 1);
                    boolean first = prev == null || prev.group != item.group;
                    boolean last = next == null || next.group != item.group || !next.row;
                    float gap = first && prev != null ? GAP : 0f;
                    if (item.row) {
                        // SettingItem keeps showing its first slots for an unchanged position, so a row whose
                        // value, progress or enabled state changes is composed again under a new group key.
                        ch.h0(SLOT + 6 + 31 * item.state);
                        float top = first ? 16f : 0f;
                        float bottom = last ? 16f : 0f;
                        so3 colors = colors(ch);
                        oy5.d(kr1.M(width(), 0f, gap, 0f, 0f), yd9.c(top, top, bottom, bottom), colors.d.b, colors.a.f,
                                pac.N(SLOT + 8, (lz4) (inner, unused) -> {
                                    item.draw.draw((h25) inner);
                                    return qjb.a;
                                }, ch), ch, 0);
                        ch.q(false);
                    } else {
                        // SettingSectionSupportingLabel: Spacer(8) under the group, 16dp horizontal inset.
                        ch.h0(SLOT + 7);
                        py9.c(kr1.M(width(), 16f, 8f, 16f, 0f), pac.N(SLOT + 9, item.text, ch), ch, 0);
                        ch.q(false);
                    }
                    return qjb.a;
                }, true, SLOT + 5), 0);
            }
            return qjb.a;
        });
        p.dialog(h);
    }

    static void sessionsPage(Context context, zs7 nav, m98 insets, h25 h) {
        Page p = remember(context, nav, true, h);
        p.revision.getValue();
        List<LocalStore.Summary> rows = p.sessions;
        if (rows.isEmpty()) {
            h.h0(SLOT + 30);
            node(h, kr0.d((ga) (Object) zrc.g, false), kr1.I(s9a.c(BASE, 1f), insets));
            if (p.loadFailed) {
                h.h0(SLOT + 31);
                placeholder(h, FAILED, 40f, 0f, "读取失败，点按重试", () -> { p.load(); p.changed(); });
                h.q(false);
            } else if (p.loading) {
                h.h0(SLOT + 32);
                d41.I(0, 2, colors(h).a.e, h, s9a.n(BASE, 40f), null);
                h.q(false);
            } else {
                h.h0(SLOT + 33);
                placeholder(h, EMPTY, 32f, 4f, "暂无本地会话", null);
                h.q(false);
            }
            end(h);
            h.q(false);
        } else {
            h.h0(SLOT + 34);
            list(h, insets, scope -> {
                for (int i = 0; i < rows.size(); i++) {
                    String id = rows.get(i).id;
                    lm6.g0((lm6) scope, id, new f43((mz4) (ignored, composer, flags) -> {
                        // Position and title come from the current list, not the first lambda kept for this key.
                        p.revision.getValue();
                        List<LocalStore.Summary> now = p.sessions;
                        int at = 0;
                        while (at < now.size() && !now.get(at).id.equals(id)) at++;
                        if (at < now.size()) p.session((h25) composer, now.get(at), at, now.size());
                        return qjb.a;
                    }, true, SLOT + 35), 0);
                }
                return qjb.a;
            });
            h.q(false);
        }
        p.dialog(h);
    }

    /** EmptyItemPlaceholder and Failed from the shared links page. */
    private static void placeholder(h25 h, int drawable, float size, float inset, String message, Runnable retry) {
        so3 colors = colors(h);
        em7 modifier = BASE;
        if (retry != null) {
            modifier = qgc.X(BASE, interactions(h), false, null, null, null, () -> { retry.run(); return qjb.a; }, 4 | 32 | 64 | 128);
        }
        column(h, zw7.c, zrc.p, modifier);
        ll5.a(r47.U(drawable, 0, h), null, s9a.n(inset == 0f ? BASE : kr1.J(BASE, inset), size), colors.a.a, h, 0, 0);
        h37.f(h, s9a.g(BASE, 12f));
        label(h, message, style(h, colors.a.d, 15, 25, 0), 0);
        end(h);
    }

    private interface Draw { void draw(h25 h); }
    private static final class Item {
        final String key;
        final int group;
        final boolean row;
        final Draw draw;
        final lz4 text;
        final int state;
        Item(String key, int group, Object state, Draw draw) {
            this.key = key; this.group = group; this.row = true; this.draw = draw; this.text = null;
            this.state = java.util.Objects.hashCode(state);
        }
        Item(String key, int group, String note) { this.key = key; this.group = group; this.row = false; this.draw = null; this.text = text(note); this.state = 0; }
    }

    private static final class Option {
        final String value, label;
        Option(String value, String label) { this.value = value; this.label = label; }
    }

    private static final Option[] MODELS = { new Option(DeepSeekClient.FLASH, DeepSeekClient.FLASH), new Option(DeepSeekClient.PRO, DeepSeekClient.PRO) };
    private static final Option[] EFFORTS = { new Option("low", "低"), new Option("high", "高"), new Option("max", "最高") };
    private static final Option[] OUTPUTS = { new Option("0", "跟随官方"), new Option("8192", "8K"), new Option("16384", "16K"),
            new Option("32768", "32K") };
    private static final Option[] LAYOUTS = { new Option("mixed", "按时间混排"), new Option("group", "API 单独分组") };

    private static String name(Option[] options, String value) {
        if (value == null) return null;
        for (Option option : options) if (option.value.equals(value)) return option.label;
        return value;
    }

    private static final class Page {
        final Context context;
        final zs7 nav;
        final boolean sessionsOnly;
        final vb8 revision = n27.B(0);
        int version, seen;
        int balanceVersion;
        ApiViews.Prefs prefs;
        List<LocalStore.Summary> sessions = Collections.emptyList();
        List<Item> shown = Collections.emptyList();
        String keyStatus = "读取中…", balance, dialog, draft;
        LocalStore.Summary pendingDelete;
        boolean hasKey, loading, loadFailed, saving, querying, cleaning, autoCleaned;
        int pendingFiles;

        Page(Context context, zs7 nav, boolean sessionsOnly) {
            this.context = context;
            this.nav = nav;
            this.sessionsOnly = sessionsOnly;
        }
        void changed() { revision.setValue(++version); }
        void toast(String message) { ApiViews.toast(context, message); }

        void load() {
            if (loading) return;
            loading = true;
            loadFailed = false;
            Context app = context.getApplicationContext();
            ApiViews.IO.execute(() -> {
                try (LocalStore store = new LocalStore(app)) {
                    List<LocalStore.Summary> rows = store.listAll();
                    if (sessionsOnly) {
                        ApiViews.MAIN.post(() -> { sessions = rows; loading = false; changed(); });
                        return;
                    }
                    String status;
                    boolean present = false;
                    try {
                        String key = store.readKey();
                        present = key != null;
                        status = key == null ? "未设置" : "已保存 · " + key.substring(Math.max(0, key.length() - 4));
                    } catch (Exception error) { status = "请重新设置"; }
                    String display = status;
                    boolean saved = present;
                    ApiViews.Prefs loaded = ApiViews.Prefs.read(store);
                    int files = store.pendingFileDeletes().size();
                    ApiViews.MAIN.post(() -> {
                        prefs = loaded; sessions = rows; keyStatus = display; hasKey = saved; loading = false;
                        if (!cleaning) pendingFiles = files;
                        if (!saved) { ++balanceVersion; balance = null; querying = false; }
                        else if (balance == null && !querying) query();
                        // Retry earlier failed deletions once per page visit; the row also retries on tap.
                        if (saved && pendingFiles > 0 && !autoCleaned) { autoCleaned = true; clean(false); }
                        changed();
                    });
                } catch (Exception error) {
                    ApiViews.MAIN.post(() -> { loading = false; loadFailed = true; keyStatus = "读取失败"; changed(); });
                }
            });
        }

        void editKey() {
            Activity activity = ApiViews.activity(context);
            if (activity == null || activity.isFinishing()) return;
            ApiViews.editKey(activity, () -> {
                ++balanceVersion; balance = null; querying = false; load(); changed();
            });
        }

        void query() {
            if (querying) return;
            querying = true; changed();
            int request = ++balanceVersion;
            Context app = context.getApplicationContext();
            ApiViews.NET.execute(() -> {
                String result;
                try {
                    String key;
                    try (LocalStore store = new LocalStore(app)) { key = store.readKey(); }
                    if (key == null) result = "未设置密钥";
                    else {
                        DeepSeekClient.Balance found = new DeepSeekClient.Call().balance(key);
                        result = found.available ? found.total : found.total + "（不足）";
                    }
                } catch (DeepSeekClient.ApiError e) { result = e.httpStatus == 401 ? "密钥无效" : "查询失败"; }
                catch (Exception e) { result = "查询失败"; }
                String display = result;
                ApiViews.MAIN.post(() -> { if (request == balanceVersion) { querying = false; balance = display; changed(); } });
            });
        }

        void clean(boolean manual) {
            if (cleaning) return;
            cleaning = true; changed();
            FileCleanup.run(context, null, left -> {
                cleaning = false;
                if (left >= 0) pendingFiles = left;
                if (manual) toast(left == 0 ? "已从 API 账号删除" : "仍有附件未能删除，请稍后重试");
                changed();
            });
        }

        void save(String name, String value) {
            if (saving || loading || prefs == null) return;
            saving = true; changed();
            Context app = context.getApplicationContext();
            ApiViews.IO.execute(() -> {
                try (LocalStore store = new LocalStore(app)) {
                    store.putSetting(name, value);
                    ApiViews.Prefs updated = ApiViews.Prefs.read(store);
                    ApiViews.MAIN.post(() -> { prefs = updated; saving = false; if ("drawer_layout".equals(name)) Apk2Drawer.reload(); changed(); });
                } catch (Exception e) { ApiViews.MAIN.post(() -> { saving = false; toast("设置保存失败，请重试"); changed(); }); }
            });
        }

        void delete(String id) {
            if (saving || id == null) return;
            saving = true; changed();
            Context app = context.getApplicationContext();
            ApiViews.IO.execute(() -> {
                try (LocalStore store = new LocalStore(app)) { store.delete(id); }
                catch (Exception e) { ApiViews.MAIN.post(() -> { saving = false; toast("删除失败，请重试"); changed(); }); return; }
                ApiViews.MAIN.post(() -> {
                    cleaning = true;
                    Apk2Hooks.onSessionDeleted(id, left -> {
                        cleaning = false;
                        if (left >= 0) pendingFiles = left;
                        changed();
                    });
                    seen = ++dataVersion;
                    saving = false; load(); changed();
                });
            });
        }

        // ---- API page ----

        void link(List<Item> out, int group, String key, String label, String value, Runnable click, boolean enabled) {
            out.add(new Item(key, group, value + "|" + enabled, h -> item(h, label, value == null ? null : text(value), icon(ARROW), 0f, click, enabled)));
        }
        void choose(String which, String current) {
            if (prefs == null || saving) return;
            dialog = which; draft = current; changed();
        }

        List<Item> items() {
            List<Item> out = new ArrayList<>();
            boolean ready = prefs != null && !loading && !saving && !loadFailed;
            link(out, 0, "key", "API 密钥", keyStatus, this::editKey, !loading);
            String shown = !hasKey ? "—" : querying ? null : balance;
            boolean busy = querying, enabled = hasKey && !querying;
            out.add(new Item("balance", 0, shown + "|" + busy + "|" + enabled, h -> item(h, "账户余额", shown == null ? null : text(shown),
                    busy ? spinner() : null, busy ? 28f : 0f, this::query, enabled)));
            Boolean confirm = prefs == null ? null : prefs.confirmEach;
            // Fixed key: the switch updates in place and keeps its thumb animation.
            out.add(new Item("confirm", 0, null, h -> item(h, "每次发送都确认",
                    (toggle("每次发送都确认", confirm, () -> { if (ready && confirm != null) save(ApiViews.CONFIRM_EACH, confirm ? "0" : "1"); })),
                    null, 0f, null, true)));
            if (loadFailed) link(out, 0, "retry", "重新读取设置", null, () -> { load(); changed(); }, true);
            out.add(new Item("key/help", 0, "密钥只保存在本机，仅发送至 api.deepseek.com。"));

            String model = prefs == null ? null : prefs.model;
            String effort = prefs == null ? null : prefs.effort;
            String output = prefs == null ? null : Integer.toString(prefs.maxTokens);
            String layout = prefs == null ? null : prefs.drawerLayout;
            link(out, 1, "model", "模型", name(MODELS, model), () -> choose(MODEL, model), ready);
            link(out, 1, "effort", "思考强度", name(EFFORTS, effort), () -> choose(EFFORT, effort), ready);
            link(out, 1, "output", "输出上限", name(OUTPUTS, output), () -> choose(OUTPUT, output), ready);
            out.add(new Item("model/help", 1, "使用附件或联网搜索时会切换为 " + DeepSeekClient.FLASH
                    + "。输出上限跟随官方时，开深度思考最多输出 64K token，最高强度 128K。设得越小，单次花费上限越低，回答也更容易被截断。"));

            link(out, 2, "drawer", "侧边栏显示", name(LAYOUTS, layout), () -> choose(DRAWER, layout), ready);

            String count = loading && prefs == null ? null : loadFailed ? "读取失败" : sessions.size() + " 个";
            link(out, 3, "sessions", "本地会话", count, () -> { if (resumed(nav)) nav.e(Apk2SessionsRoute.INSTANCE); }, true);
            if (pendingFiles > 0) {
                String left = cleaning ? null : pendingFiles + " 个";
                boolean deleting = cleaning, retry = hasKey && !cleaning;
                out.add(new Item("files", 3, left + "|" + deleting + "|" + retry, h -> item(h, "待删除的附件",
                        left == null ? null : text(left), deleting ? spinner() : icon(ARROW), deleting ? 28f : 0f, () -> clean(true), retry)));
                out.add(new Item("files/help", 3, "删除本地会话时，它上传到 API 账号的附件会一并删除。点按重试未能删除的附件。"));
            }
            return out;
        }

        // ---- Session list ----

        String sessionTitle(LocalStore.Summary row) {
            String title = row.title == null ? "" : row.title.replace('\n', ' ').trim();
            return title.isEmpty() ? "未命名会话" : title;
        }

        String savedTime(LocalStore.Summary row) {
            return DateFormat.format("yyyy-MM-dd HH:mm", row.saved).toString();
        }

        void session(h25 h, LocalStore.Summary row, int index, int count) {
            so3 colors = colors(h);
            String id = row.id;
            String title = sessionTitle(row);
            String date = savedTime(row);
            c87 menu = rz6.M(h);
            boolean open = menu.a();
            jp7 source = interactions(h);
            Object origin = h.T();
            if (origin == (Object) f63.a) { origin = n27.B(new c6b(sq0.e)); h.r0(origin); }
            vb8 transform = (vb8) origin;
            float top = index == 0 ? 16f : 0f;
            float bottom = index == count - 1 ? 16f : 0f;
            h1a shape = (h1a) (Object) yd9.c(top, top, bottom, bottom);
            // AppContextMenu keys a DisposableEffect on onDismiss: a new lambda each frame would close the menu.
            vy4 show = (vy4) remembered(h, (vy4) () -> { menu.d(0L); return qjb.a; });
            vy4 dismiss = (vy4) remembered(h, (vy4) () -> { menu.c(); return qjb.a; });
            vy4 enter = () -> { if (resumed(nav) && !saving) Apk2Hooks.openLocalConversation(nav, id); return qjb.a; };

            // ShareLinkItem: clipped background, combinedClickable (tap opens, long press shows the menu), 16/12/8/12 padding.
            em7 card = dc8.s(ee.s(BASE, shape), open ? colors.d.a : colors.d.b, shape);
            card = qgc.X(card, source, false, "显示菜单", show, null, enter, 412);
            is5 indication;
            if (open) { h.h0(SLOT + 36); h.q(false); indication = null; }
            else { h.h0(SLOT + 37); indication = (is5) h.j((ew8) (Object) es5.a); h.q(false); }
            card = kr1.M(es5.a(card, source, indication), 16f, 12f, 8f, 12f);

            column(h, zw7.c, zrc.o, s9a.u(BASE, 0f, 768f, 1));
            node(h, ne9.a((g00) (Object) zw7.a, (fa) (Object) zrc.m, h, 0), card);
            column(h, zw7.c, zrc.o, (em7) (Object) new oj6(1f, true));
            label(h, title, style(h, colors.a.f, 16, 24, -1), 2);
            h37.f(h, s9a.g(BASE, 4f));
            label(h, date, style(h, colors.a.e, 14, 22, -1), 1);
            end(h);
            node(h, kr0.d((ga) (Object) zrc.c, false), BASE);
            f11.H(show, null, false, null, null, null, null, (lz4) (Object) pac.N(SLOT + 38, (lz4) (composer, flags) -> {
                h25 ih = (h25) composer;
                ll5.a(r47.U(ELLIPSIS, 0, ih), "更多操作，" + title, l47.C(BASE, 90f), colors(ih).a.b, ih, 0, 0);
                return qjb.a;
            }, h), h, 0, 254);
            long offset = ((c6b) transform.getValue()).a;
            // Remembered like the host's: a fresh provider treats its first anchor as moved and dismisses the menu.
            mo8 position = (mo8) remembered(h, new sq0(value -> { transform.setValue(value); return qjb.a; }, dismiss));
            rz6.b(menu, null, dismiss, offset, position, kr1.l(0f, 15f, 1), 0L, 0L, 0f, null, new no8(30),
                    pac.N(SLOT + 39, (lz4) (composer, flags) -> {
                        h25 mh = (h25) composer;
                        long red = ((g9) colors(mh).f.b).b;
                        rz6.q(() -> { menu.c(); askDelete(row); return qjb.a; }, null, false, 0L, null,
                                slot(SLOT + 40, (inner, unused) -> {
                                    h25 ih = (h25) inner;
                                    ll5.a(r47.U(TRASH, 0, ih), null, s9a.n(BASE, 20f), red, ih, 0, 0);
                                    return qjb.a;
                                }), null,
                                slot(SLOT + 41, (inner, unused) -> {
                                    mza.b("删除", null, red, null, 0L, null, 0L, null, 0L, 0, false, 0, 0, null, null,
                                            (h25) inner, 0, 0, 262138);
                                    return qjb.a;
                                }), mh, 0, 2 | 4 | 8 | 16 | 64);
                        return qjb.a;
                    }, h), h, 0, 0, 2 | 64 | 128 | 256 | 512);
            end(h);
            end(h);
            if (index < count - 1) {
                h.h0(SLOT + 42);
                dc8.i(kr1.N(BASE, 16f, 0f, 0f, 0f, 14), 0f, ((f02) colors.b.c).a, h, 0, 0);
                h.q(false);
            } else {
                h.h0(SLOT + 43);
                h.q(false);
            }
            end(h);
        }

        void askDelete(LocalStore.Summary row) {
            if (saving) return;
            pendingDelete = row; dialog = DELETE; changed();
        }

        // ---- Dialogs (AppAlertDialog) ----

        void dialog(h25 h) {
            String which = dialog;
            vy4 dismiss = () -> { dialog = null; pendingDelete = null; changed(); return qjb.a; };
            if (DELETE.equals(which)) {
                // Shared links delete dialog: cancel and a destructive text action.
                h.h0(SLOT + 20);
                LocalStore.Summary target = pendingDelete;
                String title = sessionTitle(target);
                boolean showTime = "未命名会话".equals(title);
                for (LocalStore.Summary row : sessions) {
                    if (!row.id.equals(target.id) && sessionTitle(row).equals(title)) { showTime = true; break; }
                }
                String message = "「" + title + "」" + (showTime ? "（" + savedTime(target) + "）" : "")
                        + "\n删除后，这段本地会话无法找回。";
                xy4 actions = scope -> {
                    da d = (da) scope;
                    d.h(dismiss, true, 2, text("取消"));
                    d.h(() -> { dialog = null; pendingDelete = null; delete(target.id); return qjb.a; }, true, 3, text("删除"));
                    return qjb.a;
                };
                dc8.b(dismiss, text("确认删除吗？"), text(message), null, 0L, null, null, actions, h, 0, 8 | 16 | 32 | 64);
                h.q(false);
            } else if (which != null) {
                // DarkThemeDialog: divider, radio list in 8/4/8/4 spaced by 4, a single confirm action.
                h.h0(SLOT + 21);
                String title = MODEL.equals(which) ? "模型" : EFFORT.equals(which) ? "思考强度" : OUTPUT.equals(which) ? "输出上限" : "侧边栏显示";
                String setting = MODEL.equals(which) ? ApiViews.MODEL : EFFORT.equals(which) ? ApiViews.EFFORT
                        : OUTPUT.equals(which) ? ApiViews.MAX_TOKENS : "drawer_layout";
                Option[] options = MODEL.equals(which) ? MODELS : EFFORT.equals(which) ? EFFORTS : OUTPUT.equals(which) ? OUTPUTS : LAYOUTS;
                lz4 content = (composer, flags) -> {
                    h25 ch = (h25) composer;
                    revision.getValue();
                    column(ch, zw7.c, zrc.o, BASE);
                    qq.a.a(BASE, ch, 0);
                    column(ch, new i00(4f, true, (j00) (Object) new qc(23)), zrc.o, kr1.I(BASE, new r98(8f, 4f, 8f, 4f)));
                    for (Option option : options) {
                        oy5.t(null, option.label, option.value.equals(draft), 0L, () -> { draft = option.value; changed(); return qjb.a; }, ch, 0);
                    }
                    end(ch);
                    end(ch);
                    return qjb.a;
                };
                xy4 actions = scope -> {
                    ((da) scope).h(() -> {
                        String value = draft;
                        dialog = null; changed();
                        if (value != null && prefs != null && !value.equals(current(setting))) save(setting, value);
                        return qjb.a;
                    }, true, 1, text("确认"));
                    return qjb.a;
                };
                dc8.b(dismiss, text(title), (lz4) (Object) pac.N(SLOT + 22, content, h), kr1.n(0f, 12f, 0f, 4f, 5), 0L, null, null,
                        actions, h, 0, 16 | 32 | 64);
                h.q(false);
            } else {
                h.h0(SLOT + 23);
                h.q(false);
            }
        }

        String current(String setting) {
            if (ApiViews.MODEL.equals(setting)) return prefs.model;
            if (ApiViews.EFFORT.equals(setting)) return prefs.effort;
            if (ApiViews.MAX_TOKENS.equals(setting)) return Integer.toString(prefs.maxTokens);
            return prefs.drawerLayout;
        }
    }
}
