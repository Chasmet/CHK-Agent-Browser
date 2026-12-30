package com.chk.agentbrowser;

import android.content.Context;
import android.system.Os;
import android.system.OsConstants;
import android.system.StructStat;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Read-only, bounded workspace inventory. The latest job lives only in this process. */
final class WorkspaceAudit {
    private static final int LIMIT = 10000;
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor();
    private static Job current;
    private WorkspaceAudit() {}

    static synchronized JSONObject command(Context app, JSONObject args) throws Exception {
        String id = args.getString("id"), op = args.optString("operation", "status");
        if (!id.matches("[A-Za-z0-9_-]{1,80}")) throw new IOException("Identifiant d’analyse invalide.");
        int offset = args.optInt("offset", 0), limit = args.optInt("limit", 20);
        String view = args.optString("view", "duplicates");
        if (offset < 0 || limit < 1 || limit > 25) throw new IOException("Pagination invalide (1 à 25 résultats).");
        if (!view.equals("duplicates") && !view.equals("large") && !view.equals("folders") && !view.equals("empty"))
            throw new IOException("Vue attendue parmi duplicates, large, folders ou empty.");
        if ("start".equals(op)) {
            String folder = args.optString("folder", "");
            long min = args.optLong("min_bytes", 10L * 1024 * 1024);
            boolean check = args.optBoolean("duplicates", true);
            if (min < 0) throw new IOException("Seuil de taille négatif.");
            if (current != null && id.equals(current.id)) {
                if (!current.requested.equals(folder) || current.min != min || current.check != check)
                    throw new IOException("Identifiant déjà utilisé avec d’autres paramètres.");
            } else {
                if (current != null && current.running()) throw new IOException("Une analyse est déjà en cours.");
                File root = new File(app.getFilesDir().getCanonicalFile(), "workspace");
                File dir = WorkspacePaths.resolve(root, folder, true);
                if (!root.equals(root.getCanonicalFile()) || !dir.isDirectory())
                    throw new IOException("Dossier CHK introuvable.");
                String path = dir.equals(root) ? "" : dir.getPath().substring(root.getPath().length() + 1);
                if (!dir.equals(WorkspacePaths.resolve(root, path, true))) throw new IOException("Chemin invalide.");
                current = new Job(root, folder, path, id, min, check);
                WORKER.execute(current);
            }
        } else {
            if (current == null || !id.equals(current.id)) throw new IOException("Analyse absente ou expirée.");
            if ("cancel".equals(op)) current.cancel();
            else if (!"status".equals(op)) throw new IOException("Utiliser start, status ou cancel.");
        }
        return current.report(view, offset, limit);
    }

    private static final class Entry implements Comparable<Entry> {
        final String path;
        final Entry parent;
        long bytes, modified, device, inode;
        String sha, reference;
        Entry(String path, Entry parent) { this.path = path; this.parent = parent; }

        @Override public int compareTo(Entry other) {
            int bySize = Long.compare(other.bytes, bytes);
            return bySize != 0 ? bySize : path.compareTo(other.path);
        }

        boolean matches(StructStat st, File f) {
            return OsConstants.S_ISREG(st.st_mode) && device == st.st_dev && inode == st.st_ino
                && bytes == st.st_size && modified == f.lastModified();
        }

        JSONObject json() throws Exception {
            JSONObject row = new JSONObject().put("path", path).put("size", bytes);
            if (reference != null) row.put("same_as", reference).put("sha256", sha);
            return row;
        }
    }

    private static final class Job implements Runnable {
        final File root;
        final String id, requested, path;
        final long min;
        final boolean check;
        final List<Entry> large = new ArrayList<>(), folders = new ArrayList<>(),
            empty = new ArrayList<>(), copies = new ArrayList<>();
        volatile boolean cancelled, truncated;
        volatile String state = "scanning";
        volatile long bytes, hashTotal, hashed;
        volatile int scanned, files, skipped, directories;
        long duplicateBytes;
        String error;

        Job(File root, String requested, String path, String id, long min, boolean check) {
            this.root = root; this.requested = requested; this.path = path; this.id = id;
            this.min = min; this.check = check;
        }
        boolean running() { return "scanning".equals(state) || "hashing".equals(state); }
        synchronized void cancel() { if (running()) cancelled = true; }

        @Override public void run() {
            try {
                List<Entry> all = scan();
                if (check && !cancelled) compare(all);
                Collections.sort(folders);
                Collections.sort(large);
                Collections.sort(empty);
                Collections.sort(copies);
                synchronized (this) { state = cancelled ? "cancelled" : "completed"; }
            } catch (Exception e) {
                error = "Impossible de terminer l’analyse de ce dossier.";
                state = cancelled ? "cancelled" : "failed";
            }
        }

        private File resolve(String path) throws IOException {
            File f = new File(root, path);
            if (!f.equals(WorkspacePaths.resolve(root, path, true))) throw new IOException("Chemin modifié.");
            return f;
        }

        private List<Entry> scan() {
            List<Entry> all = new ArrayList<>();
            ArrayDeque<Entry> queue = new ArrayDeque<>();
            queue.add(new Entry(path, null));
            while (!cancelled && !queue.isEmpty()) {
                Entry dir = queue.removeFirst();
                File[] children;
                try { children = resolve(dir.path).listFiles(); }
                catch (Exception e) { skipped++; continue; }
                if (children == null) { skipped++; continue; }
                if (children.length == 0 && dir.parent != null) empty.add(dir);
                for (File child : children) {
                    if (cancelled) return all;
                    if (scanned >= LIMIT) { truncated = true; return all; }
                    scanned++;
                    if (child.getName().startsWith(".")) continue;
                    String key = (dir.path.isEmpty() ? "" : dir.path + "/") + child.getName();
                    try {
                        File f = resolve(key);
                        StructStat st = Os.lstat(f.getPath());
                        Entry e = new Entry(key, dir);
                        if (OsConstants.S_ISDIR(st.st_mode)) {
                            directories++;
                            folders.add(e);
                            queue.add(e);
                        } else if (OsConstants.S_ISREG(st.st_mode)) {
                            e.bytes = st.st_size;
                            e.modified = f.lastModified();
                            e.device = st.st_dev;
                            e.inode = st.st_ino;
                            files++;
                            bytes += e.bytes;
                            for (Entry d = dir; d != null; d = d.parent) d.bytes += e.bytes;
                            if (e.bytes >= min) large.add(e);
                            if (check && e.bytes > 0) all.add(e);
                        } else skipped++;
                    } catch (Exception e) { skipped++; }
                }
            }
            return all;
        }

        private void compare(List<Entry> all) throws Exception {
            Collections.sort(all);
            Map<Long, Integer> counts = new HashMap<>();
            for (Entry e : all) {
                Integer count = counts.get(e.bytes);
                counts.put(e.bytes, count == null ? 1 : count + 1);
            }
            for (Entry e : all) if (counts.get(e.bytes) > 1) hashTotal += e.bytes;
            state = "hashing";
            Map<String, Entry> seen = new HashMap<>();
            byte[] buffer = new byte[128 * 1024];
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            for (Entry e : all) {
                if (cancelled) return;
                if (counts.get(e.bytes) < 2) continue;
                try {
                    File f = resolve(e.path);
                    if (!e.matches(Os.lstat(f.getPath()), f)) { skipped++; continue; }
                    digest.reset();
                    long n = 0;
                    try (FileInputStream in = new FileInputStream(f)) {
                        if (!e.matches(Os.fstat(in.getFD()), f)) { skipped++; continue; }
                        while (n < e.bytes) {
                            if (cancelled) return;
                            int read = in.read(buffer, 0, (int) Math.min(buffer.length, e.bytes - n));
                            if (read <= 0) break;
                            digest.update(buffer, 0, read);
                            n += read;
                            hashed += read;
                        }
                    }
                    if (n != e.bytes || !e.matches(Os.lstat(f.getPath()), f)) { skipped++; continue; }
                    StringBuilder hex = new StringBuilder(64);
                    for (byte b : digest.digest()) hex.append(Character.forDigit((b & 255) >>> 4,16))
                        .append(Character.forDigit(b & 15,16));
                    String sha = hex.toString();
                    Entry first = seen.get(sha);
                    if (first != null) {
                        File ref = resolve(first.path);
                        if (!first.matches(Os.lstat(ref.getPath()), ref)) { skipped++; first = null; }
                    }
                    if (first == null) seen.put(sha, e);
                    else if (first.device != e.device || first.inode != e.inode) {
                        e.reference = first.path;
                        e.sha = sha;
                        copies.add(e);
                        duplicateBytes += e.bytes;
                    }
                } catch (Exception e1) { skipped++; }
            }
        }

        synchronized JSONObject report(String view, int offset, int limit) throws Exception {
            String status = state;
            boolean done = "completed".equals(status);
            JSONObject out = new JSONObject().put("id", id).put("folder", path).put("state", status)
                .put("scanned", scanned).put("skipped", skipped).put("truncated", truncated)
                .put("complete", done && !truncated && skipped == 0).put("bytes", bytes)
                .put("hash_bytes", hashed).put("hash_total_bytes", hashTotal)
                .put("progress", done ? 100 : hashTotal > 0 ? (int) (99.0 * hashed / hashTotal) : -1)
                .put("counts", new JSONObject().put("folders", directories).put("files", files)
                    .put("large", done ? large.size() : 0).put("empty", done ? empty.size() : 0)
                    .put("duplicates", done ? copies.size() : 0))
                .put("duplicate_bytes", done ? duplicateBytes : 0).put("view", view);
            if ("failed".equals(status)) out.put("error", error);
            JSONArray rows = new JSONArray();
            List<Entry> list = "duplicates".equals(view) ? copies : "large".equals(view) ? large
                : "folders".equals(view) ? folders : empty;
            int total = done ? list.size() : 0;
            if (done && offset > total) throw new IOException("Position hors de la liste.");
            int chars = 0;
            for (int i = offset; i < total && rows.length() < limit; i++) {
                JSONObject row = list.get(i).json();
                chars += row.toString().length() + 1;
                if (chars > 18000 && rows.length() > 0) break;
                rows.put(row);
            }
            int next = offset + rows.length();
            return out.put("items", rows).put("total", total).put("offset", offset)
                .put("next_offset", next < total ? next : -1);
        }
    }
}
