package com.chk.agentbrowser;

import android.content.Context;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.io.IOException;
import java.util.UUID;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public final class WorkspaceAuditTest {
    private JSONObject await(Context app, JSONObject request) throws Exception {
        request.put("operation","status");
        for (int i = 0; i < 250; i++) {
            JSONObject result = WorkspaceAudit.command(app, request);
            if (!result.getString("state").matches("scanning|hashing")) return result;
            Thread.sleep(20);
        }
        throw new AssertionError("Analyse inachevée");
    }

    @Test public void paginationAndDuplicateContentLeaveSourcesIntact() throws Exception {
        Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
        WorkspaceStore store = new WorkspaceStore(app);
        String folder = "audit-" + UUID.randomUUID();
        store.mkdir(folder);
        JSONObject request = new JSONObject().put("operation","start").put("folder",folder)
            .put("id",folder).put("limit",1).put("min_bytes",0);
        try {
            store.mkdir(folder+"/vide");
            store.writeText(folder+"/a.txt","abcd",false);
            store.writeText(folder+"/b.txt","efgh",false);
            store.writeText(folder+"/c.txt","abcd",false);
            WorkspaceAudit.command(app, request);
            JSONObject result = await(app,request);
            assertTrue(result.getBoolean("complete"));
            assertEquals(12L, result.getLong("bytes"));
            assertEquals(4L, result.getLong("duplicate_bytes"));
            assertEquals(1, result.getInt("total"));
            assertEquals(folder+"/a.txt",result.getJSONArray("items").getJSONObject(0).getString("same_as"));
            assertEquals(folder+"/c.txt",result.getJSONArray("items").getJSONObject(0).getString("path"));
            assertEquals(1,WorkspaceAudit.command(app,request.put("view","empty")).getInt("total"));
            assertEquals(1,WorkspaceAudit.command(app,request.put("view","large")).getInt("next_offset"));
            assertEquals(-1,WorkspaceAudit.command(app,request.put("offset",2)).getInt("next_offset"));
            assertEquals("abcd",store.readText(folder+"/c.txt",0).getString("text"));
        } finally {
            for (String item : new String[]{"/a.txt","/b.txt","/c.txt","/vide",""}) store.file(folder+item).delete();
        }
    }

    @Test public void invalidScopeAndCancellationAreSafe() throws Exception {
        Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
        WorkspaceStore store = new WorkspaceStore(app);
        String folder = "audit-" + UUID.randomUUID();
        JSONObject request = new JSONObject().put("operation","start").put("folder","../")
            .put("id",folder);
        try { WorkspaceAudit.command(app,request); fail("Dossier interdit accepté."); }
        catch (IOException expected) { }
        store.mkdir(folder);
        try {
            WorkspaceAudit.command(app,request.put("folder",folder));
            WorkspaceAudit.command(app,request.put("operation","cancel"));
            String state = await(app,request).getString("state");
            assertTrue("cancelled".equals(state) || "completed".equals(state));
            assertTrue(store.file(folder).isDirectory());
        } finally { store.file(folder).delete(); }
    }
}
