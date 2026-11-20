package local.apk2.apimode;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.ContextWrapper;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Shared executors, preferences, and the key-entry and paid-send dialogs. */
public final class ApiViews {
    public static final ExecutorService IO = Executors.newSingleThreadExecutor();
    public static final ExecutorService NET = Executors.newCachedThreadPool();
    public static final Handler MAIN = new Handler(Looper.getMainLooper());

    public static final String MODEL = "model";
    public static final String EFFORT = "effort";
    public static final String CONFIRM_EACH = "confirm_each";
    /** max_tokens; "0" leaves the API default (8K, or 64K/128K with thinking). */
    public static final String MAX_TOKENS = "max_tokens";

    private ApiViews() {}

    /** Settings chosen on the API mode page. Read on a worker thread. */
    public static final class Prefs {
        public final String model;
        public final String effort;
        public final boolean confirmEach;
        public final String drawerLayout;
        public final int maxTokens;

        Prefs(String model, String effort, boolean confirmEach, String drawerLayout, int maxTokens) {
            this.maxTokens = maxTokens;
            this.drawerLayout = drawerLayout;
            this.model = model;
            this.effort = effort;
            this.confirmEach = confirmEach;
        }

        public static Prefs read(LocalStore store) {
            int maxTokens;
            try { maxTokens = Math.max(0, Integer.parseInt(store.setting(MAX_TOKENS, "0"))); }
            catch (NumberFormatException e) { maxTokens = 0; }
            return new Prefs(store.setting(MODEL, DeepSeekClient.FLASH), store.setting(EFFORT, "high"),
                    "1".equals(store.setting(CONFIRM_EACH, "0")), store.setting("drawer_layout", "mixed"), maxTokens);
        }
    }

    // ---- Dialogs ----

    public static void editKey(Activity activity, Runnable after) {
        EditText input = new EditText(activity);
        input.setSingleLine(true);
        input.setHint("sk-…");
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        if (android.os.Build.VERSION.SDK_INT >= 26) input.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        LinearLayout box = new LinearLayout(activity);
        int pad = dp(activity, 20);
        box.setPadding(pad, dp(activity, 8), pad, 0);
        box.addView(input, new LinearLayout.LayoutParams(-1, -2));
        AlertDialog dialog = new AlertDialog.Builder(activity).setTitle("DeepSeek API 密钥")
                .setMessage("密钥加密保存在本机，仅用于直接请求 api.deepseek.com。").setView(box)
                .setNegativeButton("取消", null)
                .setNeutralButton("清除", (d, w) -> updateKey(activity, null, after))
                .setPositiveButton("保存", (d, w) -> {
                    String value = input.getText().toString().trim();
                    input.getText().clear();
                    updateKey(activity, value, after);
                }).create();
        Window window = dialog.getWindow();
        if (window != null) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.show();
    }

    private static void updateKey(Activity activity, String value, Runnable after) {
        Context app = activity.getApplicationContext();
        IO.execute(() -> {
            String message;
            try (LocalStore store = new LocalStore(app)) {
                if (value == null) store.clearKey(); else store.saveKey(value);
                message = value == null ? "API 密钥已清除" : "API 密钥已保存在本机";
            } catch (Exception error) {
                message = "API 密钥保存失败，请检查格式";
            }
            String shown = message;
            MAIN.post(() -> {
                toast(app, shown);
                if (after != null) after.run();
            });
        });
    }

    /** Small paid-request confirmation; the chat itself stays on the host page. */
    public static AlertDialog confirm(Activity activity, String summary, Runnable ok, Runnable cancel) {
        TextView body = new TextView(activity);
        int pad = dp(activity, 24);
        body.setPadding(pad, dp(activity, 8), pad, 0);
        body.setText(summary);
        body.setTextSize(14);
        return new AlertDialog.Builder(activity).setTitle("使用 API 余额发送？").setView(body)
                .setNegativeButton("取消", (d, w) -> { if (cancel != null) cancel.run(); })
                .setOnCancelListener(d -> { if (cancel != null) cancel.run(); })
                .setPositiveButton("发送", (d, w) -> ok.run()).show();
    }

    public static void toast(Context context, String message) {
        Toast.makeText(context.getApplicationContext(), message, Toast.LENGTH_SHORT).show();
    }

    public static int dp(Context c, int dp) { return Math.round(dp * c.getResources().getDisplayMetrics().density); }

    public static Activity activity(Context context) {
        for (int i = 0; i < 16 && context != null; i++) {
            if (context instanceof Activity) return (Activity) context;
            if (!(context instanceof ContextWrapper)) break;
            context = ((ContextWrapper) context).getBaseContext();
        }
        return null;
    }
}
