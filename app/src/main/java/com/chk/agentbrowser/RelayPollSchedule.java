package com.chk.agentbrowser;

import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** One serial relay timer, independent of the Android UI looper. */
final class RelayPollSchedule {
    interface Clock { long now(); }
    private final ScheduledThreadPoolExecutor worker;
    private final Clock clock;
    private final Runnable task;
    private ScheduledFuture<?> next;
    private long due=-1, ticket, lastStart=-1;
    RelayPollSchedule(ScheduledThreadPoolExecutor worker,Clock clock,Runnable task){
        this.worker=worker;this.clock=clock;this.task=task;
        worker.setRemoveOnCancelPolicy(true);
    }
    synchronized void schedule(long delay){
        long now=clock.now(),target=now+Math.max(0,delay);
        // elapsedRealtime includes sleep, unlike the executor's timer. Replace
        // overdue timers when a watchdog/network event arrives after suspension.
        if(next!=null && due<=target && due>=now-1000L)return;
        if(next!=null)next.cancel(false);
        long id=++ticket;
        due=target;
        next=worker.schedule(()->dispatch(id),Math.max(0,target-now),TimeUnit.MILLISECONDS);
    }
    synchronized void expedite(){
        schedule(lastStart<0?0:Math.max(0,1200L-(clock.now()-lastStart)));
    }
    private void dispatch(long id){
        synchronized(this){
            if(id!=ticket)return;
            next=null;due=-1;lastStart=clock.now();
        }
        task.run();
    }
    synchronized void cancel(){
        ticket++;
        if(next!=null)next.cancel(false);
        next=null;due=-1;lastStart=-1;
    }
}
