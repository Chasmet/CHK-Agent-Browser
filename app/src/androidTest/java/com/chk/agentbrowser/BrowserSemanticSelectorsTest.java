package com.chk.agentbrowser;

import android.app.Instrumentation;
import android.content.Context;
import android.view.View.MeasureSpec;
import android.webkit.WebView;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.json.JSONObject;
import org.junit.*;
import org.junit.runner.RunWith;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public final class BrowserSemanticSelectorsTest {
    private static final String HOST="semantic.test";
    private static final String URL="https://"+HOST+"/fixture";
    private final Instrumentation ins=InstrumentationRegistry.getInstrumentation();
    private final Context app=ins.getTargetContext();
    private WebView web;

    @Before public void setup(){
        ins.runOnMainSync(()->{
            web=new WebView(app);
            web.getSettings().setJavaScriptEnabled(true);
            web.measure(MeasureSpec.makeMeasureSpec(520,MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(480,MeasureSpec.EXACTLY));
            web.layout(0,0,520,480);
        });
    }
    @After public void close(){if(web!=null)ins.runOnMainSync(()->web.destroy());}
    private void page(String source)throws Exception{
        WebFixture.load(ins,web,URL,"<!doctype html><meta name='viewport' content='width=device-width,initial-scale=1'>"+source,"!!document.body");
    }
    private String evaluate(String source)throws Exception{
        CountDownLatch done=new CountDownLatch(1);
        AtomicReference<String> result=new AtomicReference<>();
        ins.runOnMainSync(()->web.evaluateJavascript(source,value->{result.set(value);done.countDown();}));
        assertTrue("fixture DOM callback",done.await(5,TimeUnit.SECONDS));
        return result.get();
    }
    private JSONObject read(JSONObject args)throws Exception{
        AtomicReference<String> value=new AtomicReference<>();CountDownLatch done=new CountDownLatch(1);
        BrowserSemanticSelectors.resolve(web,args.put("expected_host",HOST),(ok,result)->{
            value.set(result);done.countDown();
        });
        assertTrue("semantic helper callback",done.await(5,TimeUnit.SECONDS));
        return new JSONObject(value.get());
    }
    private JSONObject button(String name)throws Exception{
        return new JSONObject().put("role","button").put("name",name);
    }
    @Test public void rejectsDuplicateEvenWhenOnlyOneTargetIsOnScreen()throws Exception{
        page("<button id='first'>Planifier</button><button hidden>Planifier</button>"
            +"<div style='height:2500px'></div><button id='last'>Planifier</button>");
        JSONObject ambiguous=read(button("Planifier"));
        assertEquals(ambiguous.toString(),"ambiguous",ambiguous.getString("semantic_state"));
        assertFalse(ambiguous.has("selector"));
        assertEquals("0",evaluate("scrollY"));
        evaluate("document.getElementById('first').setAttribute('aria-hidden','true');true");
        JSONObject resolved=read(button("Planifier"));
        assertTrue(resolved.toString(),resolved.getBoolean("verified"));
        assertEquals("#last",resolved.getString("selector"));
        assertTrue(resolved.getBoolean("offscreen"));
        assertEquals("0",evaluate("scrollY"));
        assertEquals("no_match",read(button("Planif")).getString("semantic_state"));
    }
    @Test public void resolvesExactAccessibleNamesAndGuardRejectsDomDrift()throws Exception{
        page("<span id='title' hidden>Texte exact</span><button aria-labelledby='title' id='button'>Ignorer ce texte</button>"
            +"<button aria-label='Texte exact supplémentaire'>Deux</button>");
        JSONObject query=button("Texte exact");
        JSONObject proof=read(query);
        assertEquals(proof.toString(),"#button",proof.getString("selector"));
        String check="("+BrowserSemanticSelectors.guardPredicate(app,query,URL)+")(document.getElementById('button'))";
        assertEquals("true",evaluate(check));
        evaluate("document.getElementById('title').textContent='Titre changé';true");
        assertEquals("false",evaluate(check));
    }
    @Test public void requiresExactUniqueRowForGroundedUnlabeledSvg()throws Exception{
        String glyph="<button id='menu-button'><svg data-testid='more' aria-hidden='true' width='16' height='16'>"
            +"<circle cx='8' cy='8' r='3'></circle></svg></button>";
        page("<div role='row' aria-label='Création A'>"+glyph+"</div>"
            +"<div role='row' aria-label='Création B'><button><svg data-testid='more' width='16' height='16'></svg></button></div>");
        JSONObject query=new JSONObject().put("role","button").put("icon_testid","more");
        assertEquals("invalid_query",read(query).getString("reason"));
        query.put("scope_role","row").put("scope_name","Création A");
        JSONObject proof=read(query);
        assertEquals(proof.toString(),"#menu-button",proof.getString("selector"));
        assertEquals("role_and_grounded_svg",proof.getString("matched_by"));
        evaluate("document.querySelector('[aria-label=\"Création B\"]').setAttribute('aria-label','Création A');true");
        assertEquals("multiple_scopes",read(query).getString("reason"));
    }
}
