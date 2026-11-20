package local.apk2.apimode;

import java.io.IOException;

/** Main-thread send admission, plus a cancellation handoff to the network worker. */
public final class SendState {
    private Ticket current;
    private boolean closed;

    public Ticket reserve() {
        if (closed || current != null) return null;
        return current = new Ticket();
    }

    public boolean busy() { return current != null; }
    public boolean owns(Ticket ticket) { return ticket != null && current == ticket; }
    public boolean approve(Ticket ticket) {
        if (!owns(ticket) || ticket.approved) return false;
        ticket.approved = true;
        return true;
    }
    public void release(Ticket ticket) {
        if (owns(ticket)) current = null;
    }
    public void stop() {
        Ticket ticket = current;
        current = null;
        if (ticket != null) ticket.cancel();
    }
    public void close() { closed = true; stop(); }

    public static final class Ticket {
        private boolean approved; // main thread only
        private boolean cancelled;
        private DeepSeekClient.Call stage;

        /** Register BEFORE opening a URI/connection. A stop between two stages also wins. */
        public synchronized DeepSeekClient.Call nextCall() throws IOException {
            if (cancelled) throw new IOException("Request cancelled");
            return stage = new DeepSeekClient.Call();
        }
        private void cancel() {
            DeepSeekClient.Call call;
            synchronized (this) {
                cancelled = true;
                call = stage;
            }
            if (call != null) call.cancel();
        }
    }
}
