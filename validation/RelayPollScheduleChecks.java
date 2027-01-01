package com.chk.agentbrowser;

import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

public final class RelayPollScheduleChecks {
    private static void check(boolean value,String message){if(!value)throw new AssertionError(message);}
    private static long now(){return TimeUnit.NANOSECONDS.toMillis(System.nanoTime());}
    public static void main(String[] args)throws Exception{
        ScheduledThreadPoolExecutor worker=new ScheduledThreadPoolExecutor(1);
        try{
            AtomicInteger calls=new AtomicInteger(),active=new AtomicInteger(),peak=new AtomicInteger();
            CountDownLatch first=new CountDownLatch(1),release=new CountDownLatch(1),second=new CountDownLatch(1);
            RelayPollSchedule timer=new RelayPollSchedule(worker,RelayPollScheduleChecks::now,()->{
                int current=active.incrementAndGet();peak.accumulateAndGet(current,Math::max);
                try{
                    int count=calls.incrementAndGet();
                    if(count==1){first.countDown();release.await(5,TimeUnit.SECONDS);}
                    else if(count==2)second.countDown();
                }catch(InterruptedException e){Thread.currentThread().interrupt();}
                finally{active.decrementAndGet();}
            });
            timer.schedule(5000);
            timer.schedule(0);
            check(first.await(2,TimeUnit.SECONDS),"earlier timer must win without UI");
            for(int i=0;i<100;i++){timer.schedule(0);timer.schedule(5000);}
            check(calls.get()==1,"no overlapping network round");
            release.countDown();
            check(second.await(2,TimeUnit.SECONDS),"recovery signal survives active round");
            Thread.sleep(100);
            check(calls.get()==2&&peak.get()==1,"reconnect storm coalesced");
            timer.schedule(300);
            timer.cancel();
            Thread.sleep(400);
            check(calls.get()==2,"stop invalidates scheduled round");
            timer.schedule(0);
            long limit=now()+2000;
            while(calls.get()<3&&now()<limit)Thread.sleep(10);
            check(calls.get()==3,"explicit restart");
            for(int i=0;i<100;i++)timer.expedite();
            Thread.sleep(300);
            check(calls.get()==3,"expedite respects pacing");
            timer.cancel();

            AtomicLong syntheticClock=new AtomicLong(100000);
            CountDownLatch resumed=new CountDownLatch(1);
            RelayPollSchedule sleeping=new RelayPollSchedule(worker,syntheticClock::get,resumed::countDown);
            sleeping.schedule(30000);
            syntheticClock.addAndGet(60000);
            sleeping.expedite();
            check(resumed.await(2,TimeUnit.SECONDS),"elapsed sleep forces overdue timer");
            sleeping.cancel();
            System.out.println("Render watchdog: serialization, recovery, cancellation, pacing, elapsed sleep OK");
        }finally{worker.shutdownNow();}
    }
}
