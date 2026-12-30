package com.chk.agentbrowser;

import android.app.DownloadManager;
import android.content.Context;
import android.os.SystemClock;
import org.json.JSONObject;

import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.URL;
import java.util.Locale;
import java.util.zip.ZipFile;

/** Transient files stay out of the selected workspace until their content is verified. */
final class WorkspaceDownload {
    private WorkspaceDownload() {}

    static void validateSource(String url) throws Exception {
        if (!BrowserPolicy.publicUrl(url) || !"https".equalsIgnoreCase(new URL(url).getProtocol()))
            throw new IOException("Un lien HTTPS public est requis.");
        String host = new URL(url).getHost();
        for (InetAddress ip : InetAddress.getAllByName(host)) {
            if (ip.isAnyLocalAddress() || ip.isLoopbackAddress() || ip.isLinkLocalAddress()
                    || ip.isSiteLocalAddress() || ip.isMulticastAddress()
                    || (ip.getAddress().length == 16 && (ip.getAddress()[0] & 0xfe) == 0xfc))
                throw new IOException("Adresse privée ou locale refusée.");
        }
    }

    static void preflight(File downloads, File target, long size) throws Exception {
        if (target.exists() || !target.getParentFile().isDirectory())
            throw new IOException("Destination existante ou dossier absent.");
        // Android Downloads and the workspace often share one storage pool.
        if (size >= 0) TransferLimits.checkSize(size);
        TransferLimits.requireSpace(downloads, 2 * Math.max(0, size));
        TransferLimits.requireSpace(target, Math.max(0, size));
    }

    static JSONObject status(Context app, String id) throws Exception {
        DownloadJournal.recover(app);
        JSONObject row = DownloadJournal.snapshot(id);
        if (row == null || !row.optBoolean("direct_workspace"))
            throw new IOException("Identifiant de téléchargement Fichiers inconnu.");
        if ("completed".equals(row.optString("state"))) return BrowserDownloads.status(app, id);
        // Keep status calls responsive during multi-GB disk copies and hashing.
        if (!DownloadJournal.terminal(row.optString("state")) && row.has("download_id"))
            BrowserDownloads.watch(app, id);
        return new JSONObject(row.toString());
    }

    static void updateRate(JSONObject state) throws Exception {
        long received = state.optLong("bytes_received", 0);
        long total = state.optLong("bytes_total", -1);
        long now = SystemClock.elapsedRealtime();
        JSONObject previous = DownloadJournal.snapshot(state.getString("id"));
        long elapsed = previous == null ? 0 : now - previous.optLong("sample_ms", now);
        long delta = previous == null ? 0 : received - previous.optLong("bytes_received", 0);
        long rate = elapsed >= 250 && elapsed <= 15000 && delta > 0
            && "running".equals(state.optString("phase")) ? 1000L * delta / elapsed : 0;
        state.put("sample_ms", now).put("bytes_per_second", rate)
            .put("percent", TransferMeter.percent(received, total))
            .put("eta_seconds", TransferMeter.remaining(received, total, rate));
    }

    static JSONObject publish(Context app, File journal, JSONObject row, File source) throws Exception {
        String path = row.getString("workspace_path");
        WorkspaceStore store = new WorkspaceStore(app);
        File target = store.file(path);
        String expected = row.optString("expected_sha256");
        long size = source.length(), stamp = source.lastModified();
        long expectedSize = row.optLong("expected_size", -1);
        if (expectedSize > 0 && size != expectedSize)
            throw new IOException("Taille finale différente de celle demandée.");
        row.put("bytes_total", size).put("bytes_received", size).put("percent", 100)
            .put("bytes_per_second", 0).put("eta_seconds", -1);
        // Only a private working copy may be discarded after process death. The
        // Android download stays available until the final journal save.
        File part = new File(journal.getParentFile(), journal.getName() + ".part");
        try {
            if (part.exists() && !part.delete()) throw new IOException("Copie temporaire inaccessible.");
            String sha;
            if (target.exists()) {
                // A restart after a successful rename may leave the ledger one step behind.
                sha = row.optString("staged_sha256");
                if (sha.isEmpty() || !target.isFile() || target.length() != size
                        || !sha.equals(WorkspaceTransfer.hash(target)))
                    throw new IOException("Destination occupée. Aucun écrasement.");
            } else {
                if (!target.getParentFile().isDirectory()) throw new IOException("Dossier de destination absent.");
                byte[] digest;
                try (FileInputStream in = new FileInputStream(source)) {
                    digest = WorkspaceImportCheck.copy(in, part, target.getName(), size, new Progress(row));
                }
                checkFormat(part, target.getName());
                StringBuilder hex = new StringBuilder(64);
                for (byte b : digest) hex.append(String.format(Locale.ROOT, "%02x", b & 255));
                sha = hex.toString();
                if (!expected.isEmpty() && !expected.equals(sha))
                    throw new IOException("Empreinte SHA-256 différente. Aucun import.");
                if (size != source.length() || stamp != source.lastModified() || !target.equals(store.file(path)))
                    throw new IOException("Fichier ou destination modifiés pendant le contrôle.");
                DownloadJournal.save(journal, row.put("staged_sha256", sha));
                WorkspaceImportCheck.publish(part, target);
            }
            row.remove("phase"); row.remove("staged_sha256");
            row.remove("check_phase"); row.remove("check_percent");
            row.put("state", "completed").put("verified", true).put("completed", true)
                .put("size", size).put("sha256", sha).put("expected_hash_checked", !expected.isEmpty())
                .put("path", path).put("file_updated", target.lastModified())
                .put("completed_at", System.currentTimeMillis());
            DownloadJournal.save(journal, row);
            return new JSONObject(DownloadJournal.snapshot(row.getString("id")).toString());
        } finally {
            if (part.isFile()) part.delete();
        }
    }

    static boolean temporaryName(String name) {
        return name != null && name.matches("chk-import-[a-f0-9-]{36}[.]part");
    }

    /** Delete only the transient, uniquely named Android job CHK itself created. */
    static void cleanup(Context app, JSONObject row) {
        if (!row.optBoolean("direct_workspace") || !temporaryName(row.optString("filename")))
            return;
        try {
            DownloadManager manager = (DownloadManager) app.getSystemService(Context.DOWNLOAD_SERVICE);
            if (manager != null) manager.remove(row.getLong("download_id"));
        } catch (Exception ignored) { /* a published workspace result is already durable */ }
    }

    static void checkFormat(File file, String name) throws Exception {
        String ext = name.toLowerCase(Locale.ROOT);
        if (ext.endsWith(".zip") || ext.endsWith(".apk")) {
            try (ZipFile zip = new ZipFile(file)) {
                if (ext.endsWith(".apk") && zip.getEntry("AndroidManifest.xml") == null)
                    throw new IOException("AndroidManifest.xml absent de l’APK.");
            }
            return;
        }
        if (!ext.endsWith(".glb") && !ext.endsWith(".pdf") && !ext.endsWith(".mp4")) return;
        try (DataInputStream in = new DataInputStream(new FileInputStream(file))) {
            int header = in.readInt();
            if (ext.endsWith(".pdf") && (header != 0x25504446 || in.read() != '-'))
                throw new IOException("En-tête PDF invalide.");
            if (ext.endsWith(".mp4") && in.readInt() != 0x66747970)
                throw new IOException("En-tête MP4 invalide.");
            if (ext.endsWith(".glb") && (header != 0x676c5446 || Integer.reverseBytes(in.readInt()) != 2
                    || (Integer.reverseBytes(in.readInt()) & 0xffffffffL) != file.length()))
                throw new IOException("En-tête GLB 2.0 ou longueur invalide.");
        }
    }

    private static final class Progress implements WorkspaceImportCheck.Progress {
        private final JSONObject row;
        private long next;
        Progress(JSONObject row) { this.row = row; }
        public void update(String phase, long count, long total) {
            long now = SystemClock.elapsedRealtime();
            if (count > 0 && count != total && now < next) return;
            next = now + 500;
            try {
                row.put("check_phase", phase).put("check_percent", TransferMeter.percent(count, total));
                DownloadJournal.publish(row);
            } catch (Exception ignored) { /* a display update must not interrupt verification */ }
        }
    }
}
