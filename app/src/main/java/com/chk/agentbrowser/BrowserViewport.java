package com.chk.agentbrowser;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.webkit.WebSettings;
import android.webkit.WebView;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import org.json.JSONArray;
import org.json.JSONObject;

/** A desktop User-Agent alone cannot unlock responsive desktop CSS. Main thread only. */
final class BrowserViewport {
    private static final String PREF="browser_site_settings";
    private static final Handler UI=new Handler(Looper.getMainLooper());
    private static final Map<WebView,Map<String,Mode>> OVERRIDES=new WeakHashMap<>();
    private static final Map<WebView,boolean[]> WIDE_SETTINGS=new WeakHashMap<>();
    // A tab keeps its last real desktop size even while no Activity owns it.
    private static final Map<WebView,DesktopGeometry> DESKTOP_SIZES=new WeakHashMap<>();
    private static final String PROBE="(function(){return JSON.stringify({css_width:innerWidth,css_height:innerHeight,client_width:document.documentElement.clientWidth,ready:document.readyState,url:location.href})})()";
    private static final class Mode {
        final boolean desktop;
        final int width;
        Mode(boolean desktop,int width){this.desktop=desktop;this.width=width;}
    }
    private BrowserViewport(){}
    static JSONObject parameters(String action,JSONObject args){
        try{
            JSONObject p=DesktopCommands.parameters(action,args);
            if(!"browser".equals(p.optString("tool")))return null;
            String operation=p.optString("operation");
            return "set_viewport".equals(operation)||"get_viewport".equals(operation)?p:null;
        }catch(Exception e){return null;}
    }
    static WebView target(List<WebView> tabs,WebView selected,JSONObject args){
        if(!args.has("tab_id"))return selected;
        String id=args.optString("tab_id","");
        if(id.isEmpty())return null;
        for(WebView tab:tabs)if(BrowserWebState.alive(tab)&&id.equals(BrowserTabIds.id(tab)))return tab;
        return null;
    }
    static String host(String url){
        try {
            if(!BrowserPolicy.webUrl(url))return "";
            String host=Uri.parse(url).getHost();
            return host==null?"":host.toLowerCase(java.util.Locale.ROOT);
        }catch(Exception e){return "";}
    }
    static int dp(Context app,float dp){
        return Math.round(dp*app.getResources().getDisplayMetrics().density);
    }
    static boolean desktop(Context app,String url){
        return desktop(app,null,url);
    }
    static boolean desktop(Context app,WebView web,String url){return mode(app,web,url).desktop;}
    static boolean hasOverride(WebView web,String url){return override(web,host(url))!=null;}
    static void clearOverride(WebView web,String url){
        Map<String,Mode> modes=OVERRIDES.get(web);
        if(modes!=null){modes.remove(host(url));if(modes.isEmpty())OVERRIDES.remove(web);}
    }
    private static Mode override(WebView web,String h){
        Map<String,Mode> modes=web==null?null:OVERRIDES.get(web);
        return modes==null?null:modes.get(h);
    }
    private static Mode mode(Context app,WebView web,String url){
        String h=host(url);
        Mode local=override(web,h);
        if(local!=null)return local;
        SharedPreferences p=app.getSharedPreferences(PREF,0);
        return new Mode(!h.isEmpty()&&p.getBoolean(h+":desktop",false),
            p.getInt(h+":desktop_width",1366)==1920?1920:1366);
    }
    private static Mode validate(String h,String mode,int width){
        if(h.isEmpty())throw new IllegalArgumentException("Page HTTP/HTTPS requise.");
        if(!"mobile".equals(mode)&&!"desktop".equals(mode)&&!"auto".equals(mode))
            throw new IllegalArgumentException("Choisir mobile, desktop ou auto.");
        if(width!=1366&&width!=1920)throw new IllegalArgumentException("Largeur PC : 1366 ou 1920.");
        return new Mode("desktop".equals(mode)||"auto".equals(mode)&&("github.com".equals(h)||"play.google.com".equals(h)),width);
    }
    static void change(Context app,String url,String mode,int requestedWidth){
        String h=host(url);Mode chosen=validate(h,mode,requestedWidth);
        app.getSharedPreferences(PREF,0).edit().putBoolean(h+":desktop",chosen.desktop)
            .putInt(h+":desktop_width",chosen.width).apply();
    }
    private static Mode changeTab(WebView web,String url,String mode,int width){
        String h=host(url);Mode chosen=validate(h,mode,width);
        Map<String,Mode> modes=OVERRIDES.get(web);
        if(modes==null){modes=new HashMap<>();OVERRIDES.put(web,modes);}
        modes.put(h,chosen);
        return chosen;
    }
    private static ViewGroup container(WebView web){
        if(!(web.getParent() instanceof ViewGroup))return null;
        ViewGroup parent=(ViewGroup)web.getParent();
        return parent.getId()==R.id.web_container&&parent.getWidth()>0&&parent.getHeight()>0?parent:null;
    }
    private static int expectedWidth(Context app,ViewGroup parent,Mode mode){
        return mode.desktop?dp(app,mode.width):parent==null?dp(app,540):parent.getWidth();
    }
    /** A detached renderer may not consume a smaller surface until it reattaches to a window. */
    private static Runnable stageShrink(Context app,WebView web,Mode mode){
        if(mode.desktop||web.getParent()!=null||web.isAttachedToWindow()
            ||web.getWidth()<=expectedWidth(app,null,mode)||!(app instanceof Activity))return ()->{};
        Activity activity=(Activity)app;
        View decor=activity.getWindow().getDecorView();
        if(activity.isFinishing()||activity.isDestroyed()||!decor.isAttachedToWindow()
            ||!(decor instanceof FrameLayout))return ()->{};
        FrameLayout root=(FrameLayout)decor;
        FrameLayout stage=new FrameLayout(app){
            @Override public boolean dispatchTouchEvent(MotionEvent event){return false;}
        };
        stage.setAlpha(0f);
        stage.setFocusable(false);
        stage.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        stage.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        int w=expectedWidth(app,null,mode),h=dp(app,960);
        Runnable cleanup=()->{
            if(web.getParent()==stage)stage.removeView(web);
            if(stage.getParent()==root)root.removeView(stage);
        };
        try{
            root.addView(stage,0,new FrameLayout.LayoutParams(w,h,Gravity.TOP|Gravity.LEFT));
            stage.addView(web,new FrameLayout.LayoutParams(w,h,Gravity.TOP|Gravity.LEFT));
            return cleanup;
        }catch(RuntimeException e){
            cleanup.run();
            return ()->{};
        }
    }
    private static void applyLayoutPolicy(WebView web,String url,Mode mode){
        WebSettings settings=web.getSettings();
        if(hasOverride(web,url)&&!mode.desktop){
            if(!WIDE_SETTINGS.containsKey(web))WIDE_SETTINGS.put(web,new boolean[]{
                settings.getUseWideViewPort(),settings.getLoadWithOverviewMode()
            });
            // Chromium can retain the 1920 CSS layout when a detached WebView shrinks.
            // With its wide viewport disabled, layout follows the native view width instead.
            // No reload or replacement of the user's document is required.
            if(settings.getLoadWithOverviewMode())settings.setLoadWithOverviewMode(false);
            if(settings.getUseWideViewPort())settings.setUseWideViewPort(false);
        }else{
            boolean[] previous=WIDE_SETTINGS.remove(web);
            if(previous!=null){
                if(settings.getUseWideViewPort()!=previous[0])settings.setUseWideViewPort(previous[0]);
                if(settings.getLoadWithOverviewMode()!=previous[1])settings.setLoadWithOverviewMode(previous[1]);
            }
        }
    }
    static FrameLayout.LayoutParams initialLayout(Context app,WebView web,ViewGroup parent,String url){
        Mode mode=mode(app,web,url);
        if(!mode.desktop)return new FrameLayout.LayoutParams(-1,-1,Gravity.TOP|Gravity.LEFT);
        DesktopGeometry size=desktopSize(app,web,parent,mode);
        return new FrameLayout.LayoutParams(size.width,size.height,Gravity.TOP|Gravity.LEFT);
    }
    private static DesktopGeometry desktopSize(Context app,WebView web,ViewGroup parent,Mode mode){
        int w=dp(app,mode.width);
        int fallback=dp(app,mode.width==1920?1080:768);
        DesktopGeometry size=DesktopGeometry.resolve(w,fallback,
            parent==null?0:parent.getWidth(),parent==null?0:parent.getHeight(),DESKTOP_SIZES.get(web));
        DESKTOP_SIZES.put(web,size);
        return size;
    }
    static void load(Context app,WebView web,String url){
        // Apply destination settings before the first network request and CSS
        // layout. No preliminary reload of a possibly unsaved editor.
        if(!BrowserWebState.alive(web))return;
        if(BrowserPolicy.webUrl(url)){
            BrowserSiteSettings.apply(app,web,url);
            layout(app,web,url,true);
        }
        web.loadUrl(url);
    }
    static void apply(Context app,WebView web,String url){
        layout(app,web,url,false);
    }
    private static void layout(Context app,WebView web,String url,boolean navigating){
        if(!BrowserWebState.alive(web))return;
        Mode mode=mode(app,web,url);
        ViewGroup parent=container(web);
        DesktopGeometry desktop=mode.desktop?desktopSize(app,web,parent,mode):null;
        if(desktop==null)DESKTOP_SIZES.remove(web);
        int w=desktop==null?expectedWidth(app,parent,mode):desktop.width;
        int h=desktop==null?(parent==null?dp(app,960):parent.getHeight()):desktop.height;
        // A retained tab may sit under a private capture parent. Its display-only
        // transform belongs to that parent until the tab returns to the main window.
        float scale=desktop==null?1f:parent==null&&web.getParent()!=null?web.getScaleX():parent==null?1f:desktop.scale;
        if(parent!=null){
            int lw=mode.desktop?w:ViewGroup.LayoutParams.MATCH_PARENT;
            int lh=mode.desktop?h:ViewGroup.LayoutParams.MATCH_PARENT;
            ViewGroup.LayoutParams old=web.getLayoutParams();
            if(old==null||old.width!=lw||old.height!=lh)
                web.setLayoutParams(new FrameLayout.LayoutParams(lw,lh,Gravity.TOP|Gravity.LEFT));
        }
        // A paused or detached view may not get another layout traversal.
        if(((navigating&&parent!=null&&!parent.isInLayout())||parent==null||!web.isShown()||web.getWindowVisibility()!=View.VISIBLE)
                &&(web.getWidth()!=w||web.getHeight()!=h)){
            web.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY));
            web.layout(0,0,w,h);
        }
        applyLayoutPolicy(web,url,mode);
        if(web.getPivotX()!=0f||!web.isLaidOut())web.setPivotX(0f);
        if(web.getPivotY()!=0f||!web.isLaidOut())web.setPivotY(0f);
        if(Math.abs(web.getScaleX()-scale)>0.00001f)web.setScaleX(scale);
        if(Math.abs(web.getScaleY()-scale)>0.00001f)web.setScaleY(scale);
        BackgroundWebDisplay.viewportChanged(web);
    }
    static JSONObject info(Context app,WebView web)throws Exception {
        String url=web.getUrl()==null?BrowserWebState.url(web):web.getUrl();
        Mode mode=mode(app,web,url);
        return new JSONObject().put("mode",mode.desktop?"desktop":"mobile")
            .put("scope",hasOverride(web,url)?"tab":"site_default").put("tab_id",BrowserTabIds.id(web))
            .put("requested_width_css",mode.desktop?mode.width:0)
            .put("expected_width_pixels",expectedWidth(app,container(web),mode))
            .put("view_width_pixels",web.getWidth()).put("view_height_pixels",web.getHeight())
            .put("visual_scale",web.getScaleX()).put("host",host(url))
            .put("desktop_user_agent",web.getSettings().getUserAgentString().contains("X11"));
    }
    static JSONObject measured(Context app,WebView web,JSONObject dom)throws Exception{
        JSONObject result=info(app,web);
        int width=dom.optInt("client_width",0);
        result.put("client_width_css",width);
        if(width>0)result.put("layout_matches",proof(app,result,dom));
        else result.put("layout_matches",JSONObject.NULL);
        return result;
    }
    private static boolean proof(Context app,JSONObject result,JSONObject measured)throws Exception{
        int wanted=result.getInt("expected_width_pixels");
        int css=measured.optInt("css_width"),client=measured.optInt("client_width");
        if(wanted<=0||Math.abs(wanted-result.getInt("view_width_pixels"))>2||css<=0||client<=0)return false;
        if("desktop".equals(result.getString("mode")))return client>=result.getInt("requested_width_css")-16;
        // A mobile viewport without a meta tag can legitimately use the 980px layout fallback.
        float logical=wanted/app.getResources().getDisplayMetrics().density;
        return client<=Math.max(1024,logical+32);
    }
    private static void verify(Context app,WebView web,String expectedHost,long beforeReload,Mode expected,
                               boolean reload,Runnable cleanup,AgentClient.ResultCallback cb){
        if(!cb.isActive()){cleanup.run();return;}
        class Check implements Runnable {
            boolean done;
            JSONObject last;
            final Runnable timeout=()->finish(false,"Largeur native et CSS non confirmée dans le délai.");
            void finish(boolean ok,String message){
                if(done)return;
                done=true;UI.removeCallbacks(timeout);UI.removeCallbacks(this);
                cleanup.run();
                if(!cb.isActive())return;
                try{
                    JSONObject out=last==null?new JSONObject().put("tab_id",BrowserTabIds.id(web)):last;
                    out.put("verified",ok).put("state",ok?"SUCCESS":"INDETERMINATE")
                        .put("reload_performed",reload);
                    if(message!=null)out.put("message",message);
                    cb.finish(ok,out.toString());
                }catch(Exception e){cb.finish(false,"Viewport non confirmé.");}
            }
            void retry(){if(!done)UI.postDelayed(this,150);}
            @Override public void run(){
                if(done)return;
                if(!cb.isActive()){finish(false,null);return;}
                if(!BrowserWebState.alive(web)){finish(false,"Onglet fermé avant la vérification.");return;}
                try{
                    String url=web.getUrl();
                    if(!expectedHost.equals(host(url))){finish(false,"Le domaine de l’onglet a changé.");return;}
                    Mode active=mode(app,web,url);
                    if(active.desktop!=expected.desktop||active.width!=expected.width){
                        finish(false,"L’affichage a été modifié par une autre action.");return;
                    }
                    long document=BrowserWebState.documentVersion(web);
                    if(reload&&(document<=beforeReload||!BrowserWebState.committed(web))){retry();return;}
                    web.evaluateJavascript(PROBE,raw->{
                        if(done||!cb.isActive())return;
                        if(!BrowserWebState.alive(web)){finish(false,"Onglet fermé avant la vérification.");return;}
                        try{
                            String now=web.getUrl();
                            if(!expectedHost.equals(host(now))){finish(false,"Le domaine de l’onglet a changé.");return;}
                            JSONObject measured=new JSONObject(new JSONArray("["+raw+"]").getString(0));
                            if(!now.equals(measured.optString("url"))||document!=BrowserWebState.documentVersion(web)
                                ||!("complete".equals(measured.optString("ready"))||"interactive".equals(measured.optString("ready")))){
                                retry();return;
                            }
                            Mode current=mode(app,web,now);
                            if(current.desktop!=expected.desktop||current.width!=expected.width){
                                finish(false,"L’affichage a été modifié par une autre action.");return;
                            }
                            last=info(app,web).put("dom",measured);
                            if(proof(app,last,measured))finish(true,null);else retry();
                        }catch(Exception e){retry();}
                    });
                }catch(Exception e){finish(false,"Viewport inaccessible.");}
            }
        }
        Check check=new Check();
        UI.postDelayed(check.timeout,reload?10000:4000);
        UI.post(check);
    }
    static void command(Context app,WebView web,JSONObject args,boolean write,AgentClient.ResultCallback cb){
        if(!cb.isActive())return;
        Runnable cleanup=()->{};
        try{
            String url=web.getUrl();String h=host(url);
            // BrowserAutomation already checks expected_host before reaching this point.
            Mode expected=mode(app,web,url);
            boolean reload=write&&args.optBoolean("reload",false);
            long previous=BrowserWebState.documentVersion(web);
            if(write){
                expected=changeTab(web,url,args.getString("mode"),args.optInt("width",1366));
                cleanup=stageShrink(app,web,expected);
                apply(app,web,url);
                if(reload){
                    BrowserSiteSettings.apply(app,web,url);
                    web.reload();
                }
                // Without explicit reload, leave the current document's user-agent alone.
                // BrowserSiteSettings applies the tab override on the next navigation.
            }
            verify(app,web,h,previous,expected,reload,cleanup,cb);
        }catch(Exception e){cleanup.run();cb.finish(false,"Mode PC non appliqué : "+e.getMessage());}
    }
}
