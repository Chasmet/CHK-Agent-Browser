package com.chk.agentbrowser;
import android.app.Instrumentation;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;
import android.widget.FrameLayout;
import android.graphics.Color;
import android.webkit.WebView;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.json.JSONObject;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public final class PrivateWebCaptureTest {
    @Test public void detachedTabProducesRealPixelsWithoutChangingItsIdentity()throws Exception{ captureDetachedTab(false,360,640); }
    @Test public void staleObservationIsRefreshedBeforeReturningPixels()throws Exception{ captureDetachedTab(true,360,640); }
    @Test public void oversizedDetachedDesktopPreservesTabWithoutAttachment()throws Exception{
        captureDetachedTab(false,4440,7130);
    }
    private void captureDetachedTab(boolean staleObservation,int width,int height)throws Exception{
        Instrumentation ins=InstrumentationRegistry.getInstrumentation();Context app=ins.getTargetContext();
        // Instrumentation disables hardware drawing by default; same setup as Studio encoder tests.
        if(android.os.Build.VERSION.SDK_INT>=29)ins.runOnMainSync(()->android.graphics.HardwareRenderer.setDrawingEnabled(true));
        AtomicReference<WebView> web=new AtomicReference<>();AtomicReference<String> initial=new AtomicReference<>();
        AtomicInteger attachments=new AtomicInteger();
        ins.runOnMainSync(()->{WebView w=new WebView(app);w.getSettings().setJavaScriptEnabled(true);measure(w,width,height);web.set(w);initial.set(BrowserTabIds.id(w));
            w.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener(){
                public void onViewAttachedToWindow(View ignored){attachments.incrementAndGet();}
                public void onViewDetachedFromWindow(View ignored){}
            });
        });
        try{
            WebFixture.load(ins,web.get(),"https://private-capture.test/", "<html><head><meta name='viewport' content='width=device-width,initial-scale=1'></head><body style='margin:0;background:#ff0000'><div style='position:fixed;top:50%;height:50%;width:100%;background:#0000ff'></div><input id='keep' value='session-preserved' style='display:none'></body></html>","!!document.querySelector('#keep')");
            AtomicReference<JSONObject> observed=new AtomicReference<>();CountDownLatch dom=new CountDownLatch(1);AtomicReference<String> error=new AtomicReference<>();
            ins.runOnMainSync(()->AgentVision.observeWeb(app,web.get(),new AgentVision.Observation(){public void ready(JSONObject info){observed.set(info);dom.countDown();}public void failed(String e){error.set(e);dom.countDown();}}));assertTrue(dom.await(6,TimeUnit.SECONDS));assertNotNull(error.get(),observed.get());
            double initialCssHeight=observed.get().getDouble("css_height");
            double initialCssWidth=observed.get().getDouble("css_width");
            if(staleObservation)observed.get().put("revision","deliberately-stale-revision");
            CountDownLatch done=new CountDownLatch(1);AtomicReference<Bitmap> pixels=new AtomicReference<>();
            ins.runOnMainSync(()->PrivateWebCapture.capture(app,web.get(),observed.get(),(ok,text)->{},new PrivateWebCapture.Result(){public void ready(Bitmap bitmap){pixels.set(bitmap);done.countDown();}public void unavailable(String reason){error.set(reason);done.countDown();}}));
            assertTrue(done.await(10,TimeUnit.SECONDS));assertNotNull(error.get(),pixels.get());
            if(staleObservation)assertNotEquals("deliberately-stale-revision",observed.get().getString("revision"));
            assertEquals(initialCssHeight,observed.get().getDouble("css_height"),1.0);
            assertEquals(initialCssWidth,observed.get().getDouble("css_width"),1.0);
            CountDownLatch after=new CountDownLatch(1);
            AtomicReference<JSONObject> actual=new AtomicReference<>();
            ins.runOnMainSync(()->AgentVision.observeWeb(app,web.get(),new AgentVision.Observation(){
                public void ready(JSONObject info){actual.set(info);after.countDown();}
                public void failed(String e){error.set(e);after.countDown();}
            }));
            assertTrue(after.await(6,TimeUnit.SECONDS));
            assertNotNull(error.get(),actual.get());
            assertEquals(initialCssHeight,actual.get().getDouble("css_height"),1.0);
            assertEquals(initialCssWidth,actual.get().getDouble("css_width"),1.0);
            if(width==4440)assertEquals("A PC preview must never attach the live tab to another Window",0,attachments.get());
            Bitmap bitmap=pixels.get();
            assertEquals(observed.get().getInt("image_width"),bitmap.getWidth());
            assertEquals(observed.get().getInt("image_height"),bitmap.getHeight());
            assertTrue(bitmap.getWidth()<=720&&bitmap.getHeight()<=960);
            int red=bitmap.getPixel(bitmap.getWidth()/2,bitmap.getHeight()/4),blue=bitmap.getPixel(bitmap.getWidth()/2,bitmap.getHeight()*3/4);
            assertTrue("Top must contain actual red page pixels: "+red,Color.red(red)>200&&Color.blue(red)<60);
            assertTrue("Bottom must contain actual blue page pixels: "+blue+"; viewport="+observed.get().optString("css_width")+"x"+observed.get().optString("css_height")+"; source="+observed.get().optString("capture_limitation"),Color.blue(blue)>200&&Color.red(blue)<60);bitmap.recycle();
            ins.runOnMainSync(()->{assertNull(web.get().getParent());assertEquals(width,web.get().getWidth());assertEquals(height,web.get().getHeight());assertEquals(initial.get(),BrowserTabIds.id(web.get()));assertEquals(1f,web.get().getScaleX(),0f);assertEquals(1f,web.get().getScaleY(),0f);assertFalse(web.get().getSettings().getOffscreenPreRaster());});
        }finally{ins.runOnMainSync(()->{BrowserWebState.close(web.get());web.get().destroy();});}
    }

    @Test public void blankPcPreviewNeverMovesLiveWindowOrShrinksItsViewport()throws Exception{
        Instrumentation ins=InstrumentationRegistry.getInstrumentation();Context app=ins.getTargetContext();
        AtomicReference<WebView> web=new AtomicReference<>();
        AtomicInteger attachments=new AtomicInteger(),layouts=new AtomicInteger();
        if(android.os.Build.VERSION.SDK_INT>=29)ins.runOnMainSync(()->android.graphics.HardwareRenderer.setDrawingEnabled(true));
        ins.runOnMainSync(()->{
            WebView w=new WebView(app){
                @Override protected void onDraw(Canvas canvas){canvas.drawColor(Color.WHITE);}
            };
            w.setHorizontalScrollBarEnabled(false);w.setVerticalScrollBarEnabled(false);
            w.getSettings().setJavaScriptEnabled(true);
            measure(w,4440,7093);web.set(w);
            w.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener(){
                public void onViewAttachedToWindow(View v){attachments.incrementAndGet();}
                public void onViewDetachedFromWindow(View v){}
            });
            w.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->layouts.incrementAndGet());
        });
        try{
            WebFixture.load(ins,web.get(),"https://blank-pc.test/",
                    "<html><head><meta name='viewport' content='width=device-width,initial-scale=1'></head><body><button id='alive' style='position:fixed;bottom:10px'>Test</button></body></html>","!!document.querySelector('#alive')");
            JSONObject before=observe(ins,app,web.get());
            for(int i=0;i<2;i++){
                CountDownLatch done=new CountDownLatch(1);
                AtomicReference<String> reason=new AtomicReference<>();
                JSONObject info=new JSONObject(before.toString());
                ins.runOnMainSync(()->PrivateWebCapture.capture(app,web.get(),info,(ok,text)->{},new PrivateWebCapture.Result(){
                    public void ready(Bitmap image){image.recycle();done.countDown();}
                    public void unavailable(String why){reason.set(why);done.countDown();}
                }));
                assertTrue("Blank capture timed out",done.await(15,TimeUnit.SECONDS));
                assertNotNull("Uniform rendering must not be presented as a page",reason.get());
                JSONObject after=observe(ins,app,web.get());
                assertEquals(before.getDouble("css_width"),after.getDouble("css_width"),1.0);
                assertEquals(before.getDouble("css_height"),after.getDouble("css_height"),1.0);
                assertEquals(before.getJSONArray("controls").length(),after.getJSONArray("controls").length());
                assertEquals(before.getString("context"),after.getString("context"));
            }
            assertEquals(0,attachments.get());assertEquals(0,layouts.get());
            ins.runOnMainSync(()->{assertNull(web.get().getParent());assertEquals(4440,web.get().getWidth());assertEquals(7093,web.get().getHeight());assertEquals(1f,web.get().getScaleX(),0f);});
        }finally{ins.runOnMainSync(()->{BrowserWebState.close(web.get());web.get().destroy();});}
    }

    private static JSONObject observe(Instrumentation ins,Context app,WebView web)throws Exception{
        AtomicReference<JSONObject> observation=new AtomicReference<>();
        AtomicReference<String> error=new AtomicReference<>();CountDownLatch done=new CountDownLatch(1);
        ins.runOnMainSync(()->AgentVision.observeWeb(app,web,new AgentVision.Observation(){
            public void ready(JSONObject info){observation.set(info);done.countDown();}
            public void failed(String reason){error.set(reason);done.countDown();}
        }));
        assertTrue(done.await(6,TimeUnit.SECONDS));assertNotNull(error.get(),observation.get());
        return observation.get();
    }

    private static void measure(WebView web,int width,int height){
        web.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.EXACTLY));
        web.layout(0,0,width,height);
    }

    /** Test software geometry independently of the emulator's Chromium renderer. */
    @Test public void retainedDesktopNeverChangesParentScaleOrViewportAndReportsBlankPreview(){
        Instrumentation ins=InstrumentationRegistry.getInstrumentation();
        Context app=ins.getTargetContext();
        ins.runOnMainSync(()->{
            AtomicBoolean drawContent=new AtomicBoolean(true);
            AtomicInteger layoutChanges=new AtomicInteger();
            FrameLayout parent=new FrameLayout(app);
            WebView web=new WebView(app){
                @Override protected void onDraw(Canvas canvas){
                    canvas.drawColor(Color.RED);
                    if(drawContent.get()){
                        Paint paint=new Paint();
                        paint.setColor(Color.BLUE);
                        canvas.drawRect(0,getHeight()/2f,getWidth(),getHeight(),paint);
                    }
                }
            };
            try{
                web.setHorizontalScrollBarEnabled(false);
                web.setVerticalScrollBarEnabled(false);
                parent.addView(web,new FrameLayout.LayoutParams(4440,7130));
                measure(web,4440,7130);
                web.setPivotX(0);web.setPivotY(0);
                web.setScaleX(1200f/4440);web.setScaleY(1200f/4440);
                web.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->layoutChanges.incrementAndGet());
                assertEquals(1200,AgentVision.windowBounds(web).width());
                assertEquals(1927,AgentVision.windowBounds(web).height());
                JSONObject info=AgentVision.inspect(web).put("text","Loaded page");
                AtomicReference<Bitmap> pixels=new AtomicReference<>();
                AtomicReference<String> error=new AtomicReference<>();
                PrivateWebCapture.Result result=new PrivateWebCapture.Result(){
                    public void ready(Bitmap image){pixels.set(image);}
                    public void unavailable(String reason){error.set(reason);}
                };
                PrivateWebCapture.capture(app,web,info,(ok,text)->{},result);
                assertNotNull(error.get(),pixels.get());
                assertTrue(info.has("capture_limitation"));
                Bitmap bitmap=pixels.getAndSet(null);
                assertEquals(598,bitmap.getWidth());assertEquals(960,bitmap.getHeight());
                assertEquals(Color.RED,bitmap.getPixel(300,100));
                assertEquals(Color.BLUE,bitmap.getPixel(300,900));
                bitmap.recycle();
                drawContent.set(false);
                PrivateWebCapture.capture(app,web,info,(ok,text)->{},result);
                assertNull(pixels.get());
                assertTrue(error.get(),error.get()!=null&&error.get().contains("uniforme"));
                assertSame(parent,web.getParent());assertEquals(0,layoutChanges.get());
                assertEquals(4440,web.getWidth());assertEquals(7130,web.getHeight());
                assertEquals(1200f/4440,web.getScaleX(),0f);assertEquals(1200f/4440,web.getScaleY(),0f);
            }catch(Exception e){throw new AssertionError(e);}
            finally{parent.removeView(web);BrowserWebState.close(web);web.destroy();}
        });
    }
}
