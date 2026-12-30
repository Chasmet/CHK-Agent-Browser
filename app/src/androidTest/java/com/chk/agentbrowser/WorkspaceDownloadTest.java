package com.chk.agentbrowser;

import android.content.Context;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.UUID;
import static org.junit.Assert.*;

/** Offline fixtures. No request leaves the emulator and no user file is touched. */
@RunWith(AndroidJUnit4.class)
public final class WorkspaceDownloadTest {
    @Test public void rejectsLocalAndNonHttpsLinksBeforeDownload() throws Exception {
        for (String invalid : new String[]{"http://example.org/a", "file:///tmp/b", "https://127.0.0.1/a",
                "https://192.168.10.11/a", "https://localhost/a", "https://login:password@example.org/a"}) {
            try { WorkspaceDownload.validateSource(invalid); fail("Lien accepté"); }
            catch (IOException expected) { assertNotNull(expected.getMessage()); }
        }
    }

    @Test public void verifiesThirteenMiBAndRecoversPublishedRename() throws Exception {
        Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
        String id = "test-" + UUID.randomUUID(), path = id + ".bin";
        File target = new WorkspaceStore(app).file(path);
        File source = new File(app.getCacheDir(), path);
        File journal = DownloadJournal.file(app, id);
        try {
            byte[] block = new byte[65536];
            java.util.Arrays.fill(block, (byte) 7);
            try (FileOutputStream stream = new FileOutputStream(source)) {
                for (int i = 0; i < 13 * 16; i++) stream.write(block);
            }
            String sha = WorkspaceTransfer.hash(source);
            JSONObject request = new JSONObject().put("id", id).put("state", "verifying")
                .put("workspace_path", path).put("direct_workspace", true).put("expected_size", source.length())
                .put("expected_sha256", sha);
            WorkspaceDownload.preflight(app.getCacheDir(), target, source.length());
            JSONObject receipt = WorkspaceDownload.publish(app, journal, new JSONObject(request.toString()), source);
            assertTrue(receipt.getBoolean("expected_hash_checked"));
            assertTrue(receipt.getBoolean("completed"));
            assertEquals(sha, WorkspaceTransfer.hash(target));
            assertEquals(13L * 1024 * 1024, target.length());
            assertFalse(new File(journal.getPath() + ".part").exists());
            long stamp = target.lastModified();
            assertTrue(WorkspaceDownload.publish(app, journal, request.put("staged_sha256", sha), source).getBoolean("verified"));
            assertEquals(stamp, target.lastModified());
            assertTrue(source.isFile());
        } finally { target.delete(); source.delete(); journal.delete(); }
    }

    @Test public void badFormatWrongHashAndOccupiedPathNeverOverwrite() throws Exception {
        Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
        String id = "test-" + UUID.randomUUID(), path = id + ".bin";
        File target = new WorkspaceStore(app).file(path);
        File source = new File(app.getCacheDir(), path);
        File journal = DownloadJournal.file(app, id);
        try {
            try (FileOutputStream stream = new FileOutputStream(source)) {
                stream.write("<html>Error</html>".getBytes("UTF-8"));
            }
            for (String ext : new String[]{"pdf", "glb", "mp4", "zip", "apk"}) {
                try { WorkspaceDownload.checkFormat(source, id + "." + ext); fail("Format accepté"); }
                catch (IOException expected) { /* malformed input */ }
            }
            JSONObject request = new JSONObject().put("id", id).put("state", "verifying")
                .put("workspace_path", path).put("direct_workspace", true)
                .put("expected_sha256", "incorrect");
            try { WorkspaceDownload.publish(app, journal, request, source); fail("Empreinte acceptée"); }
            catch (IOException expected) { assertTrue(expected.getMessage().contains("SHA-256")); }
            assertFalse(target.exists());
            assertFalse(new File(journal.getPath() + ".part").exists());
            try (FileOutputStream original = new FileOutputStream(target)) { original.write(1); }
            String previous = WorkspaceTransfer.hash(target);
            try { WorkspaceDownload.publish(app, journal, request, source); fail("Fichier remplacé"); }
            catch (IOException expected) { assertTrue(expected.getMessage().contains("occupée")); }
            assertEquals(previous, WorkspaceTransfer.hash(target));
        } finally { target.delete(); source.delete(); journal.delete(); }
    }
}
