package com.chk.agentbrowser;

import android.content.Context;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.io.*;
import java.util.Arrays;
import java.util.UUID;
import java.util.zip.ZipFile;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public final class WorkspaceRelayFilesTest {
    private static final AgentClient.ResultCallback LIVE=(ok,result)->{};
    private Context app(){return InstrumentationRegistry.getInstrumentation().getTargetContext();}
    private JSONObject archive(JSONArray paths,String destination,AgentClient.ResultCallback callback)throws Exception{
        return WorkspaceRelayFiles.run(app(),"files_archive",new JSONObject().put("paths",paths)
                .put("destination",destination),callback);
    }
    @Test public void archiveRoundTripPreservesParentsAndRefusesOverwrite()throws Exception{
        WorkspaceStore store=new WorkspaceStore(app());
        String folder="relay-"+UUID.randomUUID();
        store.mkdir(folder);
        try{
            store.mkdir(folder+"/a");store.mkdir(folder+"/b");
            String first=folder+"/a/notes.txt",second=folder+"/b/notes.txt",destination=folder+"/test.zip";
            store.writeText(first,"A",false);store.writeText(second,"BB",false);
            assertTrue(new File(store.file(folder+"/b"),".trash").mkdir());
            JSONArray paths=new JSONArray().put(first).put(folder+"/b");
            JSONObject result=archive(paths,destination,LIVE);
            assertEquals(3,result.getInt("entries"));assertEquals(3,result.getLong("uncompressed_bytes"));
            assertEquals(1,result.getInt("skipped_hidden_entries"));
            File zip=store.file(destination);
            try(ZipFile z=new ZipFile(zip)){
                assertEquals(1,z.getEntry(first).getSize());assertEquals(2,z.getEntry(second).getSize());
            }
            try{archive(paths,destination,LIVE);fail("Overwriting must fail");}catch(IOException expected){}
            assertEquals(result.getString("sha256"),WorkspaceTransfer.hash(zip));
            for(JSONArray bad:new JSONArray[]{new JSONArray(),new JSONArray().put(first).put(first),
                    new JSONArray().put(folder+"/a").put(first),new JSONArray().put("../test")}) {
                try{archive(bad,folder+"/bad.zip",LIVE);fail("Invalid archive accepted");}catch(IOException expected){}
            }
            try{archive(paths,folder+"/b/recursive.zip",LIVE);fail("Recursive ZIP accepted");}catch(IOException expected){}
            try{
                archive(paths,folder+"/bad.zip",new AgentClient.ResultCallback(){
                    public void finish(boolean ok,String result){}
                    public boolean isActive(){return false;}
                });
                fail("Cancelled ZIP accepted");
            }catch(InterruptedIOException expected){}
            assertFalse(store.file(folder+"/bad.zip").exists());
        }finally{WorkspaceArchive.remove(store.file(folder));}
    }
    @Test public void missingFileStillReportsStudioAndNoteReferencesPrivately()throws Exception{
        WorkspaceStore store=new WorkspaceStore(app());
        String id=UUID.randomUUID().toString(),path="relay-"+id+".mp4",secret="private-"+id;
        File projects=new File(app().getFilesDir(),"studio_projects");
        assertTrue(projects.isDirectory()||projects.mkdir());
        File file=new File(projects,id+".json");
        JSONObject note=store.saveNote("",secret,"mention "+path+" "+secret,"",false,0);
        try{
            JSONObject project=new JSONObject().put("project_id",id).put("name",secret)
                .put("clips",new JSONArray().put(new JSONObject().put("path",path)));
            StudioAutomation.write(file,project);
            JSONObject result=WorkspaceRelayFiles.run(app(),"files_references",new JSONObject().put("path",path),LIVE);
            assertFalse(result.getBoolean("exists"));
            assertTrue(result.getInt("count")>=2);
            assertTrue(result.getJSONArray("references").toString().contains(note.getString("id")));
            assertTrue(result.getJSONArray("references").toString().contains(id));
            assertFalse(result.toString().contains(secret));
        }finally{
            file.delete();
            store.deleteNote(note.getString("id"),true,note.getInt("revision"));
        }
    }
    @Test public void studioChecksEncodedSizeBeforeSaving()throws Exception{
        char[] chars=new char[130000];Arrays.fill(chars,'é');
        JSONObject p=new JSONObject().put("test",new String(chars));
        try{StudioProjectLibrary.projectBytes(p);fail("Oversized UTF-8 project accepted");}
        catch(IOException expected){}
        assertTrue(StudioProjectLibrary.projectBytes(StudioProjectLibrary.blank()).length>0);
    }
}
