package com.chk.agentbrowser;

import android.content.Context;
import android.os.PowerManager;
import android.os.SystemClock;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** CHK workspace only. No Activity, screen capture, audio output or external app is required. */
final class BackgroundFilePreview {
    private static final ThreadPoolExecutor WORKER = new ThreadPoolExecutor(0, 1, 30, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(2), r -> new Thread(r, "CHK-file-preview"));
    private static final String OPTIONS = "#chk-preview?";

    private BackgroundFilePreview() {}

    static void run(Context app, String action, JSONObject input, AgentClient.ResultCallback cb) {
        WorkspaceCommands.UI.post(() -> {
            if (!cb.isActive()) return;
            try {
                JSONObject args = new JSONObject(input.toString());
                boolean foreground = NativeKeyboard.foreground();
                PowerManager power = (PowerManager) app.getSystemService(Context.POWER_SERVICE);
                boolean interactive = power.isInteractive();
                boolean open = action.equals("files_open");
                if (open && !args.optBoolean("background", false) && foreground && interactive) {
                    WorkspaceCommands.IO.execute(() -> {
                        try {
                            String path = args.getString("path");
                            FileFormats.detect(app, path);
                            WorkspaceCommands.UI.post(() -> {
                                if (!cb.isActive()) return;
                                if (NativeKeyboard.foreground() && power.isInteractive())
                                    FileOpenRequests.open(app, path, cb);
                                else run(app, action, args, cb);
                            });
                        } catch (Exception e) { fail(cb, e); }
                    });
                    return;
                }
                boolean inspect = action.equals("files_inspect") || open && !AgentClient.get(app).isPreviewAllowed();
                if (!inspect) requireSharing(app);
                long started = SystemClock.elapsedRealtime();
                WORKER.execute(() -> {
                    if (!cb.isActive()) return;
                    try {
                        if (!inspect) requireSharing(app);
                        boolean awake = power.isInteractive();
                        boolean idle = power.isDeviceIdleMode();
                        JSONObject result = read(app, action, args, inspect, cb);
                        if (!cb.isActive()) return;
                        WorkspaceCommands.UI.post(() -> {
                            if (!cb.isActive()) return;
                            try {
                                if (!inspect) requireSharing(app);
                                JSONObject observed = new JSONObject().put("interactive_at_start", awake).put("interactive_at_end", power.isInteractive())
                                        .put("device_idle_at_start", idle).put("chk_foreground_at_request", foreground)
                                        .put("chk_foreground_at_end", NativeKeyboard.foreground())
                                        .put("elapsed_ms", SystemClock.elapsedRealtime() - started)
                                        .put("observed_at", System.currentTimeMillis());
                                Iterator<String> keys = result.keys();
                                while (keys.hasNext()) {
                                    String key = keys.next();
                                    observed.put(key, result.get(key));
                                }
                                cb.finish(true, observed.toString());
                            } catch (Exception e) { fail(cb, e); }
                        });
                    } catch (OutOfMemoryError | LinkageError error) {
                        fail(cb, new IOException("Ressources insuffisantes ou décodeur Android indisponible."));
                    } catch (Exception e) { fail(cb, e); }
                });
            } catch (RejectedExecutionException full) {
                fail(cb, new IOException("File d’aperçus occupée. Réessayer après le rendu en cours."));
            } catch (Exception e) { fail(cb, e); }
        });
    }

    private static void requireSharing(Context app) throws IOException {
        if (!AgentClient.get(app).isPreviewAllowed())
            throw new IOException("Partage des aperçus désactivé. Inspection disponible via files_inspect.");
    }

    private static void fail(AgentClient.ResultCallback cb, Exception e) {
        WorkspaceCommands.UI.post(() -> {
            if (cb.isActive()) cb.finish(false, e.getMessage() == null ? "Inspection impossible." : e.getMessage());
        });
    }

    // Some deployed MCP schemas accept only a path. Existing literal filenames always win.
    private static boolean options(WorkspaceStore store, JSONObject args) throws Exception {
        String path = args.getString("path");
        int split = path.lastIndexOf(OPTIONS);
        if (split < 0) return false;
        try { if (store.file(path).exists()) return false; }
        catch (IOException ignored) { /* Validate the real file through WorkspacePaths below. */ }
        String suffix = path.substring(split + OPTIONS.length());
        if (suffix.isEmpty() || suffix.length() > 320) throw new IOException("Options d’aperçu invalides.");
        Set<String> seen = new HashSet<>();
        for (String item : suffix.split("&", -1)) {
            String[] pair = item.split("=", -1);
            if (pair.length != 2 || !seen.add(pair[0]) || args.has(pair[0]))
                throw new IOException("Option d’aperçu invalide ou dupliquée.");
            String key = pair[0], value = pair[1];
            switch (key) {
                case "test_animation":
                    if (!value.equals("true") && !value.equals("false")) throw new IOException("Booléen attendu.");
                    args.put(key, Boolean.parseBoolean(value));
                    break;
                case "page": case "width": case "height": case "animation_index":
                    args.put(key, Integer.parseInt(value));
                    break;
                case "yaw": case "pitch": case "zoom": case "time_s":
                    if (!value.matches("-?[0-9]{1,10}(\\.[0-9]{1,8})?")) throw new IOException("Nombre attendu.");
                    args.put(key, Double.parseDouble(value));
                    break;
                default: throw new IOException("Option d’aperçu non reconnue.");
            }
        }
        args.put("path", path.substring(0, split));
        return true;
    }

    private static JSONObject read(Context app, String action, JSONObject args, boolean inspect,
                                   AgentClient.ResultCallback cb) throws Exception {
        WorkspaceStore store = new WorkspaceStore(app);
        boolean legacy = action.equals("files_preview");
        boolean encoded = legacy && options(store, args);
        String path = args.getString("path");
        File file = store.file(path);
        if (!file.isFile()) throw new IOException("Fichier CHK absent.");
        long size = file.length(), modified = file.lastModified();
        if (args.has("expected_size") && size != args.getLong("expected_size"))
            throw new IOException("Taille différente de celle attendue.");
        String expected = args.optString("expected_sha256", "");
        if (args.has("expected_sha256") && !expected.matches("[0-9a-fA-F]{64}"))
            throw new IOException("Empreinte SHA-256 invalide.");
        boolean hash = !expected.isEmpty() || args.optBoolean("compute_sha256", inspect);
        String digest = hash ? WorkspaceTransfer.hash(file) : "";
        if (!expected.isEmpty() && !expected.equalsIgnoreCase(digest))
            throw new IOException("Empreinte SHA-256 différente de celle attendue.");
        if (!cb.isActive()) throw new IOException("Demande expirée.");
        JSONObject info = FileFormats.detect(app, path);
        if (legacy && !encoded && "pdf".equals(info.optString("format")) && args.has("page")) {
            int index = args.getInt("page");
            if (index < 0 || index == Integer.MAX_VALUE) throw new IOException("Page invalide.");
            args.put("page", index + 1);
        }
        args.put("mode", inspect ? "inspect" : "preview");
        JSONObject detail;
        if ("glb".equals(info.optString("format"))) {
            if (inspect) {
                try (GlbDocument doc = GlbDocument.readLocal(file)) {
                    detail = info.put("source", "glb_structure").put("compatibility", "structure_only")
                            .put("content_verified", doc.size == size).put("render_verified", false);
                }
            } else {
                detail = GlbOffscreen.render(app, file, args).put("content_verified", true)
                        .put("compatibility", "filament_loaded").put("format", "glb").put("kind", "model");
                if (!detail.optBoolean("render_verified")) detail.remove("jpeg_base64");
            }
        } else {
            detail = FilePreviewEngine.render(app, file, args);
        }
        if (!file.isFile() || file.length() != size || file.lastModified() != modified || !store.file(path).equals(file))
            throw new IOException("Fichier modifié pendant le contrôle. Recommencer.");
        boolean verified = !inspect && detail.optBoolean("render_verified") && detail.has("jpeg_base64");
        if (legacy && !verified)
            throw new IOException(detail.optString("render_error", detail.optString("diagnostic", "Rendu non confirmé. Utiliser files_inspect.")));
        // A task journal contains observations only. Never persist preview bytes in it.
        if (inspect || args.optBoolean("metadata_only", false) || action.equals("files_open"))
            detail.remove("jpeg_base64");
        JSONObject result = new JSONObject().put("opened", true).put("visible", false).put("offscreen", true)
                .put("render_verified", verified).put("content_verified", detail.optBoolean("content_verified"))
                .put("source", detail.getString("source")).put("compatibility", detail.optString("compatibility"))
                .put("format", info.optString("format")).put("size_bytes", size).put("updated", modified)
                .put("integrity_verified", !expected.isEmpty()).put("path", path);
        if (hash) result.put("sha256", digest);
        for (String key : new String[]{"animation_verified","animation_tested","animation_changed_pixels","model_pixels"})
            if (detail.has(key)) result.put(key, detail.get(key));
        Iterator<String> keys = detail.keys();
        while (keys.hasNext()) {
            String key = keys.next();
            if (!result.has(key)) result.put(key, detail.get(key));
        }
        if (legacy && !encoded && "pdf".equals(info.optString("format")))
            result.put("page", args.optInt("page", 1) - 1);
        return result;
    }
}
