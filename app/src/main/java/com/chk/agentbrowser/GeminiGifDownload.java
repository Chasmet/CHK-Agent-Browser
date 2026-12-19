package com.chk.agentbrowser;

import android.content.Context;
import android.os.Environment;
import android.os.SystemClock;
import android.util.Base64;
import android.webkit.WebView;
import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.Collections;
import java.util.Locale;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Only verified Gemini GIF blobs, in the same live document, after a download request. */
final class GeminiGifDownload {
    private static final String ORIGIN = "https://gemini.google.com";
    private static final int LIMIT = 24 * 1024 * 1024;
    private static final int BLOCK = 49152;
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private static final WeakHashMap<WebView, Session> TRANSFERS = new WeakHashMap<>();
    private static final WeakHashMap<WebView, Pending> PENDING = new WeakHashMap<>();
    private static String script;

    private GeminiGifDownload() {}

    static boolean page(String url) {
        try {
            java.net.URI u = new java.net.URI(url);
            return "https".equals(u.getScheme()) && "gemini.google.com".equalsIgnoreCase(u.getHost())
                && u.getRawUserInfo() == null && (u.getPort() == -1 || u.getPort() == 443);
        } catch (Exception e) { return false; }
    }

    static boolean accepts(String page, String url, String mime, String disposition) {
        if (!page(page) || url == null || !url.matches("blob:https://gemini\\.google\\.com/[0-9a-fA-F-]{36}")) return false;
        String m = mime == null ? "" : mime.toLowerCase(Locale.ROOT).split(";", 2)[0].trim();
        boolean namedGif = disposition != null && disposition.toLowerCase(Locale.ROOT).matches(".*\\.gif(?:[\"'; ]|$).*");
        return "image/gif".equals(m) || (m.isEmpty() || "application/octet-stream".equals(m)) && namedGif;
    }

    static synchronized void install(Context context, WebView web) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return;
        try {
            if (script == null) try (InputStream in = context.getAssets().open("gemini_gif_download.js");
                                     ByteArrayOutputStream b = new ByteArrayOutputStream()) {
                byte[] buf = new byte[4096]; int n;
                while ((n = in.read(buf)) != -1) b.write(buf, 0, n);
                script = b.toString("UTF-8");
            }
            WebViewCompat.addDocumentStartJavaScript(web, script, Collections.singleton(ORIGIN));
        } catch (Exception ignored) { /* Older WebViews still handle normal HTTPS downloads. */ }
    }

    private static final class Pending {
        final long document; final JSONObject args; final AgentClient.ResultCallback cb;
        Pending(WebView web, JSONObject args, AgentClient.ResultCallback cb) {
            document = BrowserWebState.documentVersion(web); this.args = args; this.cb = cb;
        }
    }

    static boolean arm(Context context, WebView web, String selector, JSONObject args, AgentClient.ResultCallback cb) {
        if (!page(web.getUrl()) || !"gemini.google.com".equalsIgnoreCase(args.optString("expected_host"))
                || !("button[aria-label=\"Download GIF\"]".equals(selector)
                     || "button[aria-label=\"Télécharger le GIF\"]".equals(selector))) return false;
        if (PENDING.containsKey(web) || TRANSFERS.containsKey(web)) {
            cb.finish(false, "Un téléchargement GIF est déjà en cours dans cet onglet."); return true;
        }
        Pending pending = new Pending(web, args, cb);
        PENDING.put(web, pending);
        web.evaluateJavascript(BrowserScripts.click(JSONObject.quote(selector)), raw -> {
            if (!"\"Clic effectué\"".equals(raw) && PENDING.get(web) == pending) {
                PENDING.remove(web); if (cb.isActive()) cb.finish(false, "Bouton de téléchargement GIF introuvable.");
            }
        });
        WorkspaceCommands.UI.postDelayed(() -> {
            if (PENDING.get(web) == pending) {
                PENDING.remove(web); if (cb.isActive()) cb.finish(false, "Aucun téléchargement GIF détecté. Vérifie le résultat dans Gemini.");
            }
        }, 30000);
        return true;
    }

    static boolean receivePending(Context ctx, WebView web, String url, String mime, String disposition, long length) {
        Pending p = PENDING.get(web);
        if (p == null) return false;
        PENDING.remove(web);
        if (!p.cb.isActive()) return true;
        if (p.document != BrowserWebState.documentVersion(web) || !accepts(web.getUrl(), url, mime, disposition)) {
            p.cb.finish(false, "Le téléchargement ne correspond pas au GIF demandé."); return true;
        }
        start(ctx, web, url, length, p.args, p.cb);
        return true;
    }

    static void start(Context context, WebView web, String url, long length, JSONObject args, AgentClient.ResultCallback cb) {
        if (!accepts(web.getUrl(), url, "image/gif", null) || length > LIMIT) {
            cb.finish(false, "GIF Gemini non pris en charge ou supérieur à 24 Mio."); return;
        }
        if (TRANSFERS.containsKey(web)) { cb.finish(false, "Un GIF est déjà en cours de téléchargement."); return; }
        Session transfer = new Session(context.getApplicationContext(), web, url, args, cb);
        TRANSFERS.put(web, transfer);
        transfer.begin();
    }

    private static final class Session {
        final Context app; final WebView web; final String url; final JSONObject args; final AgentClient.ResultCallback cb;
        final String key = UUID.randomUUID().toString();
        final long document, end = SystemClock.elapsedRealtime() + 55000;
        boolean closed; File part; long total, offset;
        Session(Context app, WebView web, String url, JSONObject args, AgentClient.ResultCallback cb) {
            this.app=app; this.web=web; this.url=url; this.args=args; this.cb=cb;
            document = BrowserWebState.documentVersion(web);
        }
        boolean current() {
            if (closed) return false;
            if (!cb.isActive() || !BrowserWebState.alive(web) || !page(web.getUrl()) ||
                    document != BrowserWebState.documentVersion(web) || SystemClock.elapsedRealtime() >= end) {
                finish(false, "Téléchargement GIF expiré ou onglet modifié."); return false;
            }
            return true;
        }
        interface Reply { void done(Object value) throws Exception; }
        void js(String op, int count, Reply reply) {
            if (!current()) return;
            web.evaluateJavascript("(function(){try{return typeof window.__chkGifExport==='function'?"
                + "window.__chkGifExport(" + JSONObject.quote(op) + "," + JSONObject.quote(key)
                + "," + JSONObject.quote(url) + "," + offset + "," + count + "):null;}catch(e){return null;}})()", raw -> {
                if (!current()) return;
                try { reply.done(new JSONArray("[" + raw + "]").get(0)); }
                catch (Exception e) { finish(false, "Le fichier GIF n’a pas pu être lu."); }
            });
        }
        void begin() {
            WorkspaceCommands.UI.postDelayed(() -> { if (!closed) finish(false, "Téléchargement GIF trop long."); }, 55000);
            js("begin", 0, v -> {
                if (!Boolean.TRUE.equals(v)) { finish(false, "Ce WebView ne peut pas lire le GIF Gemini."); return; }
                status();
            });
        }
        void status() {
            js("status", 0, v -> {
                if (!(v instanceof Number)) { finish(false, "Le GIF Gemini n’est plus disponible."); return; }
                long n = ((Number)v).longValue();
                if (n == 0) { WorkspaceCommands.UI.postDelayed(this::status, 80); return; }
                if (n < 14 || n > LIMIT) { finish(false, "Fichier GIF non valide ou trop volumineux."); return; }
                total = n;
                IO.execute(() -> {
                    File f = null;
                    try {
                        File dir = app.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
                        if (dir == null || (!dir.isDirectory() && !dir.mkdirs())) throw new Exception();
                        TransferLimits.requireSpace(dir, total);
                        f = File.createTempFile(".chk-gif-", ".part", dir);
                        final File stage = f;
                        WorkspaceCommands.UI.post(() -> {
                            if (!current()) { IO.execute(stage::delete); return; }
                            part = stage; next();
                        });
                    } catch (Exception e) {
                        if (f != null) f.delete();
                        WorkspaceCommands.UI.post(() -> finish(false, "Stockage des téléchargements indisponible."));
                    }
                });
            });
        }
        void next() {
            if (offset >= total) { verify(); return; }
            int size = (int)Math.min(BLOCK, total-offset);
            js("read", size, v -> {
                if (!Boolean.TRUE.equals(v)) { finish(false, "Lecture du GIF interrompue."); return; }
                poll(size);
            });
        }
        void poll(int size) {
            js("part", size, v -> {
                if (v == JSONObject.NULL) { WorkspaceCommands.UI.postDelayed(() -> poll(size), 18); return; }
                if (!(v instanceof String) || ((String)v).length() > 65536) throw new Exception();
                byte[] bytes = Base64.decode((String)v, Base64.NO_WRAP);
                if (bytes.length != size) throw new Exception();
                File target = part;
                IO.execute(() -> {
                    try (FileOutputStream stream = new FileOutputStream(target, true)) { stream.write(bytes); }
                    catch (Exception e) { WorkspaceCommands.UI.post(() -> finish(false, "Écriture du GIF interrompue.")); return; }
                    WorkspaceCommands.UI.post(() -> { if (current()) { offset += bytes.length; next(); } });
                });
            });
        }
        void verify() {
            File stage = part;
            IO.execute(() -> {
                try {
                    if (stage.length() != total || !GifPlaybackView.hasGifHeader(stage)) throw new Exception();
                    android.graphics.BitmapFactory.Options bounds = new android.graphics.BitmapFactory.Options();
                    bounds.inJustDecodeBounds = true;
                    android.graphics.BitmapFactory.decodeFile(stage.getPath(), bounds);
                    if (bounds.outWidth < 1 || bounds.outHeight < 1 || (long)bounds.outWidth * bounds.outHeight > 16000000) throw new Exception();
                    String sha = WorkspaceTransfer.hash(stage);
                    if (args.has("sha256") && !sha.equals(args.optString("sha256"))) throw new Exception();
                    WorkspaceCommands.UI.post(() -> publish(stage, sha));
                } catch (Exception e) { WorkspaceCommands.UI.post(() -> finish(false, "Le fichier reçu n’est pas un GIF valide.")); }
            });
        }
        void publish(File stage, String sha) {
            if (!current()) return;
            try {
                String name = FileNames.available(stage.getParentFile(), "Gemini-" + key.substring(0,8) + ".gif", Collections.emptySet());
                File out = new File(stage.getParentFile(), name);
                if (out.exists() || !stage.renameTo(out)) throw new Exception();
                final String path = args.optString("workspace_path");
                if (path.isEmpty()) { complete(name, sha, ""); return; }
                IO.execute(() -> {
                    try {
                        if (!path.toLowerCase(Locale.ROOT).endsWith(".gif")) throw new Exception();
                        new WorkspaceStore(app).importDownload(name, path);
                        WorkspaceCommands.UI.post(() -> complete(name, sha, path));
                    } catch (Exception e) { WorkspaceCommands.UI.post(() -> finish(false, "GIF disponible dans Téléchargements ; import dans Fichiers non effectué.")); }
                });
            } catch (Exception e) { finish(false, "Impossible d’enregistrer le GIF."); }
        }
        void complete(String name, String sha, String path) {
            try {
                finish(true, new JSONObject().put("state","completed").put("verified",true).put("filename",name)
                    .put("path",path).put("mime","image/gif").put("size",total).put("sha256",sha).toString());
            } catch (Exception e) { finish(false, "Impossible de confirmer le fichier GIF."); }
        }
        void finish(boolean ok, String message) {
            if (closed) return;
            closed = true; TRANSFERS.remove(web);
            if (part != null) IO.execute(part::delete);
            if (BrowserWebState.alive(web) && page(web.getUrl()) && document == BrowserWebState.documentVersion(web))
                web.evaluateJavascript("typeof window.__chkGifExport==='function'&&window.__chkGifExport('stop'," + JSONObject.quote(key) + ")", null);
            if (cb.isActive()) cb.finish(ok, message);
        }
    }
}
