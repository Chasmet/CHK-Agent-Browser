package com.chk.agentbrowser;

import android.app.Instrumentation;
import android.webkit.WebView;
import android.webkit.ValueCallback;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public final class AgentControlSafetyTest {
    @Test public void visionCoordinatesRoundTripAndRespectTheLastPixel()throws Exception{
        assertFalse(AgentPointer.imageSpace("view_pixels"));
        assertFalse(AgentPointer.imageSpace("view"));
        assertTrue(AgentPointer.imageSpace("image_pixels"));
        assertTrue(AgentPointer.imageSpace("image"));
        JSONObject point=new JSONObject().put("x",359.5);
        assertEquals(719f,AgentPointer.point(point,"x",2,720),0.0001f);
        for(Object value:new Object[]{-1,360,359.999999999,"10"}){
            try{
                AgentPointer.point(point.put("x",value),"x",2,720);
                fail("Invalid or rounded-outside coordinate accepted: "+value);
            }catch(Exception expected){assertNotNull(expected.getMessage());}
        }
    }

    @Test public void noFalseEvidenceFromMissingAmbiguousOrTruncatedFields()throws Exception{
        JSONObject input=new JSONObject().put("selector","#name");
        JSONObject expect=new JSONObject().put("field_value","");
        JSONObject field=new JSONObject().put("selector","#name");
        JSONArray controls=new JSONArray().put(field);
        JSONObject after=new JSONObject().put("keyboard",new JSONObject().put("controls",controls));
        assertFalse(AgentControl.matches(expect,after,input));
        field.put("value","");
        assertTrue(AgentControl.matches(expect,after,input));
        field.put("value_truncated",true);
        assertFalse(AgentControl.matches(expect,after,input));
        field.put("value_truncated",false);
        controls.put(new JSONObject(field.toString()));
        assertFalse(AgentControl.matches(expect,after,input));
    }

    @Test public void sameUrlReloadBeforeProofPreventsAStaleClick()throws Exception{
        Instrumentation ins=InstrumentationRegistry.getInstrumentation();
        AtomicReference<WebView> web=new AtomicReference<>();
        AtomicReference<String> result=new AtomicReference<>();
        AtomicInteger clicks=new AtomicInteger();
        CountDownLatch done=new CountDownLatch(1);
        ins.runOnMainSync(()->{
            WebView target=new WebView(ins.getTargetContext()){
                @Override public void evaluateJavascript(String script,ValueCallback<String> reply){
                    if(script.contains("el.click();return"))clicks.incrementAndGet();
                    BrowserWebState.remember(this,"https://fixture.example/");
                    reply.onReceiveValue("\"WAIT\"");
                }
            };
            web.set(target);
            try{
                JSONObject args=new JSONObject().put("selector","#send").put("expected_text","Sent");
                VerifiedClick.run(target,args,WorkspaceCommands.UI,(ok,text)->{result.set(text);done.countDown();});
            }catch(Exception e){throw new AssertionError(e);}
        });
        try{
            assertTrue(done.await(3,TimeUnit.SECONDS));
            JSONObject out=new JSONObject(result.get());
            assertEquals("stale_target",out.getString("state"));
            assertFalse(out.getBoolean("action_sent"));
            assertEquals(0,clicks.get());
        }finally{ins.runOnMainSync(()->{BrowserWebState.close(web.get());web.get().destroy();});}
    }
}
