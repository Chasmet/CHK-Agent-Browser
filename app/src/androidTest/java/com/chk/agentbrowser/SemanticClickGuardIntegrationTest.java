package com.chk.agentbrowser;

import android.app.Instrumentation;
import android.content.Context;
import android.view.View.MeasureSpec;
import android.webkit.WebView;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public final class SemanticClickGuardIntegrationTest {
    private static final String URL="https://semantic-click.test/fixture";

    private static WebView newWebView(Instrumentation ins){
        Context app=ins.getTargetContext();
        AtomicReference<WebView> ref=new AtomicReference<>();
        ins.runOnMainSync(()->{
            WebView web=new WebView(app);ref.set(web);
            web.getSettings().setJavaScriptEnabled(true);
            web.measure(MeasureSpec.makeMeasureSpec(520,MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(480,MeasureSpec.EXACTLY));
            web.layout(0,0,520,480);
        });
        return ref.get();
    }

    @Test public void exactRowGuardRejectsDriftBeforeDispatch()throws Exception{
        Instrumentation ins=InstrumentationRegistry.getInstrumentation();
        Context app=ins.getTargetContext();
        WebView web=newWebView(ins);
        try{
            WebFixture.load(ins,web,URL,"<!doctype html><meta name='viewport' content='width=device-width,initial-scale=1'>"
                +"<div role='row' id='creation' aria-label='Création A'><button id='edit' onclick='window.clicks++'>Modifier</button></div>"
                +"<div role='row' aria-label='Création B'><button id='other' onclick='window.clicks+=100'>Modifier</button></div>"
                +"<script>window.clicks=0</script>","typeof window.clicks==='number'");
            JSONObject identity=new JSONObject().put("role","button").put("name","Modifier")
                .put("scope_role","row").put("scope_name","Création A");
            String guard=BrowserSemanticSelectors.guardPredicate(app,identity,URL);
            assertEquals(JSONObject.quote("Cible sémantique non confirmée"),
                eval(ins,web,BrowserScripts.click(JSONObject.quote("#other"),guard)));
            assertEquals("0",eval(ins,web,"window.clicks"));
            eval(ins,web,"document.querySelector('#creation').setAttribute('aria-label','Création C');true");
            assertEquals(JSONObject.quote("Cible sémantique non confirmée"),
                eval(ins,web,BrowserScripts.click(JSONObject.quote("#edit"),guard)));
            assertEquals("0",eval(ins,web,"window.clicks"));
            eval(ins,web,"document.querySelector('#creation').setAttribute('aria-label','Création A');true");
            assertEquals(JSONObject.quote("Clic effectué"),
                eval(ins,web,BrowserScripts.click(JSONObject.quote("#edit"),guard)));
            assertEquals("1",eval(ins,web,"window.clicks"));
        }finally{ins.runOnMainSync(web::destroy);}
    }

    @Test public void stableVisibleAreaRequiredForExactlyOneClick()throws Exception{
        Instrumentation ins=InstrumentationRegistry.getInstrumentation();
        WebView web=newWebView(ins);
        try{
            WebFixture.load(ins,web,URL,"<!doctype html><meta name='viewport' content='width=device-width,initial-scale=1'>"
                +"<style>body{margin:0} #go{display:block;width:96px;height:40px}"
                +"#cover{position:fixed;top:0;left:0;right:0;height:26px;z-index:10;opacity:0}</style>"
                +"<button id='go' onclick='window.clicks++'>Voir</button><div id='cover'></div>"
                +"<script>window.clicks=0;window.scrolls=0;"
                +"document.querySelector('#go').scrollIntoView=()=>window.scrolls++;</script>","window.clicks===0");
            String proof=BrowserScripts.condition("''","'Success!'","''");
            String first=BrowserScripts.prepareClick("'#go'",proof,"'one'",false);
            String next=BrowserScripts.prepareClick("'#go'",proof,"'one'",true);
            String click=BrowserScripts.click("'#go'",null,"'one'",proof);

            // The centre is covered, the bottom is visible. No needless scrolling or replay.
            assertEquals(JSONObject.quote("MOVING"),eval(ins,web,first));
            assertEquals(JSONObject.quote("READY"),eval(ins,web,next));
            assertEquals(JSONObject.quote("Clic effectué"),eval(ins,web,click));
            assertEquals(JSONObject.quote("Cible déplacée ou remplacée"),eval(ins,web,click));
            assertEquals("0",eval(ins,web,"window.scrolls"));
            assertEquals("1",eval(ins,web,"window.clicks"));

            // A transparent overlay still intercepts input. Its removal needs two fresh samples.
            eval(ins,web,"document.querySelector('#cover').style.height='100%';true");
            assertEquals(JSONObject.quote("COVERED"),eval(ins,web,first));
            assertEquals(JSONObject.quote("COVERED"),eval(ins,web,next));
            assertEquals("1",eval(ins,web,"window.scrolls"));
            eval(ins,web,"document.querySelector('#cover').remove();true");
            assertEquals(JSONObject.quote("MOVING"),eval(ins,web,next));
            assertEquals(JSONObject.quote("READY"),eval(ins,web,next));
            eval(ins,web,"document.querySelector('#go').style.marginTop='18px';true");
            assertEquals(JSONObject.quote("Cible déplacée ou remplacée"),eval(ins,web,click));

            // A virtual list can replace a node without changing either selector or label.
            assertEquals(JSONObject.quote("MOVING"),eval(ins,web,first));
            eval(ins,web,"var b=document.querySelector('#go');b.replaceWith(b.cloneNode(true));true");
            assertEquals(JSONObject.quote("STALE"),eval(ins,web,next));
            assertEquals(JSONObject.quote("MOVING"),eval(ins,web,first));
            assertEquals(JSONObject.quote("READY"),eval(ins,web,next));
            eval(ins,web,"document.body.append('Success!');true");
            assertEquals(JSONObject.quote("Déjà satisfait"),eval(ins,web,click));
            assertEquals("1",eval(ins,web,"window.clicks"));
        }finally{ins.runOnMainSync(web::destroy);}
    }

    private static String eval(Instrumentation ins,WebView web,String script)throws Exception{
        CountDownLatch done=new CountDownLatch(1);
        AtomicReference<String> result=new AtomicReference<>();
        ins.runOnMainSync(()->web.evaluateJavascript(script,raw->{result.set(raw);done.countDown();}));
        assertTrue("fixture callback",done.await(5,TimeUnit.SECONDS));
        return result.get();
    }
}
