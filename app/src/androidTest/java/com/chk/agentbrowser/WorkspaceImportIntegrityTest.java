package com.chk.agentbrowser;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.UUID;

import static org.junit.Assert.*;

/** Exercise the real Android provider, storage link and collision handling. */
@RunWith(AndroidJUnit4.class)
public final class WorkspaceImportIntegrityTest {
    @Test public void contentUriPublicationAndFailureIsolation()throws Exception{
        WorkspaceStore store=new WorkspaceStore(InstrumentationRegistry.getInstrumentation().getTargetContext());
        String folder="integrity-"+UUID.randomUUID();
        store.mkdir(folder);
        String original=folder+"/source.txt",first=folder+"/copy.txt",second=folder+"/copy (1).txt";
        File dir=store.file(folder);
        try{
            store.writeText(original,"alpha",false);
            WorkspaceStore.ImportSource source=store.document(store.uri(original));
            assertEquals(5,source.size);
            assertEquals("source.txt",source.name);
            WorkspaceStore.ImportSource copy=new WorkspaceStore.ImportSource(source.uri,"copy.txt",source.size);
            assertEquals(first,store.importSelected(copy,folder,WorkspaceImportCheck.SILENT));
            String sha=WorkspaceTransfer.hash(store.file(first));
            assertEquals(sha,WorkspaceTransfer.hash(store.file(original)));
            assertNull(store.importSelected(copy,folder,WorkspaceImportCheck.SILENT));
            assertFalse(store.file(second).exists());
            store.writeText(original,"bravo",true);
            assertEquals(second,store.importSelected(copy,folder,WorkspaceImportCheck.SILENT));
            assertEquals(sha,WorkspaceTransfer.hash(store.file(first)));
            assertNotEquals(sha,WorkspaceTransfer.hash(store.file(second)));
            try{store.importUri(source.uri,first);fail("Overwrote an existing destination");}
            catch(IOException expected){assertEquals(sha,WorkspaceTransfer.hash(store.file(first)));}
            try{store.importUri(source.uri,folder+"/broken.aab");fail("Invalid AAB accepted");}
            catch(IOException expected){assertFalse(store.file(folder+"/broken.aab").exists());}
            WorkspaceStore.ImportSource cancelled=new WorkspaceStore.ImportSource(source.uri,"cancelled.txt",5);
            try{
                store.importSelected(cancelled,folder,(phase,done,size)->{if(done>0)throw new InterruptedIOException();});
                fail("Cancelled import published");
            }catch(InterruptedIOException expected){assertFalse(store.file(folder+"/cancelled.txt").exists());}
            assertEquals(3,dir.listFiles().length);
        }finally{
            File[] files=dir.listFiles();
            if(files!=null)for(File f:files)f.delete();
            dir.delete();
        }
    }
}
