package com.chk.agentbrowser;
public final class TransferMeterChecks {
    static void eq(long a,long b){if(a!=b)throw new AssertionError(a+" != "+b);}
    public static void main(String[] args){
        eq(-1,TransferMeter.percent(100,-1));eq(-1,TransferMeter.percent(0,0));
        eq(50,TransferMeter.percent(3000000000L,6000000000L));eq(100,TransferMeter.percent(52,51));
        eq(0,TransferMeter.percent(0,488000000));eq(99,TransferMeter.percent(487915143,487915144));
        eq(-1,TransferMeter.remaining(2,-1,10));eq(-1,TransferMeter.remaining(2,20,0));
        eq(2,TransferMeter.remaining(2,20,10));eq(0,TransferMeter.remaining(20,20,10));
        TransferMeter m=new TransferMeter();eq(0,m.sample(0,0));eq(1000,m.sample(1000,1000));
        eq(1000,m.sample(1000,1200));eq(0,m.sample(1000,2000));eq(1000,m.sample(2000,3000));
        eq(0,m.sample(0,4000));eq(0,m.sample(400000,40000));
        System.out.println("PASS: transfer meter, unknown length, 6 GB, stalls, retries, ETA (17 checks)");
    }
}
