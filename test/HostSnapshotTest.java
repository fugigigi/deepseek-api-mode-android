import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import local.apk2.apimode.Conversation;
import local.apk2.apimode.HostSnapshot;

public final class HostSnapshotTest {
    public static void main(String[] args) throws Exception {
        zr root = new zr(1, Integer.MIN_VALUE, "USER", "Question");
        zr a = new zr(2, 1, "ASSISTANT", "Only selected branch", "attachment");
        zr b = new zr(3, 1, "ASSISTANT", "Sibling must not be sent");
        wk2 host = new wk2(new wk2.Session(2, Arrays.asList(b, root, a)));
        Conversation snapshot = HostSnapshot.read(host, "Original title");
        if (!"Original title".equals(snapshot.title()) || !"Question".equals(HostSnapshot.read(host, "").title())) throw new AssertionError("Imported title");
        if (!snapshot.partial() || !snapshot.head().equals("2") || snapshot.path("2").size() != 2
                || snapshot.missingAttachments("2").size() != 1
                || snapshot.serialize().contains("Sibling must not be sent")) throw new AssertionError("Branch capture");
        // A parent that has not arrived yet reads as "still loading", not as a damaged conversation.
        notReady(new wk2(new wk2.Session(2, Collections.singletonList(a))));
        reject(new wk2(new wk2.Session(2, Arrays.asList(root, a, a))));
        reject(new wk2(new wk2.Session(2, Arrays.asList(new zr(1, 2, "USER", "Cycle"), a))));

        // Long conversations are imported whole: 3,000 rows and well over the old 256,000-character cap.
        List<zr> rows = new ArrayList<>();
        String chunk = new String(new char[200]).replace('\0', '长');
        for (int i = 1; i <= 3000; i++) rows.add(new zr(i, i == 1 ? Integer.MIN_VALUE : i - 1, i % 2 == 1 ? "USER" : "ASSISTANT", chunk));
        Conversation big = HostSnapshot.read(new wk2(new wk2.Session(3000, rows)), "Long");
        if (big.path("3000").size() != 3000) throw new AssertionError("Long branch import");
        System.out.println("PASS: read-only host adapter selects the parent chain, imports long branches and rejects damaged graphs");
    }

    private static void reject(wk2 invalid) throws Exception {
        try { HostSnapshot.read(invalid, null); }
        catch (IllegalArgumentException expected) { if (!HostSnapshot.notReady(expected)) return; }
        throw new AssertionError("Invalid graph captured");
    }

    private static void notReady(wk2 loading) throws Exception {
        try { HostSnapshot.read(loading, null); }
        catch (IllegalStateException expected) { if (HostSnapshot.notReady(expected)) return; }
        throw new AssertionError("Loading graph not reported as loading");
    }
}
