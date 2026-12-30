package com.chk.agentbrowser;

import android.content.Context;
import android.graphics.*;
import android.graphics.pdf.PdfRenderer;
import android.media.ExifInterface;
import android.media.MediaMetadataRetriever;
import android.os.Build;
import android.os.ParcelFileDescriptor;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.Base64;

import java.io.*;
import java.util.Enumeration;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import org.json.JSONArray;
import org.json.JSONObject;

/** Single-request decoder. Run on a worker after checking workspace and preview permissions. */
final class FilePreviewEngine {
    private static final int TEXT_LIMIT = 3000;
    private static final int JPEG_LIMIT = 125_000;
    private final int width, height;
    private final boolean preview;
    private final JSONObject out;

    static JSONObject render(Context app, File file, JSONObject args) throws Exception {
        String path = args.getString("path");
        if (!new WorkspaceStore(app).file(path).equals(file)) throw new IOException("Chemin CHK incohérent");
        JSONObject info = FileFormats.detect(app, path);
        FilePreviewEngine engine = new FilePreviewEngine(info, args);
        engine.decode(app, file, args);
        if (file.length() != info.getLong("size_bytes") || file.lastModified() != info.getLong("updated"))
            throw new IOException("Fichier modifié pendant le décodage. Recommencer.");
        return info;
    }

    private FilePreviewEngine(JSONObject info, JSONObject args) throws Exception {
        width = dimension(args, "width", 720);
        height = dimension(args, "height", 960);
        String mode = args.optString("mode", "preview");
        preview = mode.equals("preview");
        if (!preview && !mode.equals("inspect")) throw new IOException("Mode attendu : inspect ou preview");
        out = info.put("mode", mode).put("content_verified", false).put("render_verified", false)
                .put("compatibility", "unsupported").put("source", "metadata_only");
    }

    private static int dimension(JSONObject args, String key, int fallback) throws Exception {
        int n = args.has(key) ? args.getInt(key) : fallback;
        if (n <= 0) throw new IOException("Dimension invalide");
        return Math.min(1280, n);
    }

    private void decode(Context app, File file, JSONObject args) throws Exception {
        String kind = out.getString("kind"), format = out.getString("format");
        int page = args.has("page") ? args.getInt("page") : 1;
        if (page < 1) throw new IOException("La première page est 1");
        if (file.length() == 0) {
            out.put("diagnostic", "Fichier vide");
        } else if (format.equals("pdf")) {
            pdf(app, file, page);
        } else if (kind.equals("image")) {
            image(file);
        } else if (kind.equals("media") || kind.equals("audio")) {
            media(file, args.has("time_s") ? args.getDouble("time_s") : 0);
        } else if (kind.equals("text")) {
            JSONObject block = FileContent.page(app, out.getString("path"), 0);
            extracted(block.getString("text"), "unicode_text", block.optInt("next_offset", -1) >= 0);
        } else if (format.equals("docx") || format.equals("xlsx") || format.equals("pptx")) {
            if (format.equals("docx") && page != 1) throw new IOException("DOCX sans pagination fixe");
            JSONObject doc = format.equals("docx") ? DocumentReader.readDocx(file)
                    : OfficeDocumentReader.read(file, page, 1, format.equals("xlsx"));
            out.put("page", page).put("total_pages", doc.opt("total_pages")).put("original_layout", false);
            extracted(doc.getString("text"), "office_extracted_text", doc.optBoolean("truncated"));
        } else if (kind.equals("archive") || kind.equals("package") || format.equals("opendocument")) {
            try (ZipFile zip = FileFormats.zip(file)) {
                Enumeration<? extends ZipEntry> entries = zip.entries();
                StringBuilder names = new StringBuilder();
                for (int i = 0; i < 50 && entries.hasMoreElements() && names.length() < TEXT_LIMIT; i++)
                    names.append(entries.nextElement().getName()).append('\n');
                out.put("entry_count", zip.size()).put("entries_verified", false);
                extracted(names.toString(), "zip_directory", entries.hasMoreElements());
            }
        } else {
            // A readable prefix does not validate the file or imply a visual render.
            out.put("source", "binary_prefix").put("diagnostic", "Aucun décodeur compatible. Extrait hexadécimal uniquement.");
            snippet(FileContent.hex(app, out.getString("path"), 0).getString("text"), file.length() > 512);
        }
    }

    private void verified(String source, String compatibility) throws Exception {
        out.put("source", source).put("compatibility", compatibility).put("content_verified", true);
    }

    private void snippet(String text, boolean more) throws Exception {
        int end = PdfCursor.textEnd(text, 0, TEXT_LIMIT);
        out.put("text", text.substring(0, end)).put("text_truncated", more || end < text.length());
    }

    private void extracted(String text, String source, boolean more) throws Exception {
        snippet(text, more);
        verified(source, "extracted");
        String sample = out.getString("text");
        if (sample.trim().isEmpty()) {
            out.put("diagnostic", "Aucun texte visible dans cet extrait.");
            return;
        }
        if (!preview) return;
        Bitmap page = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        try {
            page.eraseColor(Color.WHITE);
            Canvas canvas = new Canvas(page);
            int pad = Math.min(width, height) / 24;
            canvas.translate(pad, pad);
            TextPaint pen = new TextPaint(Paint.ANTI_ALIAS_FLAG);
            pen.setTextSize(Math.max(14f, width / 32f));
            pen.setColor(Color.rgb(28, 38, 48));
            StaticLayout layout = StaticLayout.Builder.obtain(sample, 0, sample.length(), pen, width - pad * 2)
                    .setMaxLines(Math.max(1, (int) ((height - 2 * pad) / pen.getFontSpacing())))
                    .setEllipsize(TextUtils.TruncateAt.END).build();
            layout.draw(canvas);
            encode(page);
        } finally { page.recycle(); }
    }

    private void pdf(Context app, File file, int number) throws Exception {
        try (ParcelFileDescriptor fd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
             PdfRenderer renderer = new PdfRenderer(fd)) {
            if (number > renderer.getPageCount()) throw new IOException("Page au-delà du PDF");
            out.put("page", number).put("total_pages", renderer.getPageCount());
            try (PdfRenderer.Page page = renderer.openPage(number - 1)) {
                float scale = Math.min((float) width / page.getWidth(), (float) height / page.getHeight());
                int w = Math.max(1, Math.round(page.getWidth() * scale));
                int h = Math.max(1, Math.round(page.getHeight() * scale));
                Bitmap bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                try {
                    bitmap.eraseColor(Color.WHITE);
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                    verified("pdf_renderer", "decoded_page");
                    if (preview) encode(bitmap);
                } finally { bitmap.recycle(); }
            }
        }
        // Keep a genuine page render even if text extraction or OCR is unavailable.
        try {
            JSONObject doc = DocumentReader.readPdf(app, file, number, 1);
            String text = doc.getString("text").replaceFirst("^\\s*--- Page [0-9]+ ---\\s*", "");
            snippet(text, false);
            out.put("ocr", doc.optInt("ocr_pages") > 0).put("text_found", !text.trim().isEmpty());
        } catch (Exception ex) {
            out.put("text_found", false).put("text_diagnostic", String.valueOf(ex.getMessage()));
        }
    }

    private void image(File file) throws Exception {
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(file.getPath(), opts);
        int w = opts.outWidth, h = opts.outHeight;
        if (w < 1 || h < 1) throw new IOException("En-tête image invalide ou codec indisponible");
        out.put("original_width", w).put("original_height", h);
        opts.inJustDecodeBounds = false;
        opts.inSampleSize = 1;
        int target = Math.max(width, height);
        while (Math.max(w, h) / (opts.inSampleSize * 2L) >= target) opts.inSampleSize *= 2;
        Bitmap decoded = BitmapFactory.decodeFile(file.getPath(), opts);
        if (decoded == null) throw new IOException("Décodage de l’image impossible");
        try {
            verified("bitmap_factory", "decoded_image");
            if (!preview) return;
            Matrix transform = new Matrix();
            if ("jpeg".equals(out.getString("format"))) {
                try {
                    int exif = new ExifInterface(file.getPath()).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1);
                    switch (exif) {
                        case 2: transform.setScale(-1, 1); break;
                        case 3: transform.setRotate(180); break;
                        case 4: transform.setScale(1, -1); break;
                        case 5: transform.setRotate(90); transform.postScale(-1, 1); break;
                        case 6: transform.setRotate(90); break;
                        case 7: transform.setRotate(-90); transform.postScale(-1, 1); break;
                        case 8: transform.setRotate(-90); break;
                        default: break;
                    }
                } catch (IOException ignored) { out.put("orientation_unknown", true); }
            }
            Bitmap oriented = transform.isIdentity() ? decoded : Bitmap.createBitmap(decoded, 0, 0,
                    decoded.getWidth(), decoded.getHeight(), transform, true);
            try { encode(oriented); } finally { if (oriented != decoded) oriented.recycle(); }
        } finally { decoded.recycle(); }
    }

    private void media(File file, double seconds) throws Exception {
        if (!(seconds >= 0 && seconds <= 86400)) throw new IOException("Instant média invalide");
        long positionUs = Math.round(seconds * 1_000_000);
        JSONObject media = MediaInspection.infoFile(file);
        JSONArray tracks = media.getJSONArray("tracks");
        long duration = media.optLong("duration_ms", -1);
        if (duration > 0 && positionUs >= duration * 1000L) throw new IOException("Instant au-delà du média");
        out.put("tracks", tracks).put("duration_ms", media.opt("duration_ms")).put("time_s", seconds);
        boolean video = false;
        int audio = -1;
        for (int i = 0; i < tracks.length(); i++) {
            JSONObject track = tracks.getJSONObject(i);
            String mime = track.getString("mime_type");
            if (mime.startsWith("video/")) {
                video = true;
                if (Build.VERSION.SDK_INT < 27 && (long) track.optInt("width") * track.optInt("height") > 12_000_000)
                    throw new IOException("Résolution trop élevée pour ce décodeur Android");
            } else if (mime.startsWith("audio/") && audio < 0) audio = track.getInt("index");
        }
        if (video) {
            MediaMetadataRetriever retriever = new MediaMetadataRetriever();
            try {
                retriever.setDataSource(file.getPath());
                Bitmap frame = Build.VERSION.SDK_INT >= 27
                        ? retriever.getScaledFrameAtTime(positionUs, MediaMetadataRetriever.OPTION_CLOSEST, width, height)
                        : retriever.getFrameAtTime(positionUs, MediaMetadataRetriever.OPTION_CLOSEST);
                if (frame == null) throw new IOException("Image vidéo non décodable");
                try {
                    verified("video_frame", "decoded_frame");
                    out.put("frame_selection", "closest");
                    if (preview) encode(frame);
                } finally { frame.recycle(); }
            } finally { retriever.release(); }
        } else if (audio >= 0) {
            AudioSignalPreview signal = AudioSignalPreview.decode(file, audio, positionUs);
            signal.describe(out);
            verified("audio_waveform", "decoded_pcm");
            if (preview) {
                Bitmap wave = signal.draw(width, Math.min(height, Math.max(1, width / 2)));
                try { encode(wave); } finally { wave.recycle(); }
            }
        } else throw new IOException("Aucune piste audio ou vidéo reconnue");
    }

    /** Bound both pixel count and transport cost. Never mark a metadata-only response as rendered. */
    private void encode(Bitmap input) throws Exception {
        float scale = Math.min(1f, Math.min((float) width / input.getWidth(), (float) height / input.getHeight()));
        for (int attempt = 0; attempt < 4; attempt++, scale *= .65f) {
            int w = Math.max(1, Math.round(input.getWidth() * scale));
            int h = Math.max(1, Math.round(input.getHeight() * scale));
            Bitmap image = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            try {
                image.eraseColor(Color.WHITE);
                new Canvas(image).drawBitmap(input, null, new Rect(0, 0, w, h), new Paint(Paint.FILTER_BITMAP_FLAG));
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                for (int quality : new int[]{87, 67, 45}) {
                    bytes.reset();
                    if (!image.compress(Bitmap.CompressFormat.JPEG, quality, bytes) || bytes.size() == 0)
                        throw new IOException("Échec du rendu JPEG");
                    if (bytes.size() > JPEG_LIMIT) continue;
                    out.put("width", w).put("height", h).put("jpeg_base64",
                            Base64.encodeToString(bytes.toByteArray(), Base64.NO_WRAP)).put("render_verified", true);
                    return;
                }
            } finally { image.recycle(); }
        }
        throw new IOException("Aperçu trop volumineux");
    }
}
