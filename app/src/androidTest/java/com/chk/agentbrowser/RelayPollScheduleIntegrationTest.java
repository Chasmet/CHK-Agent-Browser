package com.chk.agentbrowser;

import android.os.SystemClock;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public final class RelayPollScheduleIntegrationTest {
    @Test public void networkTimerProgressesWhileMainLooperIsBlocked(){
        ScheduledThreadPoolExecutor worker=new ScheduledThreadPoolExecutor(1);
        AtomicBoolean mainBlocked=new AtomicBoolean(),ranDuringBlock=new AtomicBoolean();
        CountDownLatch dispatched=new CountDownLatch(1);
        RelayPollSchedule schedule=new RelayPollSchedule(worker,SystemClock::elapsedRealtime,()->{
            ranDuringBlock.set(mainBlocked.get());dispatched.countDown();
        });
        try{
            InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{
                mainBlocked.set(true);
                schedule.schedule(0);
                try{assertTrue("relay timer must not wait for main looper",dispatched.await(3,TimeUnit.SECONDS));}
                catch(InterruptedException e){throw new AssertionError(e);}
                finally{mainBlocked.set(false);}
            });
            assertTrue(ranDuringBlock.get());
        }finally{schedule.cancel();worker.shutdownNow();}
    }
}
