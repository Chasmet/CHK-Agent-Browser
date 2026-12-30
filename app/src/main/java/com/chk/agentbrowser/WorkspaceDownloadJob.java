package com.chk.agentbrowser;

import android.app.DownloadManager;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.PersistableBundle;
import android.os.SystemClock;
import org.json.JSONObject;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * DownloadManager owns the network transfer. After its completion broadcast, let
 * Android keep the process awake just for the journalled, local verification and
 * publish step, even if CHK had already exited. No Activity or screen wake lock.
 */
public final class WorkspaceDownloadJob extends JobService {
    private static final String NATIVE_ID = "download_id";
    private static final long MAX_RUN_MS = 8 * 60_000L;
    private final ScheduledExecutorService checks = Executors.newSingleThreadScheduledExecutor();
    // Only the main thread touches this map. Separate jobs can share one service.
    private final Map<Integer, Monitor> running = new HashMap<>();

    /** Called off the main thread, inside UpdateReceiver's goAsync() lifetime. */
    static void onDownloadComplete(Context app, long nativeId) {
        if (nativeId <= 0) return;
        try {
            // The receiver is exported. Do not trust an Intent-supplied path, URL
            // or status. DownloadManager limits the query to our own requests.
            DownloadManager manager = (DownloadManager) app.getSystemService(DOWNLOAD_SERVICE);
            if (manager == null) return;
            try (Cursor rows = manager.query(new DownloadManager.Query().setFilterById(nativeId))) {
                if (rows == null || !rows.moveToFirst()) return;
                int status = rows.getInt(rows.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS));
                if (status != DownloadManager.STATUS_SUCCESSFUL && status != DownloadManager.STATUS_FAILED) return;
                String local = rows.getString(rows.getColumnIndexOrThrow(DownloadManager.COLUMN_LOCAL_URI));
                if (local != null && "file".equals(Uri.parse(local).getScheme())
                        && !WorkspaceDownload.temporaryName(Uri.parse(local).getLastPathSegment())) return;
            }
            if (schedule(app, nativeId)) return;
        } catch (RuntimeException ignored) {
            // No scheduler quota or provider unavailable. Keep the existing
            // process-local recovery path independent of the update installer.
        }
        BrowserDownloads.recover(app);
    }

    private static synchronized boolean schedule(Context app, long nativeId) {
        JobScheduler scheduler = (JobScheduler) app.getSystemService(JOB_SCHEDULER_SERVICE);
        if (scheduler == null) return false;
        int jobId = 0x40000000 | ((int) nativeId & 0x3fffffff);
        ComponentName service = new ComponentName(app, WorkspaceDownloadJob.class);
        // Resubmitting the same id would interrupt an already running job.
        for (JobInfo job : scheduler.getAllPendingJobs()) {
            if (job.getId() == jobId)
                return service.equals(job.getService()) && job.getExtras().getLong(NATIVE_ID) == nativeId;
        }
        PersistableBundle extras = new PersistableBundle();
        extras.putLong(NATIVE_ID, nativeId);
        JobInfo job = new JobInfo.Builder(jobId, service).setExtras(extras)
                .setPersisted(true).setOverrideDeadline(0).build();
        return scheduler.schedule(job) == JobScheduler.RESULT_SUCCESS;
    }

    static boolean active(JSONObject row, long nativeId) {
        return nativeId > 0 && row != null && row.optLong(NATIVE_ID, -1) == nativeId
                && row.optBoolean("direct_workspace")
                && WorkspaceDownload.temporaryName(row.optString("filename"))
                && !DownloadJournal.terminal(row.optString("state"));
    }

    @Override public boolean onStartJob(JobParameters params) {
        long nativeId = params.getExtras().getLong(NATIVE_ID, -1);
        if (nativeId <= 0) return false;
        Monitor monitor = new Monitor(params, nativeId);
        Monitor previous = running.put(params.getJobId(), monitor);
        if (previous != null) previous.stop();
        monitor.task = checks.scheduleWithFixedDelay(monitor, 0, 1, TimeUnit.SECONDS);
        return true;
    }

    @Override public boolean onStopJob(JobParameters params) {
        Monitor current = running.remove(params.getJobId());
        if (current == null) return false;
        current.stop();
        // Android may preempt verification. Re-read the same ledger on retry.
        // Never cancel the user's download or re-enqueue the network request.
        return true;
    }

    @Override public void onDestroy() {
        for (Monitor monitor : running.values()) monitor.stop();
        running.clear();
        checks.shutdown();
        super.onDestroy();
    }

    private final class Monitor implements Runnable {
        final JobParameters params;
        final long nativeId;
        final long deadline = SystemClock.elapsedRealtime() + MAX_RUN_MS;
        volatile boolean stopped;
        ScheduledFuture<?> task;
        String id;

        Monitor(JobParameters params, long nativeId) {
            this.params = params;
            this.nativeId = nativeId;
        }

        void stop() {
            stopped = true;
            task.cancel(false);
        }

        @Override public void run() {
            if (stopped) return;
            Context app = getApplicationContext();
            if (id == null) {
                DownloadJournal.recover(app);
                for (JSONObject row : DownloadJournal.snapshot()) {
                    if (active(row, nativeId)) {
                        id = row.optString("id");
                        // The normal watcher owns all writes. Its WATCHING and
                        // VERIFYING guards also cover concurrent UI and MCP access.
                        if (!stopped) BrowserDownloads.watch(app, id);
                        break;
                    }
                }
            }
            boolean pending = id != null && active(DownloadJournal.snapshot(id), nativeId);
            if (pending && SystemClock.elapsedRealtime() < deadline) return;
            WorkspaceCommands.UI.post(() -> {
                if (stopped || running.get(params.getJobId()) != this) return;
                running.remove(params.getJobId());
                stop();
                jobFinished(params, pending);
            });
        }
    }
}
