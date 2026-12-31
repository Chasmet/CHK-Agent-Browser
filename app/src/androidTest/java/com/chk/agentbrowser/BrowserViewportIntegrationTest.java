package com.chk.agentbrowser;

import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.webkit.WebView;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.json.JSONObject;
import static org.junit.Assert.*;

/** The desktop mode changes the physical Android WebView width, not only the user agent. */
@RunWith(AndroidJUnit4.class)
public final class BrowserViewportIntegrationTest {
    @Test public void desktopAndMobileChangeRealWebViewWidth()throws Exception{
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        String site="https://play.google.com/console";
        android.content.SharedPreferences pref=context.getSharedPreferences("browser_site_settings",0);
        boolean original=pref.getBoolean("play.google.com:desktop",false);
        int oldWidth=pref.getInt("play.google.com:desktop_width",1366);
        AtomicReference<WebView> reference=new AtomicReference<>();
        try{
            InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{
                WebView web=new WebView(context);
                web.getSettings().setJavaScriptEnabled(true);
                web.getSettings().setUseWideViewPort(true);
                web.getSettings().setLoadWithOverviewMode(true);
                reference.set(web);
                BrowserViewport.change(context,site,"desktop",1366);
                BrowserViewport.apply(context,web,site);
                assertEquals(BrowserViewport.dp(context,1366),web.getWidth());
                assertTrue(BrowserViewport.desktop(context,site));
                BrowserViewport.change(context,site,"desktop",1920);
                BrowserViewport.apply(context,web,site);
                assertEquals(BrowserViewport.dp(context,1920),web.getWidth());
                BrowserViewport.change(context,site,"mobile",1366);
                BrowserViewport.apply(context,web,site);
                assertEquals(BrowserViewport.dp(context,540),web.getWidth());
                assertFalse(BrowserViewport.desktop(context,site));
                BrowserViewport.change(context,site,"auto",1366);
                assertTrue(BrowserViewport.desktop(context,site));
            });
        }finally{
            pref.edit().putBoolean("play.google.com:desktop",original)
                .putInt("play.google.com:desktop_width",oldWidth).commit();
            if(reference.get()!=null)InstrumentationRegistry.getInstrumentation().runOnMainSync(()->reference.get().destroy());
        }
    }

    @Test public void desktopKeepsDimensionsWhenDetachedAndRejectsPreTouchContext(){
        Instrumentation ins=InstrumentationRegistry.getInstrumentation();
        Context app=ins.getTargetContext();
        String url="https://chk-layout.test/",host="chk-layout.test";
        SharedPreferences prefs=app.getSharedPreferences("browser_site_settings",0);
        ins.runOnMainSync(()->{
            WebView web=new WebView(app);
            android.widget.FrameLayout parent=new android.widget.FrameLayout(app);
            parent.setId(R.id.web_container);
            try{
                parent.layout(0,0,1080,1734);
                BrowserViewport.change(app,url,"desktop",1366);
                parent.addView(web,BrowserViewport.initialLayout(app,web,parent,url));
                BrowserViewport.apply(app,web,url);
                int width=web.getWidth(),height=web.getHeight();
                assertEquals(1734,Math.round(height*web.getScaleY()));
                String before=AgentVision.context(web);
                BrowserWebState.userTouch(web);
                assertNotEquals(before,AgentVision.context(web));
                parent.removeView(web);
                BrowserViewport.apply(app,web,url);
                assertEquals(width,web.getWidth());assertEquals(height,web.getHeight());
                parent.addView(web,BrowserViewport.initialLayout(app,web,parent,url));
                BrowserViewport.apply(app,web,url);
                assertEquals(width,web.getWidth());assertEquals(height,web.getHeight());
                assertEquals(1080,Math.round(width*web.getScaleX()));
            }finally{
                parent.removeView(web);BrowserWebState.close(web);web.destroy();
                prefs.edit().remove(host+":desktop").remove(host+":desktop_width").apply();
            }
        });
    }

    private static final String FIXTURE="<!doctype html><meta name='viewport' content='width=device-width, initial-scale=1'>"
        +"<form><input id='draft'></form>";
    private static final class Reply {
        boolean ok;
        String raw;
        JSONObject json()throws Exception{return new JSONObject(raw);}
    }
    private static Reply local3(Context app,String action,JSONObject args)throws Exception{
        Reply reply=new Reply();CountDownLatch done=new CountDownLatch(1);
        AgentClient.get(app).executeLocal3(action,args,(ok,raw)->{
            reply.ok=ok;reply.raw=raw;done.countDown();
        });
        assertTrue("Local 3 viewport reply",done.await(12,TimeUnit.SECONDS));
        return reply;
    }
    private static String javascript(Instrumentation ins,WebView web,String script)throws Exception{
        CountDownLatch done=new CountDownLatch(1);AtomicReference<String> result=new AtomicReference<>();
        ins.runOnMainSync(()->web.evaluateJavascript(script,raw->{result.set(raw);done.countDown();}));
        assertTrue("WebView reply",done.await(5,TimeUnit.SECONDS));
        return result.get();
    }
    @Test public void local3ViewportTargetsHiddenTabAndVerifiesReadbackWithoutReload()throws Exception{
        Instrumentation ins=InstrumentationRegistry.getInstrumentation();
        Context app=ins.getTargetContext();
        SharedPreferences browser=app.getSharedPreferences("browser_mcp_v1",0);
        SharedPreferences local=app.getSharedPreferences("chk_local3_v1",0);
        SharedPreferences ui=app.getSharedPreferences("mobile_ui",0);
        SharedPreferences updates=app.getSharedPreferences("update_monitor",0);
        String previousTabs=ui.getString("tabs","[]");int previousTab=ui.getInt("active_tab",0);
        boolean previousAuto=browser.getBoolean("autonomous_mode",false);
        boolean previousUpdates=updates.getBoolean("enabled",true);
        boolean previousEnabled=local.getBoolean("enabled",false),previousPermissions=local.getBoolean("persistent_permissions",true);
        browser.edit().putBoolean("autonomous_mode",true).commit();
        local.edit().putBoolean("enabled",true).putBoolean("persistent_permissions",true).commit();
        ui.edit().putString("tabs",new org.json.JSONArray().put("https://viewport-regression.test/").toString())
            .putInt("active_tab",0).commit();
        updates.edit().putBoolean("enabled",false).commit();
        MainActivity activity=null;
        try{
            activity=(MainActivity)ins.startActivitySync(new Intent(app,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TASK));
            ins.waitForIdleSync();
            MainActivity owner=activity;
            Field current=MainActivity.class.getDeclaredField("current");current.setAccessible(true);
            Method newTab=MainActivity.class.getDeclaredMethod("newTab",String.class);newTab.setAccessible(true);
            AtomicReference<WebView> first=new AtomicReference<>(),second=new AtomicReference<>();
            AtomicReference<String> target=new AtomicReference<>();
            String host="viewport-regression.test",url="https://"+host+"/";
            ins.runOnMainSync(()->{
                try{
                    newTab.invoke(owner,url+"first");first.set((WebView)current.get(owner));
                    target.set(BrowserTabIds.id(first.get()));
                }catch(Exception e){throw new AssertionError(e);}
            });
            WebFixture.load(ins,first.get(),url+"first",FIXTURE,"!!document.querySelector('#draft')");
            assertEquals(JSONObject.quote("conserver"),javascript(ins,first.get(),"document.querySelector('#draft').value='conserver'"));
            ins.runOnMainSync(()->{
                try{newTab.invoke(owner,url+"second");second.set((WebView)current.get(owner));}
                catch(Exception e){throw new AssertionError(e);}
            });
            WebFixture.load(ins,second.get(),url+"second",FIXTURE,"!!document.querySelector('#draft')");
            JSONObject args=new JSONObject().put("tab_id",target.get()).put("expected_host",host);
            Reply set=local3(app,"browser_viewport",new JSONObject(args.toString()).put("mode","desktop").put("width",1920));
            assertTrue(set.raw,set.ok);
            assertEquals(target.get(),set.json().getString("tab_id"));
            assertEquals("tab",set.json().getString("scope"));
            assertFalse(set.json().getBoolean("reload_performed"));
            assertTrue(set.json().getBoolean("verified"));
            assertEquals(1920,set.json().getInt("requested_width_css"));
            assertTrue(set.json().getJSONObject("dom").getInt("client_width")>=1904);
            Reply other=local3(app,"browser_viewport_status",new JSONObject().put("expected_host",host));
            assertTrue(other.raw,other.ok);
            assertEquals("mobile",other.json().getString("mode"));
            assertNotEquals(target.get(),other.json().getString("tab_id"));
            assertSame(second.get(),current.get(owner));
            assertFalse(local3(app,"browser_viewport",new JSONObject(args.toString()).put("mode","mobile")
                .put("expected_host","wrong.test")).ok);
            assertFalse(local3(app,"browser_viewport_status",new JSONObject(args.toString()).put("tab_id","tab-unknown")).ok);
            Reply read=local3(app,"browser_viewport_status",args);
            assertTrue(read.raw,read.ok);assertEquals("desktop",read.json().getString("mode"));
            Reply mobile=local3(app,"browser_viewport",new JSONObject(args.toString()).put("mode","mobile"));
            assertTrue(mobile.raw,mobile.ok);assertEquals("mobile",mobile.json().getString("mode"));
            assertTrue(mobile.json().getJSONObject("dom").getInt("client_width")<1904);
            ins.runOnMainSync(()->assertNull("The temporary staging view must be removed",first.get().getParent()));
            assertSame(second.get(),current.get(owner));
            Reply mobileReadback=local3(app,"browser_viewport_status",args);
            assertTrue(mobileReadback.raw,mobileReadback.ok);
            assertEquals("mobile",mobileReadback.json().getString("mode"));
            assertEquals(JSONObject.quote("conserver"),javascript(ins,first.get(),"document.querySelector('#draft').value"));
        }finally{
            local.edit().putBoolean("enabled",false).commit();
            if(activity!=null){MainActivity owner=activity;ins.runOnMainSync(owner::finish);}
            ins.waitForIdleSync();
            local.edit().putBoolean("enabled",previousEnabled).putBoolean("persistent_permissions",previousPermissions).commit();
            browser.edit().putBoolean("autonomous_mode",previousAuto).commit();
            ui.edit().putString("tabs",previousTabs).putInt("active_tab",previousTab).commit();
            updates.edit().putBoolean("enabled",previousUpdates).commit();
        }
    }
}
