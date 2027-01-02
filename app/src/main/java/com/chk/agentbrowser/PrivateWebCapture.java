package com.chk.agentbrowser;

import android.app.Presentation;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.ImageReader;
import android.view.Gravity;
import android.view.PixelCopy;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.webkit.WebView;
import android.widget.FrameLayout;
import org.json.JSONObject;

/** Captures a CHK tab only. Never detach a tab from a retained or visible browser window. */
final class PrivateWebCapture {
    interface Result {void ready(Bitmap image);void unavailable(String reason);}
    static void capture(Context app,WebView web,JSONObject info,AgentClient.ResultCallback owner,Result result){
        if(!BrowserWebState.alive(web)||!owner.isActive()){result.unavailable("Onglet fermé ou capture annulée.");return;}
        if(protectedWindow(web)){result.unavailable("Fenêtre protégée.");return;}
        if(BrowserRecording.owns(web)){BrowserRecording.capture(web,info,result);return;}
        if(BackgroundWebDisplay.owns(web)){BackgroundWebDisplay.capture(app,web,info,owner,result);return;}
        if(AgentVision.visibleWindow(web)){result.unavailable("Onglet revenu au premier plan. Actualise l’observation.");return;}
        if(BackgroundWebDisplay.running()&&web.getContext() instanceof android.content.MutableContextWrapper){
            result.unavailable("Onglet hors écran privé actif : aucune capture ancienne ne sera renvoyée.");return;
        }
        // A PC renderer must never be attached to a different window solely for
        // a screenshot. Chromium can permanently clamp its visualViewport to the
        // physical display height even when the native View bounds are unchanged.
        android.util.DisplayMetrics metrics=app.getResources().getDisplayMetrics();
        if(DesktopGeometry.requiresInPlaceCapture(web.getWidth(),web.getHeight(),
                metrics.widthPixels,metrics.heightPixels,BrowserViewport.desktop(app,web,web.getUrl()))){
            if(info.has("css_height"))captureInPlace(app,web,info,owner,result);
            else retained(web,info,result);
            return;
        }
        if(web.getParent()!=null||web.isAttachedToWindow()||android.os.Build.VERSION.SDK_INT<26
                ||(long)web.getWidth()*web.getHeight()>36_000_000L){
            // A paused Activity can return at any time. Its tab must remain in place.
            retained(web,info,result);
            return;
        }
        // Re-read before either path, including software fallback on GPU-less devices.
        AgentVision.observeWeb(app,web,new AgentVision.Observation(){
            public void failed(String reason){result.unavailable(reason);}
            public void ready(JSONObject current){
                if(!owner.isActive()||!BrowserWebState.alive(web)||web.getParent()!=null
                        ||web.isAttachedToWindow()||protectedWindow(web)||BrowserRecording.owns(web)
                        ||!info.optString("context").equals(current.optString("context"))){
                    result.unavailable("Onglet modifié avant la capture.");return;
                }
                if(info.has("css_height")&&!DesktopGeometry.sameViewport(
                        info.optDouble("css_width"),info.optDouble("css_height"),
                        current.optDouble("css_width"),current.optDouble("css_height"))){
                    result.unavailable("Dimensions modifiées avant la capture. Actualise la page observée.");return;
                }
                try{
                    java.util.Iterator<String> keys=current.keys();
                    while(keys.hasNext()){String key=keys.next();info.put(key,current.get(key));}
                }catch(Exception e){result.unavailable("Observation indisponible.");return;}
                captureDetached(app,web,info,owner,result);
            }
        });
    }
    private static void captureDetached(Context app,WebView web,JSONObject info,AgentClient.ResultCallback owner,Result result){
        // Recheck because the foreground owner or the dimensions may have
        // changed during the asynchronous DOM observation.
        android.util.DisplayMetrics metrics=app.getResources().getDisplayMetrics();
        if(DesktopGeometry.requiresInPlaceCapture(web.getWidth(),web.getHeight(),
                metrics.widthPixels,metrics.heightPixels,BrowserViewport.desktop(app,web,web.getUrl()))){
            captureInPlace(app,web,info,owner,result);
            return;
        }
        new Session(app,web,info,owner,result).start();
    }

    private static boolean sameViewport(JSONObject original,JSONObject current){
        return DesktopGeometry.sameViewport(original.optDouble("css_width"),original.optDouble("css_height"),
                current.optDouble("css_width"),current.optDouble("css_height"))
            &&Math.abs(original.optDouble("viewport_x",0)-current.optDouble("viewport_x",0))<1
            &&Math.abs(original.optDouble("viewport_y",0)-current.optDouble("viewport_y",0))<1;
    }

    private static void copyObservation(JSONObject info,JSONObject current)throws Exception{
        java.util.Iterator<String> keys=current.keys();
        while(keys.hasNext()){String key=keys.next();info.put(key,current.get(key));}
    }

    private static void captureInPlace(Context app,WebView web,JSONObject info,AgentClient.ResultCallback owner,Result result){
        // Refresh before drawing. Unlike Session, no scale, parent, window,
        // visibility, focus, layout or context is changed on the live WebView.
        AgentVision.observeWeb(app,web,new AgentVision.Observation(){
            public void failed(String reason){result.unavailable(reason);}
            public void ready(JSONObject current){
                if(!inPlaceValid(web,info,owner)||!info.optString("context").equals(current.optString("context"))
                        ||!sameViewport(info,current)){
                    result.unavailable("Onglet ou zone visible modifiés avant la capture.");return;
                }
                try{copyObservation(info,current);}catch(Exception e){result.unavailable("Observation indisponible.");return;}
                Result checked=new Result(){
                    public void ready(Bitmap image){verifyInPlace(app,web,info,owner,result,image,null);}
                    public void unavailable(String why){verifyInPlace(app,web,info,owner,result,null,why);}
                };
                retained(web,info,new Result(){
                    public void ready(Bitmap image){checked.ready(image);}
                    public void unavailable(String why){
                        if(!inPlaceValid(web,info,owner)||android.os.Build.VERSION.SDK_INT<29){
                            checked.unavailable(why);return;
                        }
                        InPlaceWebRenderer.capture(web,info,owner,new Result(){
                            public void ready(Bitmap image){
                                try{info.put("capture_limitation","Rendu matériel hors écran de l’onglet, sans déplacement. Certaines surfaces externes peuvent manquer.")
                                        .put("retained_capture_engine","hardware_render_node");}
                                catch(Exception e){image.recycle();checked.unavailable("Métadonnées indisponibles.");return;}
                                checked.ready(image);
                            }
                            public void unavailable(String reason){checked.unavailable(reason);}
                        });
                    }
                });
            }
        });
    }

    private static boolean inPlaceValid(WebView web,JSONObject info,AgentClient.ResultCallback owner){
        return owner.isActive()&&BrowserWebState.alive(web)&&!protectedWindow(web)
                &&!BrowserRecording.owns(web)&&!AgentVision.visibleWindow(web)
                &&AgentVision.context(web).equals(info.optString("context"));
    }

    private static void verifyInPlace(Context app,WebView web,JSONObject info,AgentClient.ResultCallback owner,Result result,Bitmap image,String reason){
        if(!inPlaceValid(web,info,owner)){
            if(image!=null)image.recycle();
            result.unavailable("Onglet modifié pendant la capture.");return;
        }
        AgentVision.observeWeb(app,web,new AgentVision.Observation(){
            public void ready(JSONObject current){
                if(!inPlaceValid(web,info,owner)||!sameViewport(info,current)){
                    if(image!=null)image.recycle();
                    result.unavailable("Zone visible modifiée : aperçu écarté.");return;
                }
                boolean revisionMatches=info.optString("revision").equals(current.optString("revision"));
                try{copyObservation(info,current);}catch(Exception e){
                    if(image!=null)image.recycle();
                    result.unavailable("Observation indisponible.");return;
                }
                if(image!=null&&revisionMatches)result.ready(image);
                else{
                    if(image!=null)image.recycle();
                    result.unavailable(image!=null?"La page a changé pendant le rendu. Contrôles DOM actualisés.":reason);
                }
            }
            public void failed(String why){if(image!=null)image.recycle();result.unavailable(why);}
        });
    }

    static boolean protectedWindow(WebView web){
        ViewGroup.LayoutParams params=web.getRootView().getLayoutParams();
        if(params instanceof WindowManager.LayoutParams
                &&(((WindowManager.LayoutParams)params).flags&WindowManager.LayoutParams.FLAG_SECURE)!=0)return true;
        try{return (NativeKeyboard.window().getAttributes().flags&WindowManager.LayoutParams.FLAG_SECURE)!=0;}
        catch(SecurityException blocked){return true;}
        catch(Exception ignored){return false;} // A detached background tab has no Activity window.
    }

    private static Bitmap preview(JSONObject info)throws Exception{
        int width=info.getInt("image_width"),height=info.getInt("image_height");
        if(width<1||height<1||width>720||height>960)throw new Exception("Taille d’aperçu incorrecte.");
        return Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);
    }

    /** Software snapshots can omit GPU-only layers. They are never labelled as verified pixels. */
    static void retained(WebView web,JSONObject info,Result result){
        Bitmap bitmap=null;
        try{
            if(!BrowserWebState.alive(web)||!AgentVision.context(web).equals(info.getString("context"))
                    ||web.getWidth()<1||web.getHeight()<1)throw new Exception("Onglet modifié pendant la capture.");
            if(protectedWindow(web))throw new SecurityException("Fenêtre protégée.");
            bitmap=preview(info);
            Canvas canvas=new Canvas(bitmap);
            canvas.drawColor(Color.WHITE);
            canvas.scale(bitmap.getWidth()/(float)web.getWidth(),bitmap.getHeight()/(float)web.getHeight());
            canvas.translate(-web.getScrollX(),-web.getScrollY());
            web.draw(canvas);
            if(!hasDetail(bitmap))throw new Exception("Aperçu uniforme. Contrôles DOM disponibles.");
            info.put("capture_limitation","Aperçu logiciel de l’onglet. Les surfaces vidéo ou GPU peuvent manquer.");
        }catch(Exception|OutOfMemoryError error){
            if(bitmap!=null)bitmap.recycle();
            result.unavailable(error.getMessage()==null?"Aperçu logiciel indisponible.":error.getMessage());
            return;
        }
        result.ready(bitmap);
    }

    private static boolean hasDetail(Bitmap bitmap){
        int[] row=new int[bitmap.getWidth()];
        int first=bitmap.getPixel(0,0);
        for(int y=0;y<bitmap.getHeight();y++){
            bitmap.getPixels(row,0,row.length,0,y,row.length,1);
            for(int color:row)if(color!=first)return true;
        }
        return false;
    }

    @android.annotation.TargetApi(26)
    private static final class Session {
        final Context app;final WebView web;final JSONObject info;final AgentClient.ResultCallback owner;final Result result;
        ViewGroup.LayoutParams layout;int visibility,left,top,right,bottom;boolean preraster;
        int surfaceWidth,surfaceHeight;float oldScaleX,oldScaleY,oldPivotX,oldPivotY;
        ImageReader reader;VirtualDisplay display;Presentation presentation;FrameLayout holder;boolean ended,moved;
        Runnable timeout,monitor;String expected;Bitmap pending;int revisionRetries;
        Session(Context app,WebView web,JSONObject info,AgentClient.ResultCallback owner,Result result){this.app=app;this.web=web;this.info=info;this.owner=owner;this.result=result;}
        void start(){
            try{
                expected=info.getString("context");
                if(!expected.equals(AgentVision.context(web)))throw new Exception("Onglet redimensionné avant la capture.");
                int width=web.getWidth(),height=web.getHeight();
                android.util.DisplayMetrics metrics=app.getResources().getDisplayMetrics();
                if(DesktopGeometry.requiresInPlaceCapture(width,height,metrics.widthPixels,metrics.heightPixels,
                        BrowserViewport.desktop(app,web,web.getUrl()))){
                    fail("Capture privée interdite pour ce grand onglet : conservation du rendu PC.");return;
                }
                int outWidth=info.getInt("image_width"),outHeight=info.getInt("image_height");
                if(width<=0||height<=0||outWidth<1||outHeight<1||outWidth>720||outHeight>960)
                    throw new Exception("Dimensions de capture privée invalides.");
                if(web.getScaleX()<=0||web.getScaleY()<=0)throw new Exception("Échelle de l’onglet indisponible.");
                // Android may globally stop hardware drawing when all Activities pause.
                if(android.os.Build.VERSION.SDK_INT>=33)android.graphics.HardwareRenderer.setDrawingEnabled(true);
                layout=web.getLayoutParams();visibility=web.getVisibility();
                preraster=web.getSettings().getOffscreenPreRaster();
                left=web.getLeft();top=web.getTop();right=web.getRight();bottom=web.getBottom();
                // Give Chromium a screen-sized composition target. The output JPEG
                // is still bounded to 720 x 960. Very large desktop tabs can otherwise
                // raster only a small portion of the page on an undersized display.
                float renderScale=Math.min(1f,Math.min(1080f/width,1920f/height));
                surfaceWidth=Math.max(outWidth,Math.round(width*renderScale));
                surfaceHeight=Math.max(outHeight,Math.round(height*renderScale));
                info.put("capture_surface_width",surfaceWidth).put("capture_surface_height",surfaceHeight);
                reader=ImageReader.newInstance(surfaceWidth,surfaceHeight,PixelFormat.RGBA_8888,2);
                reader.setOnImageAvailableListener(r->{try(android.media.Image image=r.acquireLatestImage()){}catch(Exception ignored){}},WorkspaceCommands.UI);
                DisplayManager manager=(DisplayManager)app.getSystemService(Context.DISPLAY_SERVICE);
                display=manager.createVirtualDisplay("CHK private tab capture",surfaceWidth,surfaceHeight,app.getResources().getDisplayMetrics().densityDpi,reader.getSurface(),DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY|DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION);
                if(display==null)throw new Exception("Affichage privé indisponible.");
                presentation=new Presentation(app,display.getDisplay(),android.R.style.Theme_Material_Light_NoActionBar);
                presentation.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
                        |WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
                presentation.getWindow().addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE|WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED);
                presentation.getWindow().setFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN,WindowManager.LayoutParams.FLAG_FULLSCREEN);
                // Only a detached tab can enter this private window. Apply the
                // transform directly to the renderer so its visible rectangle is
                // computed in that window. Never transform or move a live tab.
                holder=new FrameLayout(presentation.getContext());
                holder.setClipChildren(false);
                holder.setClipToPadding(false);
                if(web.getParent()!=null||web.isAttachedToWindow())throw new Exception("Onglet repris par le navigateur.");
                oldScaleX=web.getScaleX();oldScaleY=web.getScaleY();
                oldPivotX=web.getPivotX();oldPivotY=web.getPivotY();
                moved=true;
                web.setVisibility(View.VISIBLE);
                if(!preraster)web.getSettings().setOffscreenPreRaster(true);
                web.setPivotX(0);web.setPivotY(0);
                web.setScaleX(surfaceWidth/(float)width);
                web.setScaleY(surfaceHeight/(float)height);
                holder.addView(web,new FrameLayout.LayoutParams(width,height,Gravity.TOP|Gravity.LEFT));
                presentation.setContentView(holder);presentation.show();
                presentation.getWindow().setLayout(surfaceWidth,surfaceHeight);web.onResume();web.invalidate();
                timeout=()->fallback("Rendu privé sans pixels confirmés après 6 secondes.");WorkspaceCommands.UI.postDelayed(timeout,6000L);
                monitor=new Runnable(){public void run(){if(ended)return;if(!valid()){fail("Capture interrompue : onglet repris, fermé ou autorisation révoquée.");return;}WorkspaceCommands.UI.postDelayed(this,100L);}};
                WorkspaceCommands.UI.postDelayed(monitor,100L);
                web.postVisualStateCallback(1,new WebView.VisualStateCallback(){public void onComplete(long id){
                    if(!ended){web.invalidate();web.postOnAnimation(()->web.postOnAnimation(()->WorkspaceCommands.UI.postDelayed(()->copy(0),180L)));}
                }});
            }catch(SecurityException blocked){fail("Affichage privé protégé.");}
            catch(Exception|OutOfMemoryError e){fallback(e.getMessage()==null?"Capture privée indisponible.":e.getMessage());}
        }
        boolean valid(){
            return owner.isActive()&&BrowserWebState.alive(web)&&web.getParent()==holder
                &&expected.equals(AgentVision.context(web))&&!protectedWindow(web);
        }
        void copy(int attempt){
            if(ended)return;
            if(!valid()){fail("Capture annulée.");return;}
            try{
                Bitmap bitmap=preview(info);pending=bitmap;
                Rect bounds=new Rect(0,0,surfaceWidth,surfaceHeight);
                PixelCopy.request(presentation.getWindow(),bounds,bitmap,status->{
                    pending=null;
                    if(ended){bitmap.recycle();return;}
                    if(status!=PixelCopy.SUCCESS||!hasDetail(bitmap)){
                        bitmap.recycle();
                        if(attempt<4)WorkspaceCommands.UI.postDelayed(()->copy(attempt+1),120L);
                        else fallback(status==PixelCopy.SUCCESS?"Rendu privé uniforme.":"PixelCopy privé indisponible ("+status+").");
                        return;
                    }
                    if(!valid()){bitmap.recycle();fail("Capture interrompue.");return;}
                    // Never associate pixels with a different DOM revision.
                    AgentVision.observeWeb(app,web,new AgentVision.Observation(){
                        public void ready(JSONObject current){
                            if(ended){bitmap.recycle();return;}
                            if(!valid()){bitmap.recycle();fail("Onglet ou dimensions remplacés pendant la capture privée.");return;}
                            // Do not let a revision refresh bless pixels from a cropped viewport.
                            if(info.has("css_height")&&!DesktopGeometry.sameViewport(
                                    info.optDouble("css_width"),info.optDouble("css_height"),
                                    current.optDouble("css_width"),current.optDouble("css_height"))){
                                bitmap.recycle();
                                if(attempt<4)WorkspaceCommands.UI.postDelayed(()->copy(attempt+1),120L);
                                else fail("Dimensions de la page modifiées pendant la capture. Image écartée.");
                                return;
                            }
                            if(!info.optString("revision").equals(current.optString("revision"))){
                                bitmap.recycle();
                                if(revisionRetries++>=2){fail("La page change encore pendant la capture privée. Réessayer lorsque son contenu est stable.");return;}
                                try{
                                    java.util.Iterator<String> keys=current.keys();
                                    while(keys.hasNext()){String key=keys.next();info.put(key,current.get(key));}
                                    WorkspaceCommands.UI.postDelayed(()->copy(0),100L);
                                }catch(Exception e){fail("Actualisation de l’observation impossible : "+e.getMessage());}
                                return;
                            }
                            ended=true;cleanup();result.ready(bitmap);
                        }
                        public void failed(String error){bitmap.recycle();fail(error);}
                    });
                },WorkspaceCommands.UI);
            }catch(Exception|OutOfMemoryError e){if(pending!=null){pending.recycle();pending=null;}fail(e.getMessage());}
        }
        void fallback(String reason){
            if(ended)return;
            if(!owner.isActive()||!BrowserWebState.alive(web)||protectedWindow(web)
                    ||(web.getParent()!=null&&web.getParent()!=holder)
                    ||!AgentVision.context(web).equals(expected)){
                fail("Capture interrompue. Actualise l’observation.");
                return;
            }
            ended=true;cleanup();
            try{info.put("private_capture_error",reason);}
            catch(Exception ignored){}
            retained(web,info,result);
        }
        void fail(String reason){if(ended)return;ended=true;cleanup();result.unavailable(reason);}
        void cleanup(){
            if(timeout!=null)WorkspaceCommands.UI.removeCallbacks(timeout);if(monitor!=null)WorkspaceCommands.UI.removeCallbacks(monitor);
            // Do not recycle a bitmap still owned by an in-flight PixelCopy or steal a resumed tab.
            try{
                if(moved&&BrowserWebState.alive(web)&&web.getSettings().getOffscreenPreRaster()!=preraster)
                    web.getSettings().setOffscreenPreRaster(preraster);
                if(moved&&(web.getParent()==holder||web.getParent()==null)){
                    if(web.getParent()==holder)holder.removeView(web);
                    if(BrowserWebState.alive(web)){
                        web.setVisibility(visibility);
                        web.setPivotX(oldPivotX);web.setPivotY(oldPivotY);
                        web.setScaleX(oldScaleX);web.setScaleY(oldScaleY);
                        if(layout!=null)web.setLayoutParams(layout);
                        if(web.getLeft()!=left||web.getTop()!=top||web.getRight()!=right||web.getBottom()!=bottom)
                            web.layout(left,top,right,bottom);
                    }
                }
            }catch(Exception ignored){}
            try{if(presentation!=null)presentation.dismiss();}catch(Exception ignored){}
            try{if(display!=null)display.release();}catch(Exception ignored){}
            try{if(reader!=null)reader.close();}catch(Exception ignored){}
        }
    }
}
