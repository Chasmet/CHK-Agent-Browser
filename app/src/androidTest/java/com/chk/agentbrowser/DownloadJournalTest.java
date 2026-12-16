package com.chk.agentbrowser;

import android.app.DownloadManager;
import android.content.Context;
import android.os.Environment;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.io.File;
import java.io.FileOutputStream;
import java.util.UUID;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public final class DownloadJournalTest {
    @Test public void zeroFilledAndroidSuccessIsPersistentlyRejectedBeforeImport()throws Exception{
        Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();
        String id="zero-"+UUID.randomUUID(),name=id+".bin";
        File root=app.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
        assertNotNull(root);root.mkdirs();
        File source=new File(root,name),journal=DownloadJournal.file(app,id);
        DownloadManager manager=(DownloadManager)app.getSystemService(Context.DOWNLOAD_SERVICE);
        long nativeId=-1;
        try{
            try(FileOutputStream out=new FileOutputStream(source)){out.write(new byte[131073]);}
            nativeId=manager.addCompletedDownload(name,"CHK zero fixture",false,"application/octet-stream",source.getAbsolutePath(),source.length(),false);
            JSONObject state=new JSONObject().put("id",id).put("filename",name).put("state","downloading")
                    .put("download_id",nativeId).put("fingerprint","private");
            DownloadJournal.save(journal,state);
            state.put("state","completed");
            assertEquals("downloading",DownloadJournal.snapshot(id).getString("state"));
            assertFalse(DownloadJournal.snapshot(id).has("fingerprint"));
            assertFalse(CompletedDownloads.ready(source,CompletedDownloads.unavailable(app)));
            try{BrowserDownloads.status(app,id);fail("Zero-filled transfer accepted");}
            catch(Exception e){assertTrue(e.getMessage().contains("zéros"));}
            assertEquals("failed",DownloadJournal.read(journal).getString("state"));
            assertEquals("failed",BrowserDownloads.status(app,id).getString("state"));
            assertFalse(CompletedDownloads.ready(source,CompletedDownloads.unavailable(app)));
        }finally{
            if(nativeId!=-1)manager.remove(nativeId);
            source.delete();journal.delete();
        }
    }
}
