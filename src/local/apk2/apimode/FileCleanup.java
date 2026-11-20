package local.apk2.apimode;

import android.content.Context;
import java.util.Collection;
import java.util.List;

/** Deletes Files API uploads that no local conversation references any more. */
public final class FileCleanup {
    public interface Done { void remaining(int count); }

    private FileCleanup() {}

    /** Queues {@code fileIds} (if any) and retries every queued deletion off the main thread. */
    public static void run(Context context, Collection<String> fileIds, Done done) {
        if (context == null) return;
        Context app = context.getApplicationContext();
        ApiViews.NET.execute(() -> {
            int left;
            try (LocalStore store = new LocalStore(app)) {
                if (fileIds != null && !fileIds.isEmpty()) store.queueFileDeletes(fileIds);
                left = drain(store);
            } catch (RuntimeException e) {
                left = -1;
            }
            int result = left;
            if (done != null) ApiViews.MAIN.post(() -> done.remaining(result));
        });
    }

    /** Returns how many deletions are still queued. Without a key nothing can be deleted yet. */
    static int drain(LocalStore store) {
        List<String> ids = store.pendingFileDeletes();
        if (ids.isEmpty()) return 0;
        String key;
        try { key = store.readKey(); } catch (Exception e) { key = null; }
        if (key == null) return ids.size();
        int left = 0;
        for (String id : ids) {
            try {
                new DeepSeekClient.Call().deleteFile(key, id);
                store.fileDeleted(id);
            } catch (IllegalArgumentException malformed) {
                store.fileDeleted(id);
            } catch (Exception e) {
                left++;
            }
        }
        return left;
    }
}
