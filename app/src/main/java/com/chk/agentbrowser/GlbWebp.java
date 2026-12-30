package com.chk.agentbrowser;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;

/**
 * Some gltfio builds silently skip EXT_texture_webp. A missing alpha mask
 * can then discard the entire mesh. Resolve the extension before either
 * renderer sees it. Only a private working copy ever contains the new PNGs.
 */
final class GlbWebp {
    private static final String WEBP = "EXT_texture_webp";
    private static final int MAX_IMAGE_BYTES = 32 * 1024 * 1024;
    private static final int MAX_PIXELS = 4096 * 4096;
    private static final int MAX_EXTRA = 64 * 1024 * 1024;

    private GlbWebp() {}

    // Called after GlbDocument validates all original BIN and Meshopt ranges.
    static ByteBuffer prepare(ByteBuffer glb, JSONObject model, int bin, int length)
            throws JSONException, IOException {
        JSONArray textures = model.optJSONArray("textures");
        JSONArray images = model.optJSONArray("images");
        if (textures == null || images == null) return null;
        boolean[] convert = new boolean[images.length()];
        boolean changed = false;
        for (int i = 0; i < textures.length(); i++) {
            JSONObject texture = textures.getJSONObject(i);
            JSONObject extensions = texture.optJSONObject("extensions");
            boolean ext = extensions != null && extensions.has(WEBP);
            int source = ext ? extensions.getJSONObject(WEBP).getInt("source") : texture.optInt("source", -1);
            if (source < 0 || source >= convert.length) {
                if (ext) throw new IOException("Référence de texture WebP invalide.");
                continue;
            }
            JSONObject image = images.getJSONObject(source);
            if (!ext && !"image/webp".equalsIgnoreCase(image.optString("mimeType"))
                    && !image.optString("uri").startsWith("data:image/webp;")) continue;
            if (ext) {
                extensions.remove(WEBP);
                if (extensions.length() == 0) texture.remove("extensions");
                // An authored core PNG/JPEG fallback is already suitable for gltfio.
                JSONObject core = images.optJSONObject(texture.optInt("source", -1));
                if (core != null && ("image/png".equals(core.optString("mimeType"))
                        || "image/jpeg".equals(core.optString("mimeType")))) {
                    changed = true;
                    continue;
                }
                texture.put("source", source);
            }
            convert[source] = true;
            changed = true;
        }
        if (!changed) return null;

        JSONArray views = model.optJSONArray("bufferViews");
        JSONArray buffers = model.optJSONArray("buffers");
        boolean useBin = bin >= 0 && buffers != null && buffers.length() > 0
                && !buffers.getJSONObject(0).has("uri") && views != null;
        int originalViewCount = views == null ? 0 : views.length();
        ArrayList<Png> additions = new ArrayList<>();
        int extra = 0;
        int remainingPixels = 2 * MAX_PIXELS;
        for (int i = 0; i < convert.length; i++) {
            if (!convert[i]) continue;
            checkCancelled();
            JSONObject image = images.getJSONObject(i);
            byte[] webp;
            if (image.has("uri")) {
                String uri = image.getString("uri");
                String prefix = "data:image/webp;base64,";
                if (!uri.regionMatches(true, 0, prefix, 0, prefix.length()))
                    throw new IOException("URI WebP intégrée invalide.");
                try { webp = Base64.decode(uri.substring(prefix.length()), Base64.DEFAULT); }
                catch (IllegalArgumentException e) { throw new IOException("Données WebP invalides.", e); }
            } else {
                int index = image.optInt("bufferView", -1);
                if (!useBin || index < 0 || index >= originalViewCount)
                    throw new IOException("Texture WebP absente du GLB.");
                JSONObject view = views.getJSONObject(index);
                int offset = view.optInt("byteOffset", 0);
                int size = view.getInt("byteLength");
                if (view.getInt("buffer") != 0 || size <= 0 || size > MAX_IMAGE_BYTES
                        || offset < 0 || offset > length - size)
                    throw new IOException("Bloc de texture WebP invalide ou trop volumineux.");
                webp = new byte[size];
                ByteBuffer input = glb.duplicate();
                input.position(bin + offset);
                input.get(webp);
            }

            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(webp, 0, webp.length, opts);
            long pixels = (long) opts.outWidth * opts.outHeight;
            if (!"image/webp".equalsIgnoreCase(opts.outMimeType) || opts.outWidth <= 0 || opts.outHeight <= 0)
                throw new IOException("Texture WebP endommagée ou illisible.");
            if (opts.outWidth > 8192 || opts.outHeight > 8192 || pixels > MAX_PIXELS || pixels > remainingPixels)
                throw new IOException("Dimensions des textures WebP trop élevées pour le lecteur.");
            remainingPixels -= (int) pixels;
            opts.inJustDecodeBounds = false;
            opts.inScaled = false;
            opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
            Png png = new Png(useBin ? MAX_EXTRA - extra : GlbDocument.MAX_JSON_BYTES * 3 / 4);
            Bitmap bitmap = BitmapFactory.decodeByteArray(webp, 0, webp.length, opts);
            if (bitmap == null) throw new IOException("Décodage de la texture WebP impossible.");
            try {
                checkCancelled();
                if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, png) || png.overflow || png.size() == 0)
                    throw new IOException("Conversion PNG de la texture WebP impossible ou trop volumineuse.");
            } finally { bitmap.recycle(); }
            checkCancelled();
            image.put("mimeType", "image/png");
            if (useBin) {
                // Appending instead of relocating any original bytes preserves shared
                // views, alignment, animation data and compressed Meshopt offsets.
                image.remove("uri");
                image.put("bufferView", views.length());
                views.put(new JSONObject().put("buffer", 0).put("byteOffset", length + extra)
                        .put("byteLength", png.size()));
                additions.add(png);
                extra += aligned(png.size());
            } else {
                image.remove("bufferView");
                image.put("uri", "data:image/png;base64," + png.asBase64());
            }
        }
        if (useBin && extra > 0) buffers.getJSONObject(0).put("byteLength", length + extra);
        strip(model, "extensionsRequired");
        strip(model, "extensionsUsed");
        byte[] json = model.toString().getBytes(StandardCharsets.UTF_8);
        if (json.length > GlbDocument.MAX_JSON_BYTES)
            throw new IOException("Description GLB trop volumineuse après conversion des textures.");
        GlbDocument.normalizeEscapedSlashes(json);
        int oldEnd = 20 + glb.getInt(12);
        int total = glb.limit() - oldEnd + 20 + aligned(json.length) + extra;
        ByteBuffer out = ByteBuffer.allocateDirect(total).order(ByteOrder.LITTLE_ENDIAN);
        out.putInt(0x46546c67).putInt(2).putInt(total).putInt(aligned(json.length))
                .putInt(0x4e4f534a).put(json);
        while ((out.position() & 3) != 0) out.put((byte) ' ');
        ByteBuffer tail = glb.duplicate();
        tail.position(oldEnd);
        if (useBin) {
            tail.limit(bin - 8);
            out.put(tail);
            out.putInt(length + extra).putInt(0x004e4942);
            tail.limit(bin + length);
            tail.position(bin);
            out.put(tail);
            for (Png png : additions) {
                png.writeTo(out);
                while ((out.position() & 3) != 0) out.put((byte) 0);
            }
            tail.limit(glb.limit());
        }
        out.put(tail);
        out.flip();
        return out;
    }

    private static int aligned(int length) { return (length + 3) & ~3; }

    private static void strip(JSONObject model, String key) throws JSONException {
        JSONArray values = model.optJSONArray(key);
        if (values == null) return;
        for (int i = values.length() - 1; i >= 0; i--)
            if (WEBP.equals(values.getString(i))) values.remove(i);
        if (values.length() == 0) model.remove(key);
    }

    private static void checkCancelled() throws InterruptedIOException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("Ouverture du GLB annulée.");
    }

    /** Bitmap.compress writes synchronously. Bound output without an extra toByteArray copy. */
    private static final class Png extends ByteArrayOutputStream {
        final int limit;
        boolean overflow;
        Png(int limit) { this.limit = limit; }
        @Override public void write(byte[] b, int off, int len) {
            if (len > limit - count) overflow = true;
            if (!overflow) super.write(b, off, len);
        }
        @Override public void write(int b) {
            if (count >= limit) overflow = true;
            if (!overflow) super.write(b);
        }
        void writeTo(ByteBuffer out) { out.put(buf, 0, count); }
        String asBase64() { return Base64.encodeToString(buf, 0, count, Base64.NO_WRAP); }
    }
}
