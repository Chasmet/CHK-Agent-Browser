package com.chk.agentbrowser;

import java.util.ArrayList;

/** Deterministic main-thread queue and late timer simulation. No real network. */
public final class BrowserLoadQueueChecks {
    private static final ArrayList<Runnable> timers=new ArrayList<>();
    private static final BrowserLoadQueue<Object> queue=new BrowserLoadQueue<>(new BrowserLoadQueue.Timer(){
        public void schedule(Runnable timer){timers.add(timer);}
        public void remove(Runnable timer){timers.remove(timer);}
    });
    private static final StringBuilder trace=new StringBuilder();
    private static void submit(Object tab,String operation){
        queue.submit(tab,()->trace.append(operation),reason->trace.append('!').append(operation));
    }
    private static void check(String expected,int deadlines){
        if(!expected.equals(trace.toString())||deadlines!=timers.size())
            throw new AssertionError("Expected "+expected+" / "+deadlines+", saw "+trace+" / "+timers.size());
        trace.setLength(0);
    }
    public static void main(String[] args){
        Object a=new Object(),b=new Object();
        submit(a,"a");check("a",0);
        queue.begin(a,1);submit(a,"a");queue.started(a,1);submit(a,"b");
        queue.started(b,1);submit(b,"c");check("",3);
        Runnable late=timers.get(0);
        queue.ready(a,0);check("",3);
        queue.ready(a,1);late.run();queue.ready(a,1);check("ab",1);
        queue.ready(b,1);check("c",0);
        queue.started(a,2);submit(a,"d");submit(a,"e");
        Runnable expired=timers.remove(0);expired.run();expired.run();check("!d",1);
        queue.ready(a,2);check("e",0);
        queue.started(a,3);submit(a,"f");queue.started(a,4);check("!f",0);
        submit(a,"g");queue.deselect(a);check("!g",0);
        submit(a,"h");queue.cancel(a,"closed");queue.ready(a,4);check("!h",0);
        queue.begin(a,5);queue.submit(a,()->queue.begin(a,6),reason->{throw new AssertionError(reason);});
        submit(a,"i");queue.ready(a,5);check("!i",0);
        submit(a,"j");queue.close();queue.ready(a,6);check("!j",0);
        if(queue.loading(a)||queue.loading(b))throw new AssertionError("Tab leaked");
        System.out.println("PASS: browser queue, document guard, independent deadlines, tab switches and stop");
    }
}
