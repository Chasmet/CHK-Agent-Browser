package com.chk.agentbrowser;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;

/** Bounded, read-only GLB input. No remote URL or external glTF resource is ever fetched. */
final class GlbDocument implements AutoCloseable {
    static final long MAX_BYTES = 128L * 1024 * 1024;
    static final int MAX_JSON_BYTES = 8 * 1024 * 1024;
    final String name;
    final long size;
    ByteBuffer content;
    private final File temporary;

    private GlbDocument(String name, long size, ByteBuffer content, File temporary) {
        this.name = name;
        this.size = size;
        this.content = content;
        this.temporary = temporary;
    }

    static GlbDocument read(Context context, String workspacePath, Uri uri, String suggestedName)
            throws IOException, JSONException {
        File file;
        File temporary = null;
        String name = suggestedName;
        try {
            if (workspacePath != null && !workspacePath.isEmpty()) {
                file = new WorkspaceStore(context).file(workspacePath);
                name = file.getName();
            } else {
                if (uri == null || !"content".equalsIgnoreCase(uri.getScheme())) {
                    throw new IOException("Sélectionne un fichier GLB local ou partagé par Android.");
                }
                try (Cursor cursor = context.getContentResolver().query(uri,
                        new String[] {OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE}, null, null, null)) {
                    if (cursor != null && cursor.moveToFirst()) {
                        int nameColumn = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                        int sizeColumn = cursor.getColumnIndex(OpenableColumns.SIZE);
                        if (nameColumn >= 0 && !cursor.isNull(nameColumn)) name = cursor.getString(nameColumn);
                        if (sizeColumn >= 0 && !cursor.isNull(sizeColumn) && cursor.getLong(sizeColumn) > MAX_BYTES) {
                            throw tooLarge();
                        }
                    }
                } catch (RuntimeException unavailableMetadata) {
                    // Some valid document providers support streams but not this metadata query.
                    // The byte counter below remains authoritative, even without a declared size.
                }
                temporary = File.createTempFile("glb-view-", ".glb", context.getCacheDir());
                try (InputStream input = context.getContentResolver().openInputStream(uri);
                     FileOutputStream output = new FileOutputStream(temporary)) {
                    if (input == null) throw new IOException("Le fichier partagé n’est pas accessible.");
                    byte[] block = new byte[64 * 1024];
                    long total = 0;
                    int count;
                    while ((count = input.read(block)) != -1) {
                        checkInterrupted();
                        total += count;
                        if (total > MAX_BYTES) throw tooLarge();
                        output.write(block, 0, count);
                    }
                }
                file = temporary;
            }
            return map(file, name, temporary);
        } catch (IOException | JSONException | RuntimeException | OutOfMemoryError error) {
            if (temporary != null) temporary.delete();
            throw error;
        }
    }

    /** The caller resolves the file through the app's authorized workspace first. */
    static GlbDocument readLocal(File file) throws IOException, JSONException {
        return map(file, file.getName(), null);
    }

    private static GlbDocument map(File file, String name, File temporary) throws IOException, JSONException {
        if (!file.isFile()) throw new IOException("Le fichier GLB est introuvable.");
        long length = file.length();
        if (length > MAX_BYTES) throw tooLarge();
        if (length < 20) throw new IOException("Fichier GLB vide ou incomplet.");
        checkInterrupted();
        ByteBuffer data;
        try (FileInputStream input = new FileInputStream(file)) {
            data = input.getChannel().map(FileChannel.MapMode.READ_ONLY, 0, length);
        }
        data = prepare(data, length);
        data.position(0);
        if (name == null || name.trim().isEmpty()) name = "Modèle GLB";
        return new GlbDocument(name, length, data, temporary);
    }

    private static ByteBuffer prepare(ByteBuffer bytes, long length) throws IOException, JSONException {
        ByteBuffer data = bytes.duplicate().order(ByteOrder.LITTLE_ENDIAN);
        if (data.getInt(0) != 0x46546c67) throw new IOException("Ce fichier n’est pas un GLB valide (signature glTF absente).");
        if (data.getInt(4) != 2) throw new IOException("Seuls les modèles GLB glTF 2.0 sont pris en charge.");
        if ((data.getInt(8) & 0xffffffffL) != length) throw new IOException("Le fichier GLB est tronqué ou sa taille est incorrecte.");
        int position = 12;
        int chunks = 0;
        int binaryStart = -1;
        long binaryLength = -1;
        JSONObject document = null;
        byte[] json = null;
        while (position < length) {
            checkInterrupted();
            if (length - position < 8) throw new IOException("En-tête de bloc GLB incomplet.");
            long chunkLength = data.getInt(position) & 0xffffffffL;
            int type = data.getInt(position + 4);
            long end = position + 8L + chunkLength;
            if (chunkLength % 4 != 0 || end > length || end > Integer.MAX_VALUE) {
                throw new IOException("Bloc GLB invalide ou incomplet.");
            }
            if (chunks == 0) {
                if (type != 0x4e4f534a || chunkLength == 0 || chunkLength > MAX_JSON_BYTES) {
                    throw new IOException("Description JSON du GLB absente, invalide ou supérieure à 8 Mo.");
                }
                json = new byte[(int) chunkLength];
                data.position(position + 8);
                data.get(json);
                document = new JSONObject(new String(json, StandardCharsets.UTF_8).trim());
            } else if (type == 0x4e4f534a) {
                throw new IOException("Le GLB contient plusieurs descriptions JSON.");
            }
            if (type == 0x004e4942) {
                if (binaryLength >= 0) throw new IOException("Le GLB contient plusieurs blocs binaires.");
                binaryLength = chunkLength;
                binaryStart = position + 8;
            }
            position = (int) end;
            chunks++;
        }
        if (document == null) throw new IOException("Description du modèle GLB absente.");
        JSONObject asset = document.optJSONObject("asset");
        if (asset == null || !"2.0".equals(asset.optString("version"))) {
            throw new IOException("Ce modèle n’utilise pas le format glTF 2.0.");
        }
        checkEmbedded(document.optJSONArray("buffers"));
        checkEmbedded(document.optJSONArray("images"));
        checkBufferRanges(document, binaryLength);
        ByteBuffer prepared = GlbWebp.prepare(data, document, binaryStart, (int) binaryLength);
        if (prepared != null) return prepared;
        if (normalizeEscapedSlashes(json)) {
            // cgltf 1.75 preserves JSON slash escapes in strings, including image MIME types.
            // Repair only the native input copy; keep the original file and all GLB offsets.
            ByteBuffer normalized = ByteBuffer.allocateDirect((int) length);
            ByteBuffer source = data.duplicate();
            source.position(0);
            source.limit((int) length);
            normalized.put(source);
            normalized.position(20); // GLB header (12) plus first chunk header (8).
            normalized.put(json);
            data = normalized;
        }
        return data;
    }

    /** JSON permits \\/ as /. Preserve every other escape and the original chunk length. */
    static boolean normalizeEscapedSlashes(byte[] json) {
        boolean inString = false;
        boolean changed = false;
        int output = 0;
        for (int input = 0; input < json.length; input++) {
            byte value = json[input];
            if (inString && value == '\\' && input + 1 < json.length) {
                byte escaped = json[++input];
                if (escaped == '/') {
                    json[output++] = '/';
                    changed = true;
                } else {
                    // Copy the entire pair so a literal backslash cannot become a new escape.
                    json[output++] = value;
                    json[output++] = escaped;
                }
            } else {
                json[output++] = value;
                if (value == '"') inString = !inString;
            }
        }
        while (output < json.length) json[output++] = ' ';
        return changed;
    }

    private static void checkEmbedded(JSONArray resources) throws IOException {
        if (resources == null) return;
        for (int i = 0; i < resources.length(); i++) {
            JSONObject item = resources.optJSONObject(i);
            if (item == null) throw new IOException("Ressource GLB invalide.");
            String uri = item.optString("uri", "");
            if (!uri.isEmpty() && !uri.startsWith("data:")) {
                throw new IOException("Ce GLB dépend de fichiers externes. Exporte un GLB avec textures intégrées.");
            }
        }
    }

    private static final String MESHOPT = "EXT_meshopt_compression";

    private static JSONObject meshopt(JSONObject item) {
        JSONObject extensions = item.optJSONObject("extensions");
        return extensions == null ? null : extensions.optJSONObject(MESHOPT);
    }

    private static boolean requiresMeshopt(JSONObject model) {
        JSONArray extensions = model.optJSONArray("extensionsRequired");
        if (extensions != null) for (int i = 0; i < extensions.length(); i++) {
            if (MESHOPT.equals(extensions.optString(i))) return true;
        }
        return false;
    }

    private static void checkRange(JSONArray buffers, int index, long offset, long length)
            throws IOException, JSONException {
        if (buffers == null || index < 0 || index >= buffers.length() || offset < 0 || length <= 0
                || offset > buffers.getJSONObject(index).getLong("byteLength") - length) {
            throw new IOException("Plage binaire du GLB hors limites.");
        }
    }

    private static void checkBufferRanges(JSONObject model, long binaryLength) throws IOException, JSONException {
        JSONArray buffers = model.optJSONArray("buffers");
        JSONArray views = model.optJSONArray("bufferViews");
        boolean required = requiresMeshopt(model);
        boolean[] virtual = new boolean[buffers == null ? 0 : buffers.length()];
        boolean[] used = new boolean[virtual.length];
        if (buffers != null) {
            for (int i = 0; i < buffers.length(); i++) {
                JSONObject buffer = buffers.getJSONObject(i);
                long length = buffer.getLong("byteLength");
                if (length <= 0 || length > MAX_BYTES)
                    throw new IOException("Taille du tampon GLB incohérente.");
                if (!buffer.has("uri")) {
                    if (i == 0) {
                        if (length > binaryLength || binaryLength - length > 3)
                            throw new IOException("Taille du tampon BIN incohérente.");
                    } else {
                        // EXT_meshopt_compression permits a buffer without bytes or URI
                        // at index >= 1 when the extension is required. Every reference
                        // to it must have a valid compressed source in a real buffer.
                        if (!required) throw new IOException("Tampon GLB sans données.");
                        virtual[i] = true;
                    }
                }
            }
        }
        long decoded = 0;
        if (views != null) for (int i = 0; i < views.length(); i++) {
            checkInterrupted();
            JSONObject view = views.getJSONObject(i);
            int index = view.getInt("buffer");
            long offset = view.optLong("byteOffset", 0);
            long length = view.getLong("byteLength");
            checkRange(buffers, index, offset, length);
            JSONObject compression = meshopt(view);
            JSONObject fallback = meshopt(buffers.getJSONObject(index));
            if ((virtual[index] || fallback != null && fallback.optBoolean("fallback")) && compression == null)
                throw new IOException("Tampon de secours Meshopt utilisé sans données compressées.");
            if (virtual[index]) used[index] = true;
            if (compression == null) continue;
            int source = compression.getInt("buffer");
            long sourceOffset = compression.optLong("byteOffset", 0);
            long sourceLength = compression.getLong("byteLength");
            checkRange(buffers, source, sourceOffset, sourceLength);
            JSONObject sourceFallback = meshopt(buffers.getJSONObject(source));
            if (virtual[source] || (sourceFallback != null && sourceFallback.optBoolean("fallback")))
                throw new IOException("Source Meshopt absente ou virtuelle.");
            // The common CHK GLB case uses the physical BIN chunk. A data URI is
            // allowed for ordinary glTF resources, but verify the actual embedded
            // source before passing a compressed pointer to native code.
            if (source != 0 || buffers.getJSONObject(source).has("uri"))
                throw new IOException("Source Meshopt non intégrée au bloc BIN du GLB.");
            long stride = compression.getLong("byteStride");
            long count = compression.getLong("count");
            String mode = compression.getString("mode");
            String filter = compression.optString("filter", "NONE");
            if (stride <= 0 || stride > 256 || count <= 0 || count > MAX_BYTES / stride
                    || count * stride != length || view.has("byteStride") && view.getLong("byteStride") != stride)
                throw new IOException("Dimensions des données Meshopt incohérentes.");
            if ("ATTRIBUTES".equals(mode)) {
                if (stride % 4 != 0 || !("NONE".equals(filter)
                        || "OCTAHEDRAL".equals(filter) && (stride == 4 || stride == 8)
                        || "QUATERNION".equals(filter) && stride == 8
                        || "EXPONENTIAL".equals(filter)))
                    throw new IOException("Attributs ou filtre Meshopt non pris en charge.");
            } else if ("TRIANGLES".equals(mode) || "INDICES".equals(mode)) {
                if ((stride != 2 && stride != 4) || !"NONE".equals(filter)
                        || "TRIANGLES".equals(mode) && count % 3 != 0)
                    throw new IOException("Indices Meshopt incohérents.");
            } else {
                throw new IOException("Mode Meshopt inconnu.");
            }
            decoded += length;
            if (decoded > MAX_BYTES * 2)
                throw new IOException("Données Meshopt décompressées supérieures à 256 Mio.");
        }
        for (int i = 0; i < virtual.length; i++) {
            if (virtual[i] && !used[i]) throw new IOException("Tampon GLB absent et non référencé.");
        }
    }

    private static IOException tooLarge() {
        return new IOException("Ce GLB dépasse 128 Mo. Réduis le modèle ou les textures avant de l’ouvrir sur le téléphone.");
    }

    private static void checkInterrupted() throws InterruptedIOException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("Ouverture du GLB annulée.");
    }

    void releaseSourceBuffer() { content = null; }

    @Override public void close() {
        content = null;
        if (temporary != null) temporary.delete();
    }
}
