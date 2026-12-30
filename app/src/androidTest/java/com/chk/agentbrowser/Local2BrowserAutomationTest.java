package com.chk.agentbrowser;

import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.webkit.WebView;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.*;
import org.junit.runner.RunWith;
import java.io.RandomAccessFile;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.Assert.*;

/** Real Local 2 dispatch and WebViews, no personal media, account, or public upload. */
@RunWith(AndroidJUnit4.class)
public final class Local2BrowserAutomationTest {
    private final Instrumentation instrument=InstrumentationRegistry.getInstrumentation();
    private Context app;
    private MainActivity browser;
    private SettingsActivity settings;
    private SharedPreferences render,local,ui,updates;
    private boolean oldRender,oldAuto,oldLocal,oldUpdates;
    private String oldUrl,oldTabs;
    private int oldTab;
    private String path,job;
    @Before public void setup(){
        app=instrument.getTargetContext();render=app.getSharedPreferences("browser_mcp_v1",0);
        local=app.getSharedPreferences("chk_local2_v1",0);ui=app.getSharedPreferences("mobile_ui",0);
        updates=app.getSharedPreferences("update_monitor",0);
        oldRender=render.getBoolean("enabled",false);oldAuto=render.getBoolean("autonomous_mode",false);
        oldLocal=local.getBoolean("enabled",false);oldUrl=local.getString("url","");
        oldTabs=ui.getString("tabs","[]");oldTab=ui.getInt("active_tab",0);oldUpdates=updates.getBoolean("enabled",true);
        render.edit().putBoolean("enabled",false).putBoolean("autonomous_mode",true).commit();
        local.edit().putBoolean("enabled",true).putString("url","").commit();
        updates.edit().putBoolean("enabled",false).commit();
        ui.edit().putString("tabs","[\"https://example.com/\"]").putInt("active_tab",0).commit();
        job="web_"+UUID.randomUUID().toString().replace("-","");
    }
    @After public void cleanup()throws Exception{
        if(settings!=null)instrument.runOnMainSync(settings::finish);
        local.edit().putBoolean("enabled",false).commit();
        if(browser!=null)finishBrowser();
        instrument.waitForIdleSync();instrument.runOnMainSync(()->AgentClient.get(app).closeRetainedBrowser());
        app.stopService(new Intent(app,AgentService.class));instrument.runOnMainSync(()->Local2Client.get(app).stop());
        if(path!=null)new WorkspaceStore(app).file(path).delete();
        app.getSharedPreferences("browser_upload_jobs_v1",0).edit().remove("job_"+job).commit();
        java.io.File publication=AgentFiles.journal(app,"publications",job);if(publication.exists())publication.delete();
        render.edit().putBoolean("enabled",oldRender).putBoolean("autonomous_mode",oldAuto).commit();
        local.edit().putBoolean("enabled",oldLocal).putString("url",oldUrl).commit();
        ui.edit().putString("tabs",oldTabs).putInt("active_tab",oldTab).commit();
        updates.edit().putBoolean("enabled",oldUpdates).commit();
    }
    private static final class Result {
        boolean ok;String text;
        JSONObject json()throws Exception{assertTrue(text,ok);return new JSONObject(text);}
    }
    private Result call(String action,JSONObject args)throws Exception{
        Result r=new Result();CountDownLatch done=new CountDownLatch(1);
        AgentClient.get(app).executeLocal2(action,args,(ok,text)->{r.ok=ok;r.text=text;done.countDown();});
        assertTrue("Local 2 callback timed out",done.await(40,TimeUnit.SECONDS));return r;
    }
    private Result nativeCall(String action,JSONObject args)throws Exception{
        return call("android_action",new JSONObject().put("action",action).put("args",args));
    }
    private Result browserCall(String operation,JSONObject args)throws Exception{
        return nativeCall("desktop",new JSONObject(args.toString()).put("tool","browser").put("operation",operation));
    }
    private WebView web()throws Exception{
        java.lang.reflect.Field f=MainActivity.class.getDeclaredField("current");f.setAccessible(true);return (WebView)f.get(browser);
    }
    private WebView open(String host,String html)throws Exception{
        browser=(MainActivity)instrument.startActivitySync(new Intent(app,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TASK));
        WebView web=web();WebFixture.load(instrument,web,"https://"+host+"/fixture",html,"!!document.body");return web;
    }
    private String eval(WebView web,String script)throws Exception{
        CountDownLatch done=new CountDownLatch(1);AtomicReference<String> value=new AtomicReference<>();
        instrument.runOnMainSync(()->web.evaluateJavascript(script,v->{value.set(v);done.countDown();}));
        assertTrue(done.await(10,TimeUnit.SECONDS));return value.get();
    }
    private Result scrollDirect(WebView web,JSONObject args)throws Exception{
        Result result=new Result();CountDownLatch done=new CountDownLatch(1);
        instrument.runOnMainSync(()->BrowserScroll.run(web,args,WorkspaceCommands.UI,(ok,text)->{result.ok=ok;result.text=text;done.countDown();}));
        assertTrue("Scroll callback timed out",done.await(10,TimeUnit.SECONDS));return result;
    }
    @Test public void scrollMeasuresInnerListAndRejectsInvalidDirection()throws Exception{
        WebView page=open("example.com","<html><body><div id='list' style='height:180px;width:260px;overflow-y:scroll'><div style='height:2000px'>Long list</div></div></body></html>");
        JSONObject args=new JSONObject().put("direction","down").put("pixels",140);
        JSONObject outcome=scrollDirect(page,args).json();
        assertTrue(outcome.toString(),outcome.getBoolean("movement_verified"));
        assertTrue(Double.parseDouble(eval(page,"document.querySelector('#list').scrollTop"))>0);
        JSONObject reverse=scrollDirect(page,new JSONObject().put("direction","up").put("selector","#list").put("pixels",140)).json();
        assertTrue(reverse.toString(),reverse.getBoolean("movement_verified"));
        assertEquals(0.0,Double.parseDouble(eval(page,"document.querySelector('#list').scrollTop")),0.01);
        Result invalid=scrollDirect(page,new JSONObject().put("direction","sideways"));
        assertFalse(invalid.ok);
    }
    @Test public void scheduleRadioSelectorSurvivesReactiveIdChange()throws Exception{
        WebView page=open("example.com","<html><body><input id='dynamic_1' type='radio' name='postSchedule' value='schedule'>"
            +"<script>document.querySelector('input').addEventListener('change',function(){this.id='dynamic_2';});</script></body></html>");
        JSONObject form=call("browser_get_form",new JSONObject()).json();
        JSONArray controls=form.getJSONArray("dynamic_controls");String selector="";
        for(int i=0;i<controls.length();i++){JSONObject item=controls.getJSONObject(i);if("radio".equals(item.optString("type")))selector=item.getString("selector");}
        assertTrue("Stable selector required: "+selector,selector.contains("name=")&&selector.contains("value="));
        JSONArray fields=new JSONArray().put(field(selector,"check",true));
        JSONObject args=new JSONObject().put("expected_host","example.com").put("fields",fields);
        assertTrue(nativeCall("browser_fill_fields",args).json().getBoolean("verified"));
        assertEquals("\"dynamic_2\"",eval(page,"document.querySelector('input').id"));
        assertTrue(nativeCall("browser_verify_fields",args).json().getBoolean("verified"));
    }
    @Test public void contentEditableNotifiesReactiveInputHandler()throws Exception{
        WebView page=open("example.com","<html><body><div id='caption' contenteditable='true'>Original</div><output id='preview'></output>"
            +"<script>document.querySelector('#caption').addEventListener('input',function(e){if(e.inputType==='insertText')document.querySelector('#preview').textContent=this.textContent;});</script></body></html>");
        JSONArray fields=new JSONArray().put(field("#caption","text","Dans la brume #CHK"));
        JSONObject args=new JSONObject().put("expected_host","example.com").put("fields",fields);
        assertTrue(nativeCall("browser_fill_fields",args).json().getBoolean("verified"));
        assertEquals("\"Dans la brume #CHK\"",eval(page,"document.querySelector('#preview').textContent"));
    }
    // Exercise the new standalone WebView fixtures through the existing CI suite.
    @Test public void draftBatchPreparesAndVerifiesWithoutPublishing()throws Exception{
        BrowserDraftBatchIntegrationTest fixture=new BrowserDraftBatchIntegrationTest();
        fixture.rejectsDuplicateFileOrDateAndMoreThanFiveRows();
        fixture.fiveRowsVerifyIndependentlyAndTogetherWithoutPublishing();
    }
    @Test public void semanticTargetsRespectVisibilityNamesAndRowOwnership()throws Exception{
        BrowserSemanticSelectorsTest fixture=new BrowserSemanticSelectorsTest();
        try{fixture.setup();fixture.rejectsDuplicateEvenWhenOnlyOneTargetIsOnScreen();}
        finally{fixture.close();}
        fixture=new BrowserSemanticSelectorsTest();
        try{fixture.setup();fixture.resolvesExactAccessibleNamesAndGuardRejectsDomDrift();}
        finally{fixture.close();}
        fixture=new BrowserSemanticSelectorsTest();
        try{fixture.setup();fixture.requiresExactUniqueRowForGroundedUnlabeledSvg();}
        finally{fixture.close();}
    }
    @Test public void semanticClickCannotDispatchAfterIdentityDrift()throws Exception{
        new SemanticClickGuardIntegrationTest().exactRowGuardRejectsDriftBeforeDispatch();
    }
    @Test public void creatorShortcutsUseTheWebHomeAndOpenTheirExactUrls()throws Exception{
        open("example.com","<html><body>Offline test fixture</body></html>");
        String[] labels={"Google","YouTube","ChatGPT","GitHub","YouTube Studio","TikTok Studio","Instagram"};
        String[] expected={"https://www.google.com","https://www.youtube.com","https://chatgpt.com","https://github.com",
            "https://studio.youtube.com/","https://www.tiktok.com/tiktokstudio","https://www.instagram.com/"};
        instrument.runOnMainSync(()->{
            java.util.ArrayList<String> opened=new java.util.ArrayList<>();
            BrowserHome tested=new BrowserHome(browser,browser.findViewById(R.id.address),
                new BrowserStore(app),opened::add);
            android.view.View homeView=browser.findViewById(R.id.start_page);
            for(String label:labels){
                tested.newStart();
                tested.page("https://www.google.com/");
                assertEquals(android.view.View.VISIBLE,homeView.getVisibility());
                java.util.ArrayList<android.view.View> matches=new java.util.ArrayList<>();
                homeView.findViewsWithText(matches,label,android.view.View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
                android.view.View tile=null;
                for(android.view.View match:matches)if(label.contentEquals(match.getContentDescription())){
                    assertNull(label,tile);tile=match;
                }
                assertNotNull(label,tile);
                assertTrue(label,tile.isFocusable());
                assertTrue(label,tile.performClick());
            }
            assertArrayEquals(expected,opened.toArray(new String[0]));
            tested.page("https://example.com/");
            assertEquals(android.view.View.GONE,homeView.getVisibility());
        });
    }
    @Test public void youtubeShortsRejectsWrongSavedTimeAndVerifiesExactDraft()throws Exception{
        String channel="UCaaaaaaaaaaaaaaaaaaaaaa",id="A123456789B",title="Néon d’Andromède";
        String link="<a id='video-link' href='https://youtube.com/shorts/"+id+"'>Short</a>";
        String html="<main>"+link+"<div id='title-textarea'><div contenteditable='true'>fichier.mp4</div></div>"
            +"<div id='description-textarea'><div contenteditable='true'>ancien</div></div></main>"
            +"<ytcp-video-share-dialog><tp-yt-paper-dialog><p>Video scheduled</p>"
            +"<p id='confirmation'>Your video will be set to public on December 5, 2026 at 6:30 PM</p>"
            +"<p>"+title+"</p><a href='https://youtube.com/shorts/"+id+"?feature=share'>Short</a>"
            +"</tp-yt-paper-dialog></ytcp-video-share-dialog>";
        WebView web=open("studio.youtube.com","<!doctype html><p>fixture</p>");
        WebFixture.load(instrument,web,"https://studio.youtube.com/channel/"+channel+"/videos/short?d=ud&udvid="+id,html,"!!document.getElementById('confirmation')");
        JSONObject config=new JSONObject().put("channel_id",channel).put("video_id",id).put("title",title)
            .put("description","Rap français.").put("dates",new JSONArray().put("December 5, 2026"))
            .put("times",new JSONArray().put("6:00 PM"));
        String prepare=YouTubeShortsFlow.fixtureScript(app,config,"prepare");
        assertTrue(new JSONObject(new JSONArray("["+eval(web,prepare)+"]").getString(0)).getBoolean("verified"));
        String receipt=YouTubeShortsFlow.fixtureScript(app,config,"receipt");
        JSONObject wrong=new JSONObject(new JSONArray("["+eval(web,receipt)+"]").getString(0));
        assertEquals("schedule_mismatch",wrong.getString("state"));assertFalse(wrong.getBoolean("verified"));
        eval(web,"document.getElementById('confirmation').innerText='Your video will be set to public on December 5, 2026 at 6:00 PM';true");
        JSONObject right=new JSONObject(new JSONArray("["+eval(web,receipt)+"]").getString(0));
        assertTrue(right.getBoolean("verified"));assertFalse(right.getBoolean("publication_submitted"));
    }

    @Test public void legacyDesktopCarrierFillsAndVerifiesDynamicFields()throws Exception{
        WebView web=open("example.com","<html><body><input id='title'><div id='caption' contenteditable='true'></div>"
            +"<input type='checkbox' id='audience'><select id='visibility'><option value='private'>Private</option><option value='schedule'>Schedule</option></select>"
            +"<input type='date' id='date'><input type='time' id='time'><input id='secret' type='password'></body></html>");
        JSONObject caps=nativeCall("files_browser_capabilities",new JSONObject()).json();assertEquals(2,caps.getInt("version"));
        JSONArray fields=new JSONArray().put(field("#title","text","Fixture title"))
            .put(field("#caption","text","Une description #Shorts"))
            .put(field("#audience","check",true)).put(field("#visibility","select","schedule"))
            .put(field("#date","text","2027-01-24")).put(field("#time","text","18:00"));
        JSONObject args=new JSONObject().put("expected_host","example.com").put("fields",fields);
        assertEquals(6,nativeCall("browser_fill_fields",args).json().getInt("count"));
        assertTrue(nativeCall("browser_verify_fields",args).json().getBoolean("verified"));
        assertTrue(browserCall("fill_form",args).ok);assertEquals("true",eval(web,"document.querySelector('#audience').checked"));
        assertFalse(browserCall("fill_form",new JSONObject(args.toString()).put("expected_host","other.example")).ok);
        assertFalse(browserCall("fill_form",new JSONObject().put("expected_host","example.com")
            .put("fields",new JSONArray().put(field("#secret","text","blocked")))).ok);
        assertEquals("\"\"",eval(web,"document.querySelector('#secret').value"));
    }
    @Test public void nativeLargeMp4ThroughLocal2InBackgroundSurvivesInputResetAndNoReplay()throws Exception{
        path="native-local2-"+job+".mp4";long size=34L*1024*1024;
        try(RandomAccessFile f=new RandomAccessFile(new WorkspaceStore(app).file(path),"rw")){f.setLength(size);f.seek(size-4);f.write(new byte[]{1,2,3,4});}
        WebView web=open("example.com","<html><body><input id='media' type='file' accept='video/mp4' style='display:block;width:240px;height:80px;margin:30px'>"
            +"<output id='bytes'></output><script>window.changes=0;document.querySelector('#media').addEventListener('change',function(e){"
            +"window.changes++;var f=e.target.files[0];f.slice(f.size-4).arrayBuffer().then(function(b){document.querySelector('#bytes').textContent=Array.from(new Uint8Array(b)).join(',');});e.target.value='';});</script></body></html>");
        settings=(SettingsActivity)instrument.startActivitySync(new Intent(app,SettingsActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        JSONObject args=new JSONObject().put("id",job).put("expected_host","example.com").put("selector","#media")
            .put("files",new JSONArray().put(new JSONObject().put("workspace_path",path)));
        JSONObject selected=nativeCall("browser_upload_workspace_file",args).json();
        assertEquals(selected.toString(),"selected",selected.getString("state"));assertFalse(selected.getBoolean("server_upload_verified"));
        String bytes="";for(int i=0;i<30;i++){bytes=eval(web,"document.querySelector('#bytes').textContent");if(bytes.contains("1,2,3,4"))break;Thread.sleep(100);}
        assertEquals("\"1,2,3,4\"",bytes);assertEquals("0",eval(web,"document.querySelector('#media').files.length"));
        assertTrue(nativeCall("browser_upload_workspace_file",args).json().getBoolean("replayed"));
        assertEquals("1",eval(web,"window.changes"));
        assertEquals("selected",nativeCall("files_browser_upload_status",new JSONObject().put("id",job)).json().getString("state"));
        assertFalse(nativeCall("browser_upload_workspace_file",new JSONObject(args.toString()).put("selector","#other")).ok);
    }
    @Test public void grokBackgroundPngUsesBoundedJsImportWithVerifiedReceipt()throws Exception{
        path="dalton-test-"+job+".png";
        long size=280000L;
        try(RandomAccessFile file=new RandomAccessFile(new WorkspaceStore(app).file(path),"rw")){
            file.setLength(size);
            file.seek(0);file.write(new byte[]{(byte)137,80,78,71,13,10,26,10});
        }
        WebView web=open("grok.com","<html><body><input id='media' type='file' accept='image/png'>"
            +"<output id='received'></output><script>document.getElementById('media').addEventListener('change',function(){"
            +"var f=this.files[0];document.getElementById('received').textContent=f.name+':'+f.size;this.value='';});</script></body></html>");
        settings=(SettingsActivity)instrument.startActivitySync(new Intent(app,SettingsActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        JSONObject args=new JSONObject().put("id",job).put("expected_host","grok.com").put("selector","#media")
            .put("files",new JSONArray().put(new JSONObject().put("workspace_path",path)));
        JSONObject receipt=browserCall("upload_file",args).json();
        assertEquals("selected",receipt.getString("state"));
        assertFalse(receipt.getBoolean("server_upload_verified"));
        assertEquals(JSONObject.quote(path+":"+size),eval(web,"document.getElementById('received').textContent"));
        assertEquals("selected",browserCall("upload_status",new JSONObject().put("id",job)).json().getString("state"));
    }
    @Test public void destroyedActivityRetainsExactTabsFormAndJsStateThenReattaches()throws Exception{
        WebView original=open("example.com","<html><body><input id='draft' value='keep'><input type='file' id='media'><script>window.sessionMarker='original-dom';</script></body></html>");
        eval(original,"document.querySelector('#draft').value='unsaved';var dt=new DataTransfer();dt.items.add(new File(['abc'],'retained.txt'));document.querySelector('#media').files=dt.files;true");
        finishBrowser();browser=null;
        JSONObject status=call("browser_status",new JSONObject()).json();assertTrue(status.getBoolean("retained"));assertFalse(status.getBoolean("visible"));
        assertTrue(browserCall("verify_form",new JSONObject().put("expected_host","example.com")
            .put("fields",new JSONArray().put(field("#draft","text","unsaved")))).ok);
        assertEquals("\"original-dom\"",eval(original,"window.sessionMarker"));
        assertEquals("1",eval(original,"document.querySelector('#media').files.length"));
        browser=(MainActivity)instrument.startActivitySync(new Intent(app,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TASK));
        assertSame(original,web());assertEquals("\"unsaved\"",eval(web(),"document.querySelector('#draft').value"));
        assertEquals("\"original-dom\"",eval(web(),"window.sessionMarker"));
    }
    @Test public void formValidationPreventsPartialWritesAndRejectsReactReset()throws Exception{
        WebView web=open("example.com","<html><body><input id='first' value='old'><input id='reset' oninput=\"this.value=''\"></body></html>");
        Result bad=browserCall("fill_form",new JSONObject().put("expected_host","example.com").put("fields",new JSONArray()
            .put(field("#first","text","new")).put(field("#missing","text","value"))));
        assertFalse(bad.ok);assertEquals("\"old\"",eval(web,"document.querySelector('#first').value"));
        assertFalse(browserCall("fill_form",new JSONObject().put("expected_host","example.com").put("fields",new JSONArray().put(field("#reset","text","refused")))).ok);
    }
    @Test public void scheduledPublicationPreflightAndFinalReceiptUseExistingJournalExactlyOnce()throws Exception{
        WebView web=open("studio.youtube.com","<html><body><span id='account'>CHK fixture</span><input id='title' value='Fixture short'>"
            +"<button id='publish' onclick=\"window.clicks=(window.clicks||0)+1;document.querySelector('#receipt').textContent='Fixture publication scheduled';\">Schedule</button><p id='receipt'></p></body></html>");
        java.text.SimpleDateFormat iso=new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss",java.util.Locale.US);iso.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
        nativeCall("publication_prepare",new JSONObject().put("id",job).put("platform","youtube").put("destination_url","https://studio.youtube.com/fixture")
            .put("account","CHK fixture").put("title","Fixture short").put("schedule_at",iso.format(new java.util.Date(System.currentTimeMillis()+86400000))+"+00:00")).json();
        JSONObject args=new JSONObject().put("id",job).put("expected_host","studio.youtube.com").put("mode","schedule")
            .put("selector","#publish").put("account_selector","#account").put("expected_text","Fixture publication scheduled")
            .put("fields",new JSONArray().put(field("#title","text","wrong title")));
        assertFalse(browserCall("publication_submit",args).ok);assertEquals("false",eval(web,"!!window.clicks"));
        args.put("fields",new JSONArray().put(field("#title","text","Fixture short")));
        assertEquals("schedule_browser_confirmed",browserCall("publication_submit",args).json().getString("status"));
        assertFalse(browserCall("publication_submit",args).ok);assertEquals("1",eval(web,"window.clicks"));
    }
    @Test public void sameUrlReloadCannotConfirmThePreviousDocument()throws Exception{
        WebView web=open("example.com","<html><body>Previous document still in renderer</body></html>");
        CountDownLatch done=new CountDownLatch(1);Result result=new Result();
        java.lang.reflect.Method verify=MainActivity.class.getDeclaredMethod("verifyNavigation",WebView.class,String.class,long.class,int.class,AgentClient.ResultCallback.class);
        verify.setAccessible(true);
        instrument.runOnMainSync(()->{
            long before=BrowserWebState.documentVersion(web);String url=web.getUrl();
            // Chromium signals page-start before replacing the old DOM, including
            // a reload with exactly the same location and readyState=complete.
            BrowserWebState.remember(web,url);
            try{verify.invoke(browser,web,url,before,1000,(AgentClient.ResultCallback)(ok,text)->{
                result.ok=ok;result.text=text;done.countDown();
            });}catch(Exception e){throw new RuntimeException(e);}
        });
        assertTrue(done.await(5,TimeUnit.SECONDS));assertFalse(result.text,result.ok);
        assertTrue(result.text,result.text.contains("Chargement non confirmé"));
    }
    @Test public void legacyDesktopDownloadUsesNativeHandlerAndRejectsNonWebSchemes()throws Exception{
        open("example.com","<html><body>Download fixture</body></html>");
        Result result=browserCall("download_file",new JSONObject().put("expected_host","example.com").put("url","file:///not-a-web-download.mp4"));
        assertFalse(result.ok);assertTrue(result.text,result.text.contains("HTTPS"));
    }
    @Test public void httpDocumentsUseTheSameMcpNavigationAndReadbackPath()throws Exception{
        WebView web=open("example.com","<html><body>Initial HTTPS fixture</body></html>");
        WebFixture.load(instrument,web,"http://example.com/fixture","<html><body>HTTP fixture successfully loaded</body></html>","!!document.body");
        Result navigation=call("browser_open_url",new JSONObject().put("url","http://example.com/fixture"));
        assertTrue(navigation.text,navigation.ok);
        assertTrue(call("browser_read_page",new JSONObject()).json().getString("text").contains("HTTP fixture successfully loaded"));
    }
    @Test public void stableTabIdSelectionSucceedsDespiteAnEarlierHttpWarning()throws Exception{
        WebView web=open("example.com","<html><body>Functional document</body></html>");
        JSONArray tabs=new JSONArray(call("browser_tabs",new JSONObject().put("operation","list")).text);
        String id="";for(int i=0;i<tabs.length();i++)if(tabs.getJSONObject(i).getBoolean("active"))id=tabs.getJSONObject(i).getString("id");
        assertTrue(id.startsWith("tab-"));
        java.lang.reflect.Method error=MainActivity.class.getDeclaredMethod("pageError",WebView.class,String.class);error.setAccessible(true);
        instrument.runOnMainSync(()->{try{error.invoke(browser,web,"Page inaccessible · HTTP 503");}catch(Exception e){throw new RuntimeException(e);}});
        JSONObject selected=call("browser_tabs",new JSONObject().put("operation","switch").put("id",id)).json();
        assertTrue(selected.getBoolean("selected"));assertTrue(selected.getString("network_warning").contains("503"));
        assertTrue(call("browser_read_page",new JSONObject()).json().getString("text").contains("Functional document"));
    }
    @Test public void unmeasuredTabCanBeInspectedWithoutClaimingRealPixels()throws Exception{
        WebView web=open("example.com","<html><body><button>Ready</button></body></html>");
        instrument.runOnMainSync(()->web.layout(0,0,0,0));
        JSONObject info=nativeCall("desktop",new JSONObject().put("tool","vision").put("target","web").put("capture",false)).json();
        assertTrue(info.getInt("width")>0);assertTrue(info.getInt("height")>0);
        assertTrue(info.getString("text").contains("Ready"));assertFalse(info.has("jpeg_base64"));
    }
    @Test public void uncertainClickCanBeConfirmedLaterWithoutRepeatingIt()throws Exception{
        WebView web=open("example.com","<html><body><button id='send' onclick='window.clicks=(window.clicks||0)+1'>Envoyer</button><p id='done'></p></body></html>");
        JSONObject args=new JSONObject().put("expected_host","example.com").put("selector","label:Envoyer")
            .put("expected_text","Generation ready").put("receipt_id",job).put("timeout_ms",800);
        Result first=browserCall("click_when_enabled",args);
        assertFalse(first.ok);assertEquals("1",eval(web,"window.clicks"));
        assertFalse(browserCall("click_when_enabled",args).ok);
        assertEquals("1",eval(web,"window.clicks"));
        eval(web,"history.pushState({},'', '/confirmed');document.querySelector('#done').textContent='Generation ready'");
        assertTrue(browserCall("click_when_enabled",args).ok);
        assertEquals("1",eval(web,"window.clicks"));
        app.getSharedPreferences("chk-click-once-v1",0).edit().remove(job).commit();
    }
    @Test public void buttonWaitDoesNotConsumePostClickVerificationTime()throws Exception{
        WebView web=open("example.com","<html><body><button id='send' disabled onclick=\"window.clicks=(window.clicks||0)+1;setTimeout(function(){document.querySelector('#done').textContent='Finished'},1000)\">Envoyer</button><p id='done'></p></body></html>");
        eval(web,"setTimeout(function(){document.querySelector('#send').disabled=false},900)");
        JSONObject args=new JSONObject().put("expected_host","example.com").put("selector","#send")
            .put("expected_text","Finished").put("receipt_id",job).put("timeout_ms",1500);
        Result result=browserCall("click_when_enabled",args);
        assertTrue(result.text,result.ok);assertEquals("1",eval(web,"window.clicks"));
        app.getSharedPreferences("chk-click-once-v1",0).edit().remove(job).commit();
    }
    @Test public void ownerStopDestroysRetainedBrowserAndPreventsFurtherCommands()throws Exception{
        WebView page=open("example.com","<html><body>retained owner session</body></html>");
        finishBrowser();browser=null;
        instrument.runOnMainSync(()->AgentClient.get(app).setAutonomous(false));instrument.waitForIdleSync();
        assertFalse(call("browser_status",new JSONObject()).json().getBoolean("browser_available"));
        instrument.runOnMainSync(()->assertFalse(BrowserWebState.alive(page)));
        assertFalse(call("browser_read_page",new JSONObject()).ok);
    }
    private void finishBrowser()throws Exception{
        MainActivity closing=browser;instrument.runOnMainSync(closing::finish);
        boolean destroyed=false;
        for(int i=0;i<60;i++){
            java.util.concurrent.atomic.AtomicBoolean done=new java.util.concurrent.atomic.AtomicBoolean();
            instrument.runOnMainSync(()->done.set(closing.isDestroyed()));
            if(done.get()){destroyed=true;break;}Thread.sleep(100);
        }
        assertTrue("Activity destruction did not complete",destroyed);instrument.waitForIdleSync();
    }
    private static JSONObject field(String selector,String kind,Object value)throws Exception{
        return new JSONObject().put("selector",selector).put("kind",kind).put("value",value);
    }
    @Test public void declaredWebKeyboardIsRoutedDirectlyWithHostAndContextGuards()throws Exception{
        WebView page=open("example.com","<body><input aria-label='Titre' value='ancien'></body>");
        JSONObject state=nativeCall("keyboard",new JSONObject().put("target","web").put("operation","inspect")).json();
        JSONObject field=state.getJSONArray("controls").getJSONObject(0);
        JSONObject request=new JSONObject().put("target","web").put("operation","replace").put("expected_context",state.getString("context")).put("expected_host","example.com").put("selector",field.getString("selector")).put("text","Brume");
        assertTrue(nativeCall("keyboard",request).ok);assertEquals("\"Brume\"",eval(page,"document.querySelector('input').value"));
        request.put("expected_host","wrong.example").put("text","interdit");assertFalse(nativeCall("keyboard",request).ok);assertEquals("\"Brume\"",eval(page,"document.querySelector('input').value"));
    }


    @Test public void richLyricsReadbackNormalizesLineEndingsWithoutChangingContent()throws Exception{
        WebView page=open("example.com","<html><body><div id='lyrics' contenteditable='true'><div>ligne 1</div><div>ligne 2</div></div></body></html>");
        JSONArray fields=new JSONArray().put(field("#lyrics","text","ligne 1\r\nligne 2"));
        JSONObject proof=browserCall("verify_form",new JSONObject()
            .put("expected_host","example.com").put("fields",fields)).json();
        assertTrue(proof.toString(),proof.getBoolean("verified"));
        assertTrue(proof.getJSONArray("fields").getJSONObject(0).getBoolean("matches"));
    }
    @Test public void delayedClickPostconditionIsObservedWithoutSecondClick()throws Exception{
        WebView page=open("example.com","<html><body><button id='once' onclick=\"window.calls=(window.calls||0)+1;setTimeout(function(){document.getElementById('status').textContent='Ready'},1200)\">Start</button><p id='status'></p></body></html>");
        JSONObject args=new JSONObject().put("expected_host","example.com").put("selector","#once")
            .put("expected_text","Ready").put("timeout_ms",800).put("receipt_id",job);
        JSONObject proof=browserCall("click_verified",args).json();
        assertEquals("completed",proof.getString("state"));
        assertTrue(proof.getBoolean("outcome_confirmed"));
        assertEquals("1",eval(page,"window.calls"));
        app.getSharedPreferences("chk-click-once-v1",0).edit().remove(job).commit();
    }

    private Result checked(WebView page,String selector)throws Exception{
        Result result=new Result();
        CountDownLatch done=new CountDownLatch(1);
        JSONObject request=new JSONObject().put("selector",selector).put("checked",true);
        instrument.runOnMainSync(()->BrowserFormAction.run(page,()->page,"check",request,(ok,text)->{
            result.ok=ok;result.text=text;done.countDown();
        }));
        assertTrue("check timeout",done.await(10,TimeUnit.SECONDS));
        return result;
    }

    @Test public void reactiveCheckboxUsesReadbackAndNeverReplaysTheClick()throws Exception{
        WebView page=open("example.com","<html><body>"
            +"<input type='checkbox' id='refused' onclick='window.n=(window.n||0)+1;return false'>"
            +"<button id='later' role='checkbox' aria-checked='false' onclick=\"window.m=(window.m||0)+1;setTimeout(()=>this.setAttribute('aria-checked','true'),100)\">Programmer</button>"
            +"</body></html>");
        assertFalse(checked(page,"#refused").ok);
        assertEquals("1",eval(page,"window.n"));
        assertTrue(checked(page,"#later").ok);
        assertTrue(checked(page,"#later").ok);
        assertEquals("1",eval(page,"window.m"));
    }

    @Test public void ignoreHiddenProgressAndStopOnCoveredButton()throws Exception{
        WebView page=open("example.com","<html><body><button id='go'>Programmer</button>"
            +"<div style='visibility:hidden' class='spinner'>Chargement</div>"
            +"<div role='progressbar' style='position:absolute;top:20000px'>72 %</div>"
            +"<div id='cover' style='position:fixed;left:0;top:0;width:100%;height:100%;z-index:99;opacity:0'></div></body></html>");
        JSONObject status=new JSONObject(new JSONArray("["+eval(page,BrowserScripts.pageStatus())+"]").getString(0));
        assertEquals(0,status.getInt("busy_indicators"));
        assertFalse(status.getBoolean("dom_blocked_suspected"));
        assertEquals("\"WAIT\"",eval(page,BrowserScripts.clickState("'#go'")));
        eval(page,"document.querySelector('#cover').remove();true");
        assertEquals("\"READY\"",eval(page,BrowserScripts.clickState("'#go'")));
    }
}
