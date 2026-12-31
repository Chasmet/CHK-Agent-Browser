package com.chk.agentbrowser;

/** Elapsed time only. Commands, never heartbeats, start a short burst of faster polling. */
final class SessionPowerPolicy {
    private SessionPowerPolicy() {}
    /**
     * Confined to each transport's main handler. A network or wake signal may
     * arrive while an old request is still in flight, or just before its
     * completion posts the next delay. Only starting a new poll consumes it.
     * This carries no command, never clears error counters or retries an action.
     */
    static final class ResumeSignal {
        private boolean pending;
        private long lastDispatch = -1;
        void request() { pending = true; }
        void clear() { pending = false; lastDispatch = -1; }
        long nextDelay(long now, long normal) {
            if (!pending) return normal;
            long wait = lastDispatch < 0 || lastDispatch > now ? 0
                : Math.max(0L, 1200L - (now - lastDispatch));
            return Math.min(normal, wait);
        }
        void dispatched(long now) {
            if (pending) lastDispatch = now;
            pending = false;
        }
    }

    /** Retry transient connection failures promptly, with a ceiling for extended outages. */
    static long local3Backoff(int failures,String error){
        if(error!=null&&error.startsWith("HTTP 4"))return 45000L;
        return Math.min(45000L,750L << Math.min(6,Math.max(0,failures-1)));
    }
    static boolean recent(long last, long now) {
        return last >= 0 && last <= now && now - last < 120_000L;
    }
    static long leaseMs(boolean active, boolean eco, boolean executing, long last, long now) {
        if (!active) return 0L;
        if (!eco) return 120_000L;
        // The maintenance loop runs every 30 s. Protect the immediate command and
        // delivery of its reply even if the command starts in between two checks.
        if (executing) return 60_000L;
        if (last < 0 || last > now) return 0L;
        return Math.max(0L, 30_000L - (now - last));
    }
}
