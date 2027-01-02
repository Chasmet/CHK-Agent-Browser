package com.chk.agentbrowser;

import android.app.Instrumentation;
import android.content.Context;
import android.content.MutableContextWrapper;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.os.ParcelFileDescriptor;
import android.os.PowerManager;
import android.view.View;
import android.webkit.WebView;
import android.widget.FrameLayout;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.Assert.*;

/** Real Chromium on a non-mirroring virtual display, not a mocked DOM. */
@RunWith(AndroidJUnit4.class)
public final class BackgroundWebDisplayTest {
    private final Instrumentation ins=InstrumentationRegistry.getInstrumentation();
    private final Context app=ins.getTargetContext();
    private String evaluate(WebView web,String script)throws Exception{
        CountDownLatch done=new CountDownLatch(1);AtomicReference<String> result=new AtomicReference<>();
        ins.runOnMainSync(()->web.evaluateJavascript(script,v->{result.set(v);done.countDown();}));
        assertTrue("JavaScript did not respond",done.await(5,TimeUnit.SECONDS));return result.get();
    }
    private void waitVisible(WebView w)throws Exception{
        for(int i=0;i<30;i++){if("\"visible\"".equals(evaluate(w,"document.visibilityState")))return;Thread.sleep(150);}
        fail("Chromium stayed hidden on private display: "+BackgroundWebDisplay.status());
    }
    private void frames(WebView w)throws Exception{
        evaluate(w,"window.__probeFrames=0;void requestAnimationFrame(function f(){if(++window.__probeFrames<30)requestAnimationFrame(f)})");
        for(int i=0;i<30;i++){if(Integer.parseInt(evaluate(w,"window.__probeFrames"))>=2)return;Thread.sleep(150);}
        fail("requestAnimationFrame did not run: "+BackgroundWebDisplay.status());
    }
    private JSONObject observe(WebView web)throws Exception{
        CountDownLatch done=new CountDownLatch(1);AtomicReference<JSONObject> observation=new AtomicReference<>();AtomicReference<String> error=new AtomicReference<>();
        ins.runOnMainSync(()->AgentVision.observeWeb(app,web,new AgentVision.Observation(){public void ready(JSONObject info){observation.set(info);done.countDown();}public void failed(String e){error.set(e);done.countDown();}}));
        assertTrue(done.await(6,TimeUnit.SECONDS));assertNotNull(error.get(),observation.get());return observation.get();
    }
    private Bitmap capture(WebView web,JSONObject info)throws Exception{
        CountDownLatch done=new CountDownLatch(1);AtomicReference<Bitmap> pixels=new AtomicReference<>();AtomicReference<String> error=new AtomicReference<>();
        ins.runOnMainSync(()->PrivateWebCapture.capture(app,web,info,(ok,text)->{},new PrivateWebCapture.Result(){public void ready(Bitmap b){pixels.set(b);done.countDown();}public void unavailable(String e){error.set(e);done.countDown();}}));
        assertTrue("Capture timed out",done.await(12,TimeUnit.SECONDS));assertNotNull(error.get(),pixels.get());assertEquals("persistent_virtual_display",info.getString("capture_engine"));return pixels.get();
    }
    private void shell(String command)throws Exception{
        try(java.io.InputStream in=new ParcelFileDescriptor.AutoCloseInputStream(ins.getUiAutomation().executeShellCommand(command))){byte[] buffer=new byte[512];while(in.read(buffer)!=-1){}}
    }
    @Test public void visibleFramesFreshCaptureAndIdentitySurviveRepeatedReparentAndScreenSleep()throws Exception{
        AgentClient client=AgentClient.get(app);boolean oldPreview=client.isPreviewAllowed();AtomicReference<WebView> ref=new AtomicReference<>();AtomicReference<FrameLayout> parent=new AtomicReference<>();AtomicReference<String> identity=new AtomicReference<>();
        boolean wasRunning=BackgroundWebDisplay.running();assertFalse("Test requires an isolated display owner",wasRunning);
        ins.runOnMainSync(()->{
            client.setPreviewAllowed(true);BackgroundWebDisplay.start(app,()->true);
            if(android.os.Build.VERSION.SDK_INT>=29)android.graphics.HardwareRenderer.setDrawingEnabled(true);
            FrameLayout box=new FrameLayout(app);WebView web=new WebView(new MutableContextWrapper(app));web.getSettings().setJavaScriptEnabled(true);web.getSettings().setDomStorageEnabled(true);web.setWebViewClient(new android.webkit.WebViewClient());
            box.addView(web,new FrameLayout.LayoutParams(480,640));box.measure(View.MeasureSpec.makeMeasureSpec(480,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(640,View.MeasureSpec.EXACTLY));box.layout(0,0,480,640);
            ref.set(web);parent.set(box);identity.set(BrowserTabIds.id(web));
        });
        WebView web=ref.get();
        try{
            WebFixture.load(ins,web,"https://private-render.test/","<html><head><meta name='viewport' content='width=device-width,initial-scale=1'></head><body style='margin:0;background:red'><div id='color' style='position:fixed;top:50%;width:100%;height:50%;background:blue'></div><input id='draft' value='keep-me'><button id='launch' onclick=\"document.querySelector('#modal').style.display='block';requestAnimationFrame(()=>document.querySelector('#modal').style.opacity=1)\">Open</button><div id='modal' style='display:none;opacity:0;transition:opacity .15s'><button id='hour' onclick=\"this.textContent='17:30'\">Hour</button></div></body></html>","!!document.querySelector('#draft')");
            evaluate(web,"document.querySelector('#draft').value='unsaved-draft';localStorage.setItem('test','session-kept');window.__identity='same-document'");
            int display=-1;for(int pass=0;pass<3;pass++){
                ins.runOnMainSync(()->BackgroundWebDisplay.ensure(web));waitVisible(web);frames(web);
                int next=BackgroundWebDisplay.status().getInt("display_id");assertTrue(next>=0);if(display<0)display=next;else assertEquals(display,next);
                assertEquals("\"same-document\"",evaluate(web,"window.__identity"));assertEquals("\"unsaved-draft\"",evaluate(web,"document.querySelector('#draft').value"));
                assertEquals(identity.get(),BrowserTabIds.id(web));
                if(pass==0){Bitmap first=capture(web,observe(web));try{int blue=first.getPixel(first.getWidth()/2,first.getHeight()*3/4);assertTrue(Color.blue(blue)>180&&Color.red(blue)<80);}finally{first.recycle();}
                    evaluate(web,"document.querySelector('#color').style.background='lime';document.querySelector('#launch').click()");Thread.sleep(400);
                    assertEquals("\"1\"",evaluate(web,"getComputedStyle(document.querySelector('#modal')).opacity"));
                    evaluate(web,"document.querySelector('#hour').click()");assertEquals("\"17:30\"",evaluate(web,"document.querySelector('#hour').innerText"));
                    Bitmap second=capture(web,observe(web));try{int green=second.getPixel(second.getWidth()/2,second.getHeight()*3/4);assertTrue(Color.green(green)>180&&Color.blue(green)<80);}finally{second.recycle();}
                }
                ins.runOnMainSync(()->{BackgroundWebDisplay.release(web,true);assertSame(parent.get(),web.getParent());assertSame(app,((MutableContextWrapper)web.getContext()).getBaseContext());});
            }
            // Screen power is independent of the private display; no real website or publication.
            ins.runOnMainSync(()->BackgroundWebDisplay.ensure(web));waitVisible(web);
            PowerManager power=(PowerManager)app.getSystemService(Context.POWER_SERVICE);shell("input keyevent 223");
            for(int i=0;i<20&&power.isInteractive();i++)Thread.sleep(100);assertFalse("Primary screen did not sleep",power.isInteractive());
            waitVisible(web);frames(web);assertEquals("\"session-kept\"",evaluate(web,"localStorage.getItem('test')"));
            Bitmap asleep=capture(web,observe(web));asleep.recycle();
        }finally{
            try{shell("input keyevent 224");shell("wm dismiss-keyguard");}catch(Exception ignored){}
            ins.runOnMainSync(()->{BackgroundWebDisplay.stop();client.setPreviewAllowed(oldPreview);if(web.getParent() instanceof android.view.ViewGroup)((android.view.ViewGroup)web.getParent()).removeView(web);BrowserWebState.close(web);web.destroy();});
        }
        assertFalse(BackgroundWebDisplay.running());assertEquals(-1,BackgroundWebDisplay.status().getInt("display_id"));
    }
}
