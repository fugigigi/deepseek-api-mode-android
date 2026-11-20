package local.apk2.apimode;

import java.util.Calendar;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Price list and token estimates from api-docs.deepseek.com (quick_start/pricing and token_usage,
 * checked 2026-11-20). Estimates only; the bill follows the usage the API reports.
 */
public final class Pricing {
    /** Context length of both models. */
    public static final long CONTEXT_TOKENS = 1_000_000;
    /** Room for parsed attachment text and tool results that cannot be measured before sending. */
    public static final long CONTEXT_MARGIN = 64_000;
    /** The vision guide caps one image at roughly this many input tokens. */
    public static final long IMAGE_TOKENS = 1_024;
    private static final TimeZone BEIJING = TimeZone.getTimeZone("Asia/Shanghai");
    // Peak yuan per million tokens: cache hit input, cache miss input, output. Off-peak is half.
    private static final double[] FLASH = {0.04, 2.0, 8.0};
    private static final double[] PRO = {0.30, 9.0, 27.0};

    private Pricing() {}

    /** About 0.6 token per CJK character and 0.3 per other character. */
    public static long estimateTokens(CharSequence text) {
        if (text == null) return 0;
        double tokens = 0;
        for (int i = 0; i < text.length();) {
            int c = Character.codePointAt(text, i);
            tokens += c >= 0x2E80 ? 0.6 : 0.3;
            i += Character.charCount(c);
        }
        return (long) Math.ceil(tokens);
    }

    /** Output the API may produce when max_tokens is not sent (create-chat-completion docs). */
    public static long defaultOutput(boolean thinking, String effort) {
        return !thinking ? 8_192 : "max".equals(effort) ? 131_072 : 65_536;
    }

    /** Input budget left once the reply and the unmeasured margin are reserved. */
    public static long contextBudget(long output) {
        return CONTEXT_TOKENS - output - CONTEXT_MARGIN;
    }

    /** Weekdays 9:00-12:00 and 14:00-18:00 Beijing time. Holidays are treated as peak, the upper bound. */
    public static boolean peak(long millis) {
        Calendar time = Calendar.getInstance(BEIJING, Locale.ROOT);
        time.setTimeInMillis(millis);
        int day = time.get(Calendar.DAY_OF_WEEK);
        if (day == Calendar.SATURDAY || day == Calendar.SUNDAY) return false;
        int hour = time.get(Calendar.HOUR_OF_DAY);
        return (hour >= 9 && hour < 12) || (hour >= 14 && hour < 18);
    }

    /** Upper bound: every input token misses the cache and the reply uses its whole output budget. */
    public static double maxCost(String model, long input, long output, boolean peak) {
        double[] price = prices(model);
        return scale((input * price[1] + output * price[2]) / 1_000_000d, peak);
    }

    public static double actualCost(String model, long cachedInput, long uncachedInput, long output, boolean peak) {
        double[] price = prices(model);
        return scale((cachedInput * price[0] + uncachedInput * price[1] + output * price[2]) / 1_000_000d, peak);
    }

    /** "¥0.31", "¥0.012"; small amounts keep three decimals so they do not read as free. */
    public static String yuan(double value) {
        if (value > 0 && value < 0.001) return "<¥0.001";
        return String.format(Locale.ROOT, value < 0.1 ? "¥%.3f" : "¥%.2f", value);
    }

    /** "8,000 token" below ten thousand, otherwise "15.2 万 token". */
    public static String tokens(long value) {
        if (value < 10_000) return String.format(Locale.ROOT, "%,d token", value);
        return String.format(Locale.ROOT, "%.1f 万 token", value / 10_000d);
    }

    private static double[] prices(String model) {
        return DeepSeekClient.PRO.equals(model) ? PRO : FLASH;
    }

    private static double scale(double peakCost, boolean peak) {
        return peak ? peakCost : peakCost / 2;
    }
}
