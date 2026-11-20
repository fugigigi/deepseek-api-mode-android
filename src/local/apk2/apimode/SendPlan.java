package local.apk2.apimode;

import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;

/** Immutable branch, context window and effective options shared by confirmation and transport. */
public final class SendPlan {
    private final Conversation prepared;
    public final String head;
    public final boolean prefix;
    public final DeepSeekClient.Options options;
    /** Estimated input tokens of the window, excluding parsed file text and tool results. */
    public final long tokens;
    public final Conversation.Window window;
    /** The window starts somewhere other than in the last confirmed request. */
    public final boolean windowChanged;
    public final int skipped;
    public final boolean switchedToFlash;
    public final boolean toolContinuation;
    public final boolean hasFiles;

    public SendPlan(Conversation tree, String head, boolean prefix, DeepSeekClient.Options selected, boolean toolContinuation) {
        prepared = tree;
        this.head = head;
        this.toolContinuation = toolContinuation;
        this.prefix = prefix;
        DeepSeekClient.Options effective = prefix ? selected.with(selected.model, false, false)
                : toolContinuation ? selected.with(DeepSeekClient.FLASH, selected.thinking, false) : selected;
        window = tree.contextWindow(head, prefix, Pricing.contextBudget(effective.outputBudget()));
        hasFiles = tree.hasFiles(head, window.from);
        options = toolContinuation ? effective : effective.forFlashFeatures(hasFiles);
        switchedToFlash = !selected.model.equals(options.model);
        tokens = window.tokens;
        String previous = tree.contextFrom();
        windowChanged = window.truncated() && !window.from.equals(previous);
        skipped = tree.missingAttachments(head, window.from).size();
    }

    /** Upper bound in yuan: every input token misses the cache and the reply uses its whole output budget. */
    public double maxCost(boolean peak) {
        return Pricing.maxCost(options.model, tokens, options.outputBudget(), peak);
    }

    public List<String[]> pendingUploads() { return prepared.pendingUploads(head, window.from); }

    /** Empty failure restores the original branch and its consent flag, retaining completed historical uploads. */
    public Conversation rollback(Conversation before, Conversation uploaded) throws JSONException {
        Conversation restored = before;
        for (String[] file : pendingUploads()) {
            if (!before.has(file[0])) continue;
            int index = Integer.parseInt(file[1]);
            String id = uploaded.attachments(file[0]).get(index).fileId;
            if (id != null) restored = restored.withFileId(file[0], index, id);
        }
        return restored;
    }

    /** Files uploaded for a message that the rollback discards; nothing references them any more. */
    public List<String> orphanedUploads(Conversation before, Conversation uploaded) {
        List<String> ids = new ArrayList<>();
        for (String[] file : pendingUploads()) {
            if (before.has(file[0]) || !uploaded.has(file[0])) continue;
            String id = uploaded.attachments(file[0]).get(Integer.parseInt(file[1])).fileId;
            if (id != null) ids.add(id);
        }
        return ids;
    }

    public JSONArray messages(Conversation uploaded) throws JSONException {
        return uploaded.requestMessages(head, true, prefix, window.from);
    }
}
