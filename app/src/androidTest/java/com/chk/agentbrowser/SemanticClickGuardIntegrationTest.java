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

    @Test public void exactRowGuardRejectsDriftBeforeDispatch()throws Exception{
        Instrumentation ins=InstrumentationRegistry.getInstrumentation();
        Context app=ins.getTargetContext();
        AtomicReference<WebView> ref=new AtomicReference<>();
        ins.runOnMainSync(()->{
            WebView web=new WebView(app);ref.set(web);
            web.getSettings().setJavaScriptEnabled(true);
            web.measure(MeasureSpec.makeMeasureSpec(520,MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(480,MeasureSpec.EXACTLY));
            web.layout(0,0,520,480);
        });
        WebView web=ref.get();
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

    private static String eval(Instrumentation ins,WebView web,String script)throws Exception{
        CountDownLatch done=new CountDownLatch(1);
        AtomicReference<String> result=new AtomicReference<>();
        ins.runOnMainSync(()->web.evaluateJavascript(script,raw->{result.set(raw);done.countDown();}));
        assertTrue("fixture callback",done.await(5,TimeUnit.SECONDS));
        return result.get();
    }
}
