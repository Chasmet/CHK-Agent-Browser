package com.chk.agentbrowser;

import android.app.DownloadManager;
import android.content.Context;
import android.os.Environment;
import android.os.SystemClock;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileOutputStream;
import java.util.UUID;
import static org.junit.Assert.*;

/** Uses the device's DownloadManager and JobScheduler, without a network or Activity. */
@RunWith(AndroidJUnit4.class)
public final class WorkspaceDownloadJobTest {
    @Test public void acceptsOnlyLiveWorkspaceReceiptsForTheSameDownload() throws Exception {
        JSONObject row = new JSONObject().put("filename", "chk-import-" + UUID.randomUUID() + ".part")
                .put("download_id", 41L).put("state", "downloading");
        assertFalse(WorkspaceDownloadJob.active(row, 41L));
        row.put("direct_workspace", true);
        assertFalse(WorkspaceDownloadJob.active(row, 42L));
        assertTrue(WorkspaceDownloadJob.active(row, 41L));
        assertTrue(WorkspaceDownloadJob.active(row.put("state", "verifying"), 41L));
        for (String end : new String[]{"cancelled", "completed", "unknown", "failed"})
            assertFalse(WorkspaceDownloadJob.active(row.put("state", end), 41L));
        assertFalse(WorkspaceDownloadJob.active(row.put("state", "downloading")
                .put("filename", "update.apk"), 41L));
    }

    @SuppressWarnings("deprecation")
    @Test public void nativeCompletionPublishesOnceWithoutAnOpenDialog() throws Exception {
        Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
        DownloadManager manager = (DownloadManager) app.getSystemService(Context.DOWNLOAD_SERVICE);
        File root = app.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
        assertNotNull(root);
        String id = "bg-" + UUID.randomUUID();
        String path = id + ".bin";
        File source = new File(root, "chk-import-" + UUID.randomUUID() + ".part");
        File target = new WorkspaceStore(app).file(path);
        File journal = DownloadJournal.file(app, id);
        long nativeId = -1;
        try {
            // Complete the initial scan first. The fixture has no running watch.
            DownloadJournal.recover(app);
            try (FileOutputStream stream = new FileOutputStream(source)) {
                byte[] block = new byte[65536];
                java.util.Arrays.fill(block, (byte) 42);
                for (int i = 0; i < 32; i++) stream.write(block);
            }
            String sha = WorkspaceTransfer.hash(source);
            // Mirrors Android's visible completion, without the privileged
            // DOWNLOAD_WITHOUT_NOTIFICATION permission for hidden fixtures.
            nativeId = manager.addCompletedDownload(path, "CHK fixture", false,
                    "application/octet-stream", source.getAbsolutePath(), source.length(), true);
            assertTrue(nativeId > 0);
            DownloadJournal.save(journal, new JSONObject().put("id", id).put("state", "downloading")
                    .put("direct_workspace", true).put("filename", source.getName())
                    .put("download_id", nativeId).put("workspace_path", path)
                    .put("expected_size", source.length()).put("expected_sha256", sha));
            WorkspaceDownloadJob.onDownloadComplete(app, nativeId);
            WorkspaceDownloadJob.onDownloadComplete(app, nativeId);
            long deadline = SystemClock.elapsedRealtime() + 30_000L;
            JSONObject row;
            do {
                Thread.sleep(100);
                row = DownloadJournal.snapshot(id);
            } while (!DownloadJournal.terminal(row.optString("state")) && SystemClock.elapsedRealtime() < deadline);
            assertEquals(row.toString(), "completed", row.getString("state"));
            assertTrue(row.getBoolean("expected_hash_checked"));
            assertEquals(sha, WorkspaceTransfer.hash(target));
            assertFalse(new File(journal.getPath() + ".part").exists());
            assertFalse(WorkspaceDownloadJob.active(row, nativeId));
        } finally {
            if (nativeId > 0) manager.remove(nativeId);
            source.delete();
            target.delete();
            journal.delete();
        }
    }
}
