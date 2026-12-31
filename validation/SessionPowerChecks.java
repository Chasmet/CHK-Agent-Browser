package com.chk.agentbrowser;

public final class SessionPowerChecks {
    private static void check(boolean ok) {
        if (!ok) throw new AssertionError("Unexpected session power decision");
    }
    public static void main(String[] args) {
        check(SessionPowerPolicy.local3Backoff(1, "timeout")==750L);
        check(SessionPowerPolicy.local3Backoff(2, null)==1500L);
        check(SessionPowerPolicy.local3Backoff(8, "HTTP 502")==45000L);
        check(SessionPowerPolicy.local3Backoff(1, "HTTP 429")==45000L);
        check(SessionPowerPolicy.local3Backoff(1, "HTTP 401")==45000L);
        check(!SessionPowerPolicy.recent(-1, 0));
        check(!SessionPowerPolicy.recent(3, 2));
        check(SessionPowerPolicy.recent(20, 120019));
        check(!SessionPowerPolicy.recent(20, 120020));
        check(SessionPowerPolicy.leaseMs(false, false, true, 1, 1) == 0);
        check(SessionPowerPolicy.leaseMs(false, true, true, 1, 1) == 0);
        check(SessionPowerPolicy.leaseMs(true, false, false, -1, 1) == 120000);
        check(SessionPowerPolicy.leaseMs(true, true, false, -1, 1) == 0);
        check(SessionPowerPolicy.leaseMs(true, true, true, 42, 90000) > 30000);
        check(SessionPowerPolicy.leaseMs(true, true, false, 42, 42) == 30000);
        check(SessionPowerPolicy.leaseMs(true, true, false, 42, 30041) == 1);
        check(SessionPowerPolicy.leaseMs(true, true, false, 42, 30042) == 0);
        check(SessionPowerPolicy.leaseMs(true, true, false, 42, 1) == 0);
        SessionPowerPolicy.ResumeSignal wake = new SessionPowerPolicy.ResumeSignal();
        check(wake.nextDelay(0, 45000) == 45000);
        wake.request();
        check(wake.nextDelay(0, 45000) == 0);
        // An older poll finishes and overwrites the scheduler. No new poll
        // has started yet, so the wake-up is still pending.
        check(wake.nextDelay(300, 24000) == 0);
        wake.dispatched(300);
        check(wake.nextDelay(350, 24000) == 24000);
        wake.request();
        wake.request();
        check(wake.nextDelay(400, 45000) == 1100);
        check(wake.nextDelay(400, 200) == 200);
        check(wake.nextDelay(1500, 45000) == 0);
        wake.dispatched(1500);
        check(wake.nextDelay(1501, 45000) == 45000);
        wake.request();
        wake.clear();
        check(wake.nextDelay(1550, 45000) == 45000);
        wake.request();
        check(wake.nextDelay(1550, 45000) == 0);
        System.out.println("PASS: bounded CPU leases, eco, stop and reconnect races (28 checks)");
    }
}
