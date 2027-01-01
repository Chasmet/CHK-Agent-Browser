package com.chk.agentbrowser;

import android.content.Context;
import android.graphics.Bitmap;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileOutputStream;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.Assert.*;

/** Recreate the durable state left by a process death, then exercise the real encoder. */
@androidx.annotation.OptIn(markerClass=androidx.media3.common.util.UnstableApi.class)
@RunWith(AndroidJUnit4.class)
public final class VideoEditorResumeIntegrationTest {
    private final VideoEditorEngine engine=VideoEditorEngine.get();
    private Context app;
    private File source,output,marker,partial;
    private JSONObject project;

    private String invoke(String action,JSONObject args,boolean expected)throws Exception{
        CountDownLatch done=new CountDownLatch(1);
        AtomicBoolean ok=new AtomicBoolean();
        AtomicReference<String> result=new AtomicReference<>();
        engine.command(app,action,args,(success,text)->{ok.set(success);result.set(text);done.countDown();});
        assertTrue(action,done.await(30,TimeUnit.SECONDS));
        assertEquals(action+" "+result.get(),expected,ok.get());
        return result.get();
    }
    private void image(int color)throws Exception{
        Bitmap bmp=Bitmap.createBitmap(160,120,Bitmap.Config.ARGB_8888);
        bmp.eraseColor(color);
        try(FileOutputStream file=new FileOutputStream(source)){
            assertTrue(bmp.compress(Bitmap.CompressFormat.PNG,100,file));
        }finally{bmp.recycle();}
    }
    @Before public void setup()throws Exception{
        if(android.os.Build.VERSION.SDK_INT>=29)
            InstrumentationRegistry.getInstrumentation().runOnMainSync(()->android.graphics.HardwareRenderer.setDrawingEnabled(true));
        app=InstrumentationRegistry.getInstrumentation().getTargetContext();
        WorkspaceStore store=new WorkspaceStore(app);
        String stem="resume-"+UUID.randomUUID();
        source=store.file(stem+".png");output=store.file(stem+".mp4");marker=VideoEditorEngine.pendingFile(app);
        image(0xff91b7e0);
        JSONObject p=new JSONObject().put("name","Test reprise").put("output",output.getName()).put("aspect_ratio","4:3")
            .put("resolution",480).put("fps",24).put("mute_original",true)
            .put("clips",new JSONArray().put(new JSONObject().put("path",source.getName()).put("duration_ms",1000)))
            .put("audio",new JSONArray());
        invoke("video_editor_project_import",new JSONObject().put("project",p),true);
        project=engine.load(app);
        JSONObject checkpoint=VideoEditorEngine.checkpoint(project,StudioAutomation.fingerprints(app,project),output);
        StudioAutomation.write(marker,checkpoint);
        partial=new File(output.getParentFile(),".render-"+checkpoint.getString("render_id")+".mp4");
        try(FileOutputStream file=new FileOutputStream(partial)){file.write(1);}
    }
    @After public void cleanup()throws Exception{
        invoke("video_editor_cancel",new JSONObject(),true);
        new android.util.AtomicFile(marker).delete();
        invoke("video_editor_project_new",new JSONObject(),true);
        source.delete();output.delete();partial.delete();
    }
    @Test public void resumeRestartsFromZeroAndPublishesOnlyOnce()throws Exception{
        assertFalse(engine.verifyOutput(app).getBoolean("valid"));
        JSONObject started=new JSONObject(invoke("video_editor_resume",new JSONObject().put("replace",false),true));
        assertEquals("running",started.getString("state"));
        assertEquals("restart_from_zero",started.getString("resume_mode"));
        assertEquals(0,started.getInt("restart_from_ms"));
        assertFalse(partial.exists());
        invoke("video_editor_resume",new JSONObject(),false);
        for(int i=0;i<240;i++){
            JSONObject status=engine.status();
            if("completed".equals(status.optString("state")))break;
            assertEquals(status.toString(),"running",status.getString("state"));
            Thread.sleep(250);
        }
        assertEquals("completed",engine.status().getString("state"));
        assertFalse(marker.exists());
        JSONObject verified=engine.verifyOutput(app);
        assertEquals(output.getName(),verified.getString("output"));
        assertTrue(verified.toString(),verified.getBoolean("valid"));
        String hash=WorkspaceTransfer.hash(output);
        invoke("video_editor_resume",new JSONObject(),false);
        assertEquals(hash,WorkspaceTransfer.hash(output));
    }
    @Test public void existingOutputIsNeverReplaced()throws Exception{
        try(FileOutputStream file=new FileOutputStream(output)){file.write(71);}
        String before=WorkspaceTransfer.hash(output);
        invoke("video_editor_resume",new JSONObject(),false);
        invoke("video_editor_resume",new JSONObject().put("replace",true),false);
        assertEquals(before,WorkspaceTransfer.hash(output));assertTrue(partial.exists());
    }
    @Test public void changedInputAtSamePathRefused()throws Exception{
        image(0xffd0b095);
        assertTrue(invoke("video_editor_resume",new JSONObject(),false).contains("sources_hash"));
        assertTrue(partial.exists());assertFalse(output.exists());
    }
    @Test public void changedRevisionRefused()throws Exception{
        invoke("video_editor_project_save",new JSONObject().put("project",project)
            .put("expected_revision",project.getInt("revision")),true);
        assertTrue(invoke("video_editor_resume",new JSONObject(),false).contains("revision"));
        assertTrue(partial.exists());assertFalse(output.exists());
    }
    @Test public void projectLimitCountsUtf8Bytes()throws Exception{
        char[] chars=new char[120000];java.util.Arrays.fill(chars,'é');
        project.put("padding",new String(chars));
        assertTrue(project.toString().length()<240000);
        try{engine.validate(app,project);fail("Over 240000 UTF-8 bytes must be refused");}
        catch(IllegalArgumentException ex){assertTrue(ex.getMessage().contains("UTF-8"));}
    }
}
