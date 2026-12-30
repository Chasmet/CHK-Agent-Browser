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
    private static final int MAX_JSON_BYTES = 8 * 1024 * 1024;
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
        byte[] normalizedJson = validate(data, length);
        if (normalizedJson != null) {
            // cgltf 1.75 preserves JSON slash escapes in strings, including image MIME types.
            // Repair only the native input copy; keep the original file and all GLB offsets.
            ByteBuffer normalized = ByteBuffer.allocateDirect((int) length);
            ByteBuffer source = data.duplicate();
            source.position(0);
            source.limit((int) length);
            normalized.put(source);
            normalized.position(20); // GLB header (12) plus first chunk header (8).
            normalized.put(normalizedJson);
            data = normalized;
        }
        data.position(0);
        if (name == null || name.trim().isEmpty()) name = "Modèle GLB";
        return new GlbDocument(name, length, data, temporary);
    }

    private static byte[] validate(ByteBuffer bytes, long length) throws IOException, JSONException {
        ByteBuffer data = bytes.duplicate().order(ByteOrder.LITTLE_ENDIAN);
        if (data.getInt(0) != 0x46546c67) throw new IOException("Ce fichier n’est pas un GLB valide (signature glTF absente).");
        if (data.getInt(4) != 2) throw new IOException("Seuls les modèles GLB glTF 2.0 sont pris en charge.");
        if ((data.getInt(8) & 0xffffffffL) != length) throw new IOException("Le fichier GLB est tronqué ou sa taille est incorrecte.");
        int position = 12;
        int chunks = 0;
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
        return normalizeEscapedSlashes(json) ? json : null;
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

    private static void checkBufferRanges(JSONObject model, long binaryLength) throws IOException, JSONException {
        JSONArray buffers = model.optJSONArray("buffers");
        JSONArray views = model.optJSONArray("bufferViews");
        if (buffers != null) {
            for (int i = 0; i < buffers.length(); i++) {
                JSONObject buffer = buffers.getJSONObject(i);
                long length = buffer.getLong("byteLength");
                if (length <= 0 || length > MAX_BYTES || (!buffer.has("uri")
                        && (i != 0 || length > binaryLength || binaryLength - length > 3))) {
                    throw new IOException("Taille du tampon GLB incohérente.");
                }
            }
        }
        if (views == null) return;
        for (int i = 0; i < views.length(); i++) {
            JSONObject view = views.getJSONObject(i);
            int index = view.getInt("buffer");
            long offset = view.optLong("byteOffset", 0);
            long length = view.getLong("byteLength");
            if (buffers == null || index < 0 || index >= buffers.length() || offset < 0 || length <= 0
                    || offset > buffers.getJSONObject(index).getLong("byteLength") - length) {
                throw new IOException("Plage binaire du GLB hors limites.");
            }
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
