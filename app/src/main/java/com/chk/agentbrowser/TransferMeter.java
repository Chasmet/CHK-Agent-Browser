package com.chk.agentbrowser;

/** Monotonic samples only. Cached observations never create imaginary throughput. */
final class TransferMeter {
    private long time=-1, bytes;
    private double rate;
    long sample(long count,long now) {
        if(time<0 || now<time || count<bytes || now-time>15000) {
            rate=0;
        } else {
            if(now-time<500)return (long)rate;
            double instant=1000d*(count-bytes)/(now-time);
            rate=instant==0 ? 0 : (rate==0?instant:rate*.55+instant*.45);
        }
        bytes=count;time=now;
        return (long)rate;
    }
    static int percent(long count,long total){
        if(total<=0||count<0)return -1;
        return (int)Math.min(100,100d*count/total);
    }
    static long remaining(long count,long total,long speed){
        if(speed<=0||total<=0||count<0||count>total)return -1;
        return (long)Math.ceil((double)(total-count)/speed);
    }
}
