package com.chk.agentbrowser;
import android.content.Context;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.UUID;

@RunWith(AndroidJUnit4.class)
public final class WorkspaceTrashTest {
    private Context app(){return InstrumentationRegistry.getInstrumentation().getTargetContext();}
    private JSONObject row(JSONArray rows,String id)throws Exception{
        for(int i=0;i<rows.length();i++){JSONObject r=rows.getJSONObject(i);if(id.equals(r.optString("id")))return r;}
        return null;
    }
    @Test public void purgeOnlyTrashAndPreserveActiveFiles()throws Exception{
        WorkspaceStore s=new WorkspaceStore(app());
        String prefix="trash-test-"+UUID.randomUUID();
        s.mkdir(prefix);s.writeText(prefix+"/keep.txt","à conserver",false);
        s.mkdir(prefix+"/removed");s.writeText(prefix+"/removed/a.txt","fichier",false);
        s.mkdir(prefix+"/removed/nested");s.writeText(prefix+"/removed/nested/b.txt","autre",false);
        // A symlink in a trashed folder must never cause deletion of its live target.
        android.system.Os.symlink(s.file(prefix+"/keep.txt").getAbsolutePath(),s.file(prefix+"/removed").getAbsolutePath()+"/link");
        String id=s.trash(prefix+"/removed");
        try{
            JSONObject listed=row(s.trashEntries(),id);
            assertNotNull(listed);assertTrue(listed.getBoolean("directory"));assertTrue(listed.getLong("size")>0);assertTrue(listed.getBoolean("present"));
            try{s.purgeTrash("../"+id);fail("Traversal accepted");}catch(java.io.IOException expected){}
            s.purgeTrash(id);
            assertNull(row(s.trashEntries(),id));assertFalse(s.file(prefix+"/removed").exists());assertTrue(s.file(prefix+"/keep.txt").isFile());
            try{s.restore(id);fail("Purged item restored");}catch(java.io.IOException expected){}
        }finally{
            if(row(s.trashEntries(),id)!=null)s.purgeTrash(id);
            if(s.file(prefix).exists())s.purgeTrash(s.trash(prefix));
        }
    }
    @Test public void completeInventoryBeyondHundredAndRestore()throws Exception{
        WorkspaceStore s=new WorkspaceStore(app());String prefix="trash-count-"+UUID.randomUUID();
        s.mkdir(prefix);ArrayList<String> ids=new ArrayList<>();
        try{
            for(int i=0;i<105;i++){String path=prefix+"/item-"+i+".txt";s.writeText(path,"x",false);ids.add(s.trash(path));}
            JSONArray rows=s.trashEntries();HashSet<String> found=new HashSet<>();
            for(int i=0;i<rows.length();i++)found.add(rows.getJSONObject(i).getString("id"));
            assertTrue(found.containsAll(ids));
            String first=ids.remove(0);s.restore(first);assertTrue(s.file(prefix+"/item-0.txt").isFile());assertNull(row(s.trashEntries(),first));
        }finally{
            for(String id:ids)try{s.purgeTrash(id);}catch(Exception ignored){}
            if(s.file(prefix).exists())s.purgeTrash(s.trash(prefix));
        }
    }
    @Test public void staleNoteDeletionCannotRemoveRestoredNote()throws Exception{
        WorkspaceStore s=new WorkspaceStore(app());String title="Corbeille test "+UUID.randomUUID();
        JSONObject note=s.saveNote("",title,"contenu","",false,0);String id=note.getString("id");
        try{
            try{s.purgeDeletedNote(id,note.getInt("revision"));fail("Active note purged");}catch(java.io.IOException expected){}
            s.deleteNote(id,true,note.getInt("revision"));JSONObject deleted=s.note(id);
            assertNotNull(row(s.deletedNoteEntries(),id));
            s.deleteNote(id,false,deleted.getInt("revision"));
            try{s.purgeDeletedNote(id,deleted.getInt("revision"));fail("Restored note purged");}catch(java.io.IOException expected){}
            assertFalse(s.note(id).getBoolean("deleted"));
        }finally{
            JSONObject current=s.note(id);if(!current.getBoolean("deleted")){s.deleteNote(id,true,current.getInt("revision"));current=s.note(id);}
            s.purgeDeletedNote(id,current.getInt("revision"));
        }
    }
}
