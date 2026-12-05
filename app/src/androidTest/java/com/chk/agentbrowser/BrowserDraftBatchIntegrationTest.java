package com.chk.agentbrowser;

import android.app.Instrumentation;
import android.view.View;
import android.webkit.WebView;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public final class BrowserDraftBatchIntegrationTest {
    private static final String URL="https://draft-batch.example.test/synthetic";
    private static JSONObject base(String tab)throws Exception{
        return new JSONObject().put("tab_id",tab).put("expected_host","draft-batch.example.test")
            .put("expected_url",URL).put("row_selector","article").put("label_selector",".file")
            .put("caption_selector",".caption").put("slot_selector",".slot");
    }
    private static JSONObject item(int i)throws Exception{
        return new JSONObject().put("id","clip"+i).put("media_label","clip-"+i+".mp4")
            .put("caption","Néon d’Andromède "+i).put("slot_text","0"+(5+i)+"/12/2026 18:00")
            .put("steps",new JSONArray().put(new JSONObject().put("phase","open_editor")
                .put("name","Modifier").put("selector","#edit"+i).put("expect_selector","#prepared"+i)));
    }
    private static JSONArray plan(JSONObject base,JSONArray items)throws Exception{
        return BrowserDraftBatch.expand(new JSONObject().put("args",base.put("items",items)));
    }
    private static String html() {
        StringBuilder doc=new StringBuilder("<meta name='viewport' content='width=device-width,initial-scale=1'><main>");
        for(int i=0;i<5;i++){
            int day=5+i;
            doc.append("<article><p class=file>clip-").append(i).append(".mp4</p><p class=caption>ancien</p><p class=slot>à faire</p>")
                .append("<button type=button id=edit").append(i).append(" onclick='const r=this.closest(\"article\");r.querySelector(\".caption\").textContent=\"Néon d’Andromède ")
                .append(i).append("\";r.querySelector(\".slot\").textContent=\"0").append(day).append("/12/2026 18:00\";")
                .append("r.querySelector(\"b\").hidden=false;window.__edits=(window.__edits||0)+1'>Modifier</button>")
                .append("<b hidden id=prepared").append(i).append(">Préparé</b></article>");
        }
        return doc.append("</main><form><button type=submit id=publish onclick='window.__published=1'>Publier (5)</button></form>").toString();
    }
    private static JSONObject invoke(Instrumentation ins,WebView web,JSONObject params,String token)throws Exception{
        CountDownLatch done=new CountDownLatch(1);
        AtomicReference<String> output=new AtomicReference<>();
        ins.runOnMainSync(()->BrowserDraftBatch.execute(web,params,token,(ok,text)->{output.set(text);done.countDown();}));
        assertTrue("Fixture batch callback",done.await(10,TimeUnit.SECONDS));
        return new JSONObject(output.get());
    }
    private static String evaluate(Instrumentation ins,WebView web,String script)throws Exception{
        CountDownLatch done=new CountDownLatch(1);AtomicReference<String> value=new AtomicReference<>();
        ins.runOnMainSync(()->web.evaluateJavascript(script,s->{value.set(s);done.countDown();}));
        assertTrue(done.await(10,TimeUnit.SECONDS));return value.get();
    }
    @Test public void rejectsDuplicateFileOrDateAndMoreThanFiveRows()throws Exception{
        JSONArray duplicate=new JSONArray().put(item(0)).put(item(1).put("media_label","clip-0.mp4"));
        try{plan(base("tab-test"),duplicate);fail("Duplicate file passed");}catch(Exception expected){assertTrue(expected.getMessage().contains("distincts"));}
        JSONArray sameSlot=new JSONArray().put(item(0)).put(item(1).put("slot_text","05/12/2026 18:00"));
        try{plan(base("tab-test"),sameSlot);fail("Duplicate slot passed");}catch(Exception expected){assertTrue(expected.getMessage().contains("distincts"));}
        JSONArray six=new JSONArray();for(int i=0;i<6;i++)six.put(item(i));
        try{plan(base("tab-test"),six);fail("Six rows passed");}catch(Exception expected){assertTrue(expected.getMessage().contains("1 à 5"));}
        JSONObject unsafe=item(0);
        unsafe.getJSONArray("steps").getJSONObject(0).put("phase","publish");
        try{plan(base("tab-test"),new JSONArray().put(unsafe));fail("Publish phase compiled");}catch(Exception expected){assertTrue(expected.getMessage().contains("inconnue"));}
    }
    @Test public void fiveRowsVerifyIndependentlyAndTogetherWithoutPublishing()throws Exception{
        Instrumentation ins=InstrumentationRegistry.getInstrumentation();
        AtomicReference<WebView> view=new AtomicReference<>();AtomicReference<String> tab=new AtomicReference<>();
        ins.runOnMainSync(()->{
            WebView web=new WebView(ins.getTargetContext());web.getSettings().setJavaScriptEnabled(true);
            web.measure(View.MeasureSpec.makeMeasureSpec(900,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(1600,View.MeasureSpec.EXACTLY));
            web.layout(0,0,900,1600);view.set(web);tab.set(BrowserTabIds.id(web));
        });
        try{
            WebView web=view.get();WebFixture.load(ins,web,URL,html(),"document.querySelectorAll('article').length===5");
            JSONArray inputs=new JSONArray();for(int i=0;i<5;i++)inputs.put(item(i));
            JSONArray steps=plan(base(tab.get()),inputs);
            assertEquals(17,steps.length());String token=invoke(ins,web,steps.getJSONObject(0).getJSONObject("args"),"").getString("page_token");
            long started=android.os.SystemClock.elapsedRealtime();
            for(int i=1;i<steps.length();i++){
                JSONObject step=steps.getJSONObject(i),args=step.getJSONObject("args");
                JSONObject result=invoke(ins,web,args,token);
                assertTrue("step "+step.getString("id")+": "+result,result.getBoolean("ok"));
                if(step.has("verify"))assertTrue(invoke(ins,web,step.getJSONObject("verify").getJSONObject("args"),token).getBoolean("verified"));
            }
            assertEquals("5",evaluate(ins,web,"window.__edits"));
            assertEquals("false",evaluate(ins,web,"!!window.__published"));
            assertTrue(invoke(ins,web,steps.getJSONObject(2).getJSONObject("args"),token).optBoolean("already_set"));
            assertEquals("5",evaluate(ins,web,"window.__edits"));
            JSONObject effect=steps.getJSONObject(2).getJSONObject("args");
            JSONObject invalid=new JSONObject(effect.toString()).put("selector","#publish").put("name","Publier (5)");
            assertFalse(invoke(ins,web,invalid,token).getBoolean("ok"));
            assertEquals("false",evaluate(ins,web,"!!window.__published"));
            evaluate(ins,web,"document.querySelectorAll('.slot')[4].textContent='09/12/2026 18:05'");
            JSONObject all=steps.getJSONObject(steps.length()-1).getJSONObject("args");
            assertFalse(invoke(ins,web,all,token).getBoolean("verified"));
            evaluate(ins,web,"document.querySelector('main').appendChild(document.querySelector('article').cloneNode(true))");
            assertFalse(invoke(ins,web,steps.getJSONObject(1).getJSONObject("args"),token).getBoolean("verified"));
            android.util.Log.i("BrowserDraftBatchTest","Five synthetic drafts, exact proof and no publish in "+(android.os.SystemClock.elapsedRealtime()-started)+" ms");
        }finally{ins.runOnMainSync(()->view.get().destroy());}
    }
}
