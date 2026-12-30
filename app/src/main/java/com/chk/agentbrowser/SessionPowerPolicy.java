package com.chk.agentbrowser;

/** Elapsed time only. Commands, never heartbeats, start a short burst of faster polling. */
final class SessionPowerPolicy {
    private SessionPowerPolicy() {}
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
