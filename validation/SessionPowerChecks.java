package com.chk.agentbrowser;

public final class SessionPowerChecks {
    private static void check(boolean ok) {
        if (!ok) throw new AssertionError("Unexpected session power decision");
    }
    public static void main(String[] args) {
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
        System.out.println("PASS: screen-off polling window, bounded CPU leases, eco and stop (13 checks)");
    }
}
