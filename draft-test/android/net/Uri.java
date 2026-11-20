package android.net;

/** JVM double for the parse/string round trip used by draft chips. */
public final class Uri {
    private final String text;
    private Uri(String text) { this.text = text; }
    public static Uri parse(String text) { return new Uri(text); }
    @Override public String toString() { return text; }
}
