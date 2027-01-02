package com.chk.agentbrowser;

import android.app.Presentation;
import android.content.Context;
import android.content.MutableContextWrapper;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.webkit.WebView;
import android.widget.FrameLayout;
import org.json.JSONObject;
import java.nio.ByteBuffer;


/** One service-owned, non-mirroring display; the selected existing WebView is
 * moved, never cloned or reloaded. All view ownership changes are on main. */
final class BackgroundWebDisplay {
    private static volatile BackgroundWebDisplay live;
    private final Context service;
    interface Consent { boolean getAsBoolean(); }
    private final Consent allowed;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final HandlerThread frames=new HandlerThread("CHK-private-display-frames");
    private final Handler worker;
    private VirtualDisplay display;
    private Presentation presentation;
    private FrameLayout holder;
    private Slot slot;
    private WebView web;
    private ViewGroup parent;
    private ViewGroup.LayoutParams layout;
    private Context base;
    private int index,visibility,width,height;
    private float scaleX,scaleY,pivotX,pivotY;
    private boolean preraster,swapping;
    private final View.OnLayoutChangeListener layoutWatcher=(v,l,t,r,b,ol,ot,or_,ob)->{if(v instanceof WebView)viewportChanged((WebView)v);};
    private long epoch;
    private volatile String error="";
    private volatile boolean attached;
    private volatile long lastFrameAt;
    private volatile int displayId=-1;
    private BackgroundWebDisplay(Context service,Consent allowed){
        this.service=service;this.allowed=allowed;frames.start();worker=new Handler(frames.getLooper());
    }
    static void start(Context service,Consent allowed){
        if(live!=null)return;
        live=new BackgroundWebDisplay(service,allowed);
    }
    static void stop(){BackgroundWebDisplay d=live;if(d==null)return;live=null;d.close();}
    static boolean running(){return live!=null;}
    static boolean owns(WebView w){BackgroundWebDisplay d=live;return d!=null&&w!=null&&d.web==w&&d.holder!=null&&w.getParent()==d.holder;}
    static void ensure(WebView w){BackgroundWebDisplay d=live;if(d!=null)d.attach(w);}
    static void release(WebView w,boolean restoreParent){BackgroundWebDisplay d=live;if(d!=null&&d.web==w)d.detach(restoreParent);}
    static void clearPreview(){BackgroundWebDisplay d=live;if(d!=null&&d.slot!=null)d.slot.clear();}
    static void releaseIfUnauthorized(){BackgroundWebDisplay d=live;if(d!=null&&!d.allowed.getAsBoolean())d.detach(true);}
    static void viewportChanged(WebView w){BackgroundWebDisplay d=live;if(d!=null&&!d.swapping&&owns(w)&&(w.getWidth()!=d.width||w.getHeight()!=d.height)){
        // Do not resize a desktop window into a smaller compositor. Rebind the
        // same display to a matching surface and keep the same renderer.
        d.ui.post(()->{if(live==d&&owns(w)&&(w.getWidth()!=d.width||w.getHeight()!=d.height))d.rebind(w);});
    }}
    static JSONObject status(){BackgroundWebDisplay d=live;JSONObject out=new JSONObject();try{
        out.put("active",d!=null&&d.attached).put("display_id",d==null?-1:d.displayId)
            .put("last_frame_age_ms",d==null||d.lastFrameAt==0?-1:SystemClock.elapsedRealtime()-d.lastFrameAt)
            .put("error",d==null?"":d.error);
    }catch(Exception ignored){}return out;}
    private final Runnable tick=new Runnable(){public void run(){
        if(live!=BackgroundWebDisplay.this||web==null)return;
        if(!allowed.getAsBoolean()||!BrowserWebState.alive(web)||BrowserRecording.owns(web)||PrivateWebCapture.protectedWindow(web)){
            detach(true);return;
        }
        if(!owns(web)||presentation==null||!presentation.isShowing()) {error="Fenêtre privée perdue";detach(true);return;}
        // Android may disable hardware drawing when the last physical Activity stops.
        if(Build.VERSION.SDK_INT>=33)android.graphics.HardwareRenderer.setDrawingEnabled(true);
        web.invalidate();holder.invalidate();
        ui.postDelayed(this,350);
    }};
    private void attach(WebView target){
        if(Build.VERSION.SDK_INT<26)return;
        if(swapping||!allowed.getAsBoolean()||!BrowserWebState.alive(target)||BrowserRecording.owns(target)
                ||AgentVision.visibleWindow(target)||PrivateWebCapture.protectedWindow(target))return;
        if(owns(target))return;
        if(!(target.getContext() instanceof MutableContextWrapper)){error="Contexte WebView non transférable";return;}
        detach(false);
        AgentVision.ensureMeasured(target);
        int w=target.getWidth(),h=target.getHeight();
        if(!validSize(w,h)){error="Dimensions privées non prises en charge : "+w+"x"+h;return;}
        swapping=true;
        web=target;
        parent=target.getParent() instanceof ViewGroup?(ViewGroup)target.getParent():null;
        index=parent==null?-1:parent.indexOfChild(target);layout=target.getLayoutParams();
        base=((MutableContextWrapper)target.getContext()).getBaseContext();visibility=target.getVisibility();
        scaleX=target.getScaleX();scaleY=target.getScaleY();pivotX=target.getPivotX();pivotY=target.getPivotY();
        preraster=target.getSettings().getOffscreenPreRaster();
        try{
            prepareSurface(w,h);
            if(parent!=null)parent.removeView(target);
            ((MutableContextWrapper)target.getContext()).setBaseContext(presentation.getContext());
            target.setVisibility(View.VISIBLE);target.setPivotX(0);target.setPivotY(0);target.setScaleX(1f);target.setScaleY(1f);
            // No old Activity-size or scaled display: avoid Chromium's viewport clamp.
            holder.addView(target,new FrameLayout.LayoutParams(w,h,Gravity.TOP|Gravity.LEFT));
            target.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY));
            target.layout(0,0,w,h);target.addOnLayoutChangeListener(layoutWatcher);target.onResume();
            if(Build.VERSION.SDK_INT>=33)android.graphics.HardwareRenderer.setDrawingEnabled(true);
            attached=true;error="";epoch++;target.invalidate();holder.invalidate();ui.removeCallbacks(tick);ui.post(tick);
        }catch(Exception|OutOfMemoryError failure){error="Affichage privé indisponible : "+failure.getClass().getSimpleName();detach(true);}
        finally{swapping=false;}
    }
    private static boolean validSize(int w,int h){return w>=1&&h>=1&&w<=8192&&h<=8192&&(long)w*h<=36_000_000L;}
    private void prepareSurface(int w,int h){
        width=w;height=h;lastFrameAt=0;
        // Each attachment gets a new reader so queued images cannot belong to a prior tab.
        // The VirtualDisplay ID remains the same throughout the service lifetime.
        if(display!=null)display.setSurface(null);
        closeReader();
        Slot next=new Slot(w,h);slot=next;
        int dpi=service.getResources().getDisplayMetrics().densityDpi;
        if(display==null){DisplayManager manager=(DisplayManager)service.getSystemService(Context.DISPLAY_SERVICE);
            display=manager.createVirtualDisplay("CHK private browser",w,h,dpi,next.reader.getSurface(),
                DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY|DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION);
            if(display==null)throw new IllegalStateException("VirtualDisplay indisponible");
            displayId=display.getDisplay().getDisplayId();
        }else{display.resize(w,h,dpi);display.setSurface(next.reader.getSurface());}
        if(presentation==null||!presentation.isShowing()){
            presentation=new Presentation(service,display.getDisplay(),android.R.style.Theme_Material_Light_NoActionBar);
            presentation.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING|WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
            presentation.getWindow().addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE|WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED|WindowManager.LayoutParams.FLAG_FULLSCREEN|WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN);
            presentation.getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN|View.SYSTEM_UI_FLAG_HIDE_NAVIGATION|View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY|View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN|View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
            holder=new FrameLayout(presentation.getContext());holder.setId(R.id.web_container);holder.setClipChildren(false);holder.setClipToPadding(false);
            presentation.setContentView(holder);presentation.show();
        }
        presentation.getWindow().setLayout(w,h);
        holder.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY));holder.layout(0,0,w,h);
    }
    private void rebind(WebView target){
        if(!owns(target)||swapping)return;
        int w=target.getWidth(),h=target.getHeight();if(!validSize(w,h)){error="Dimensions privées non prises en charge";detach(true);return;}
        // A resize can recreate the Presentation window. First detach and
        // restore the owner's context, then reattach the very same WebView.
        detach(true);
        target.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY));
        target.layout(0,0,w,h);attach(target);
    }
    private void closeReader(){Slot old=slot;slot=null;if(old!=null)old.close();lastFrameAt=0;}
    private void detach(boolean restoreParent){
        ui.removeCallbacks(tick);epoch++;attached=false;
        WebView old=web;web=null;
        if(old!=null){try{
            old.removeOnLayoutChangeListener(layoutWatcher);
            if(old.getParent()==holder)holder.removeView(old);
            if(old.getContext() instanceof MutableContextWrapper&&base!=null)((MutableContextWrapper)old.getContext()).setBaseContext(base);
            if(BrowserWebState.alive(old)){
                old.setVisibility(visibility);old.setScaleX(scaleX);old.setScaleY(scaleY);old.setPivotX(pivotX);old.setPivotY(pivotY);
                if(old.getSettings().getOffscreenPreRaster()!=preraster)old.getSettings().setOffscreenPreRaster(preraster);
                if(restoreParent&&parent!=null&&old.getParent()==null&&layout!=null)parent.addView(old,Math.max(0,Math.min(index,parent.getChildCount())),layout);
                else if(old.getParent()==null&&layout!=null)old.setLayoutParams(layout);
            }
        }catch(RuntimeException e){error="Rattachement privé : "+e.getClass().getSimpleName();}}
        parent=null;layout=null;base=null;
        // Free the large GPU buffers on foreground return, retain only the display identity.
        if(presentation!=null){try{presentation.dismiss();}catch(RuntimeException ignored){}presentation=null;holder=null;}
        if(display!=null)try{display.setSurface(null);}catch(RuntimeException ignored){}
        closeReader();
    }
    private void close(){detach(true);if(display!=null){try{display.release();}catch(RuntimeException ignored){}display=null;}displayId=-1;frames.quitSafely();}

    /** Drain every buffer even when previews are disabled. Sample only a bounded
     * bitmap; no full-size copy, no queued images and no disk persistence. */
    private final class Slot {
        final ImageReader reader;final int outW,outH;boolean closed;Bitmap latest;long sequence,received,imageTime;
        Slot(int w,int h){float factor=Math.min(1f,Math.min(720f/w,960f/h));outW=Math.max(1,Math.round(w*factor));outH=Math.max(1,Math.round(h*factor));
            reader=ImageReader.newInstance(w,h,PixelFormat.RGBA_8888,2);reader.setOnImageAvailableListener(this::drain,worker);}
        synchronized void drain(ImageReader source){
            if(closed)return;
            try(Image image=source.acquireLatestImage()){
                if(image==null)return;
                long now=SystemClock.elapsedRealtime();lastFrameAt=now;
                if(!AgentClient.get(service).isPreviewAllowed()){if(latest!=null){latest.recycle();latest=null;}received=0;return;}
                if(latest!=null&&now-received<150)return;
                Image.Plane plane=image.getPlanes()[0];ByteBuffer bytes=plane.getBuffer();int pixel=plane.getPixelStride(),row=plane.getRowStride(),offset=bytes.position();
                android.graphics.Rect crop=image.getCropRect();if(pixel<4||crop.width()<1||crop.height()<1)return;
                int[] colors=new int[outW*outH];
                for(int y=0;y<outH;y++){
                    int sy=crop.top+Math.min(crop.height()-1,(int)((y+0.5)*crop.height()/outH));
                    for(int x=0;x<outW;x++){
                        int sx=crop.left+Math.min(crop.width()-1,(int)((x+0.5)*crop.width()/outW));int at=offset+sy*row+sx*pixel;
                        if(at<0||at+3>=bytes.limit())return;
                        colors[y*outW+x]=0xff000000|((bytes.get(at)&255)<<16)|((bytes.get(at+1)&255)<<8)|(bytes.get(at+2)&255);
                    }
                }
                Bitmap bitmap=Bitmap.createBitmap(colors,outW,outH,Bitmap.Config.ARGB_8888);
                if(latest!=null)latest.recycle();latest=bitmap;received=now;imageTime=image.getTimestamp();sequence++;lastFrameAt=now;
            }catch(RuntimeException|OutOfMemoryError ignored){}
        }
        synchronized void clear(){if(latest!=null){latest.recycle();latest=null;}received=0;}
        synchronized long sequence(){return sequence;}
        synchronized Frame after(long previous,int w,int h){
            if(closed||latest==null||sequence<=previous||SystemClock.elapsedRealtime()-received>1500)return null;
            Bitmap bitmap=Bitmap.createScaledBitmap(latest,w,h,true);if(bitmap==latest)bitmap=latest.copy(Bitmap.Config.ARGB_8888,false);
            return new Frame(bitmap,received,imageTime);
        }
        synchronized void close(){closed=true;reader.setOnImageAvailableListener(null,null);reader.close();if(latest!=null){latest.recycle();latest=null;}}
    }
    private static boolean hasDetail(Bitmap bitmap){int first=bitmap.getPixel(0,0);for(int y=0;y<bitmap.getHeight();y+=4)for(int x=0;x<bitmap.getWidth();x+=4)if(bitmap.getPixel(x,y)!=first)return true;return false;}
    private static final class Frame {final Bitmap bitmap;final long received,imageTime;Frame(Bitmap b,long r,long t){bitmap=b;received=r;imageTime=t;}}
    static void capture(Context app,WebView w,JSONObject info,AgentClient.ResultCallback owner,PrivateWebCapture.Result result){
        BackgroundWebDisplay d=live;if(d==null||!owns(w)){result.unavailable("Affichage privé non actif");return;}d.captureFresh(app,w,info,owner,result);
    }
    private void captureFresh(Context app,WebView target,JSONObject info,AgentClient.ResultCallback owner,PrivateWebCapture.Result result){
        final long generation=epoch;final Slot expected=slot;final String context=info.optString("context");
        final long deadline=SystemClock.elapsedRealtime()+5000;final int outW=info.optInt("image_width"),outH=info.optInt("image_height");
        if(expected==null||outW<1||outH<1||outW>720||outH>960){result.unavailable("Capture privée indisponible");return;}
        class Check implements Runnable {
            boolean done,visualReady;long baseline;
            boolean valid(){return live==BackgroundWebDisplay.this&&generation==epoch&&slot==expected&&owns(target)&&owner.isActive()&&AgentClient.get(app).isPreviewAllowed()&&!PrivateWebCapture.protectedWindow(target)&&context.equals(AgentVision.context(target));}
            void fail(String why){if(done)return;done=true;ui.removeCallbacks(this);result.unavailable(why);}
            public void run(){
                if(done)return;if(!valid()){fail("Onglet ou autorisation modifiés");return;}
                if(SystemClock.elapsedRealtime()>=deadline){fail("Aucune image neuve confirmée par le compositeur privé");return;}
                if(visualReady){Frame frame=expected.after(baseline,outW,outH);if(frame!=null){
                    done=true;ui.removeCallbacks(this);
                    AgentVision.observeWeb(app,target,new AgentVision.Observation(){
                        public void failed(String reason){frame.bitmap.recycle();result.unavailable(reason);}
                        public void ready(JSONObject current){
                            if(!valid()||SystemClock.elapsedRealtime()-frame.received>1500||!hasDetail(frame.bitmap)||!info.optString("revision").equals(current.optString("revision"))||!context.equals(current.optString("context"))){frame.bitmap.recycle();result.unavailable("DOM modifié pendant la capture privée");return;}
                            try{info.put("private_display_id",displayId).put("frame_age_ms",SystemClock.elapsedRealtime()-frame.received).put("image_timestamp_ns",frame.imageTime).put("capture_engine","persistent_virtual_display");result.ready(frame.bitmap);}
                            catch(Exception e){frame.bitmap.recycle();result.unavailable("Métadonnées de capture indisponibles");}
                        }
                    });return;
                }}
                target.invalidate();holder.invalidate();ui.postDelayed(this,100);
            }
        }
        Check check=new Check();if(!check.valid()){check.fail("Affichage privé non disponible");return;}
        try{target.postVisualStateCallback(generation,new WebView.VisualStateCallback(){public void onComplete(long requestId){if(!check.done&&check.valid()){check.baseline=expected.sequence();check.visualReady=true;target.invalidate();holder.invalidate();}}});ui.post(check);}
        catch(RuntimeException e){check.fail("État visuel indisponible");}
    }
}
