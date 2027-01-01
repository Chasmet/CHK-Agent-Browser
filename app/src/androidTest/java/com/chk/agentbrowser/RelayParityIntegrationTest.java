package com.chk.agentbrowser;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import android.content.Context;
import android.content.ContextWrapper;
import java.io.File;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;
import java.util.List;
import java.util.HashSet;

@RunWith(AndroidJUnit4.class)
public final class RelayParityIntegrationTest {
    @Test public void taskListAndPauseRespectCheckpoints()throws Exception{
        Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();
        File root=new File(app.getCacheDir(),"tasks-test-"+java.util.UUID.randomUUID());
        Context sandbox=new ContextWrapper(app){@Override public File getFilesDir(){return root;}};
        File folder=new File(root,"agent_desktop/tasks");
        try{
            JSONObject list=new JSONObject().put("operation","list");
            assertEquals(0,AgentTasks.command(sandbox,list).getInt("total"));
            JSONArray steps=new JSONArray().put(new JSONObject().put("id","first").put("state","done")
                .put("result","private-result")).put(new JSONObject().put("id","write").put("state","effect_running")
                .put("action","files_write_text").put("args",new JSONObject().put("text","private-argument")));
            JSONObject task=new JSONObject().put("state","running").put("steps",steps).put("auto_resume",true);
            for(int i=0;i<21;i++){
                String id="test-"+i;
                AgentFiles.save(AgentFiles.journal(sandbox,"tasks",id),task.put("id",id));
            }
            AgentFiles.save(AgentFiles.journal(sandbox,"tasks","hidden"),task.put("id","hidden").put("transport","local3"));
            AgentFiles.save(AgentFiles.journal(sandbox,"tasks","bad"),new JSONObject());
            JSONObject page=AgentTasks.command(sandbox,list);
            assertEquals(21,page.getInt("total"));assertEquals(1,page.getInt("unreadable"));
            assertEquals(20,page.getJSONArray("tasks").length());assertEquals(20,page.getInt("next_offset"));
            assertEquals(1,page.getJSONArray("tasks").getJSONObject(0).getInt("completed"));
            assertFalse(page.toString().contains("hidden"));assertFalse(page.toString().contains("private-"));
            JSONObject last=AgentTasks.command(sandbox,new JSONObject().put("operation","status").put("id","all").put("offset",20));
            assertEquals(1,last.getJSONArray("tasks").length());assertEquals(-1,last.getInt("next_offset"));
            File journal=AgentFiles.journal(sandbox,"tasks","test-0");
            assertEquals("running",AgentFiles.read(journal).getString("state"));
            JSONObject pause=new JSONObject().put("operation","pause").put("id","test-0");
            JSONObject paused=AgentTasks.command(sandbox,pause);
            assertEquals("paused",paused.getString("state"));assertFalse(paused.getBoolean("pause_pending"));
            assertTrue(AgentFiles.read(journal).getBoolean("user_paused"));
            assertEquals("done",paused.getJSONArray("steps").getJSONObject(0).getString("state"));
            assertEquals("uncertain",paused.getJSONArray("steps").getJSONObject(1).getString("state"));
            assertFalse(AgentTasks.recoverState(AgentFiles.read(journal)));
            AgentTasks.command(sandbox,pause.put("operation","cancel"));
            assertEquals("cancelled",AgentTasks.command(sandbox,pause.put("operation","pause")).getString("state"));
        }finally{
            File[] files=folder.listFiles();
            if(files!=null)for(File file:files)file.delete();
            folder.delete();folder.getParentFile().delete();root.delete();
        }
    }

    @Test public void relayCatalogAndDispatchAgree()throws Exception{
        JSONObject catalog=WorkspaceCapabilities.catalog(new JSONObject());
        JSONArray names=catalog.getJSONArray("action_names");
        HashSet<String> unique=new HashSet<>();
        for(int i=0;i<names.length();i++)assertTrue(names.getString(i),unique.add(names.getString(i)));
        assertEquals(catalog.getInt("total"),unique.size());
        for(String action:new String[]{"publication_prepare",
                "publication_status",
                "publication_list",
                "publication_cancel",
                "publication_submit",
                "video_editor_project_read",
                "video_editor_project_save",
                "video_editor_project_list",
                "video_editor_project_new",
                "video_editor_project_open",
                "video_editor_project_duplicate",
                "video_editor_project_rename",
                "video_editor_project_trash",
                "video_editor_project_restore",
                "video_editor_status",
                "video_editor_export",
                "video_editor_resume",
                "video_editor_verify_output",
                "video_editor_cancel",
                "video_editor_offline_audit",
                "cut_submit",
                "cut_status",
                "cut_cancel",
                "cut_resume",
                "cut_schedule",
                "cut_planning",
                "files_references",
                "files_archive",
                "workspace_capabilities",
                "workspace_status",
                "files_list",
                "files_mkdir",
                "files_write_text",
                "files_read_text",
                "files_read_bytes",
                "files_move",
                "files_trash",
                "files_trash_list",
                "files_restore",
                "files_import",
                "files_downloads",
                "files_render",
                "files_inspect",
                "files_import_download",
                "files_preview",
                "notes_list",
                "notes_read",
                "notes_save",
                "notes_trash",
                "notes_restore",
                "notes_export",
                "video_editor_preset_alpha_omega",
                "media_info",
                "media_frame",
                "media_codecs",
                "files_catalog",
                "files_copy",
                "document_read",
                "document_page",
                "media_transcribe",
                "media_model_status"}){
            assertTrue(action,unique.contains(action));
            // Publication submission needs a live checked browser and must not go to storage.
            if(action.equals("publication_submit"))assertFalse(WorkspaceCommands.handles(action));
            else assertTrue(action,WorkspaceCommands.handles(action));
        }
        assertFalse(WorkspaceCommands.handles("cut_unknown"));
        assertTrue(catalog.getJSONArray("actions").length()<=8);
    }

    @Test public void cutLimitsAreCheckedBeforeExport()throws Exception{
        List<long[]> slices=CutStudioAutomation.intervals(new JSONObject(),61000,30);
        assertEquals(3,slices.size());assertArrayEquals(new long[]{60000,61000},slices.get(2));
        JSONObject args=new JSONObject().put("segments",new JSONArray().put(new JSONObject().put("start_ms",150).put("end_ms",875)));
        assertArrayEquals(new long[]{150,875},CutStudioAutomation.intervals(args,1000,0).get(0));
        try{CutStudioAutomation.intervals(args,800,0);fail("Segment plus long que la source");}
        catch(IllegalArgumentException expected){}
        try{CutStudioAutomation.intervals(args.put("seconds",5),1000,5);fail("Découpe ambiguë");}
        catch(IllegalArgumentException expected){}
    }

    @Test public void panelChangeDoesNotImplyActionSuccess()throws Exception{
        JSONObject before=new JSONObject().put("expected_context","same").put("expected_revision","closed");
        JSONObject after=new JSONObject().put("context","same").put("revision","expanded");
        JSONObject out=new JSONObject().put("outcome_confirmed",false);
        AgentPointer.describeChange(out,before,after);
        assertTrue(out.getBoolean("screen_changed"));assertTrue(out.getBoolean("revision_changed"));
        assertFalse(out.getBoolean("context_changed"));assertFalse(out.getBoolean("outcome_confirmed"));
        AgentPointer.describeChange(out,before,after.put("revision","closed"));
        assertFalse(out.getBoolean("screen_changed"));
    }
}
