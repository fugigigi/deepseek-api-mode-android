import java.util.Arrays;
import java.util.List;

public final class zr {
    private final int id;
    private final Integer parent;
    private final String role;
    private final String text;
    private final List<String> attachments;
    public zr(int id, Integer parent, String role, String text, String... attachments) {
        this.id = id;
        this.parent = parent;
        this.role = role;
        this.text = text;
        this.attachments = Arrays.asList(attachments);
    }
    public int w() { return id; }
    public Integer y() { return parent; }
    public String C() { return role; }
    public String j() { return text; }
    public List<String> p() { return attachments; }
}
