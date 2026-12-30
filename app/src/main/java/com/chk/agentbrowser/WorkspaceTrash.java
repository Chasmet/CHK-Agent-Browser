package com.chk.agentbrowser;

import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.LinkedHashSet;
import java.util.Set;

/** File trash only. A remote command may prepare a selection, never confirm one. */
final class WorkspaceTrash {
    private static final long TTL = 5 * 60 * 1000L;
    private static Review pending; // Main looper only, lost on process restart.
    private WorkspaceTrash() {}

    static final class Review {
        final String snapshot;
        final Set<String> ids;
        final long expiresAt = SystemClock.elapsedRealtime() + TTL;
        Review(String snapshot, Set<String> ids) { this.snapshot = snapshot; this.ids = ids; }
    }

    static String snapshot(JSONArray entries) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        for (int i = 0; i < entries.length(); i++) {
            JSONObject row = entries.getJSONObject(i);
            String key = row.getString("id") + "/" + row.getLong("updated") + "/"
                    + row.getBoolean("present") + "/" + row.getLong("size") + "\n";
            digest.update(key.getBytes(StandardCharsets.UTF_8));
        }
        StringBuilder out = new StringBuilder(64);
        for (byte b : digest.digest()) out.append(String.format(java.util.Locale.ROOT,"%02x",b&255));
        return out.toString();
    }

    static long addBytes(long total, long bytes) {
        return bytes <= 0 ? total : Long.MAX_VALUE - total < bytes ? Long.MAX_VALUE : total + bytes;
    }

    private static IOException changed() {
        return new IOException("Corbeille modifiée. Actualise la liste avant de continuer.");
    }

    static JSONArray legacy(JSONArray entries) throws Exception {
        JSONObject page = inspect(entries, new JSONObject().put("limit", 100));
        JSONArray items = page.getJSONArray("items");
        if (items.length() > 0) {
            items.getJSONObject(0).put("total_count", page.getInt("total"))
                .put("total_bytes", page.getLong("total_bytes"))
                .put("unknown_sizes", page.getInt("unknown_sizes"))
                .put("next_offset", page.getInt("next_offset"));
        }
        return items;
    }

    static JSONObject inspect(JSONArray entries, JSONObject args) throws Exception {
        int offset = args.optInt("offset", 0), limit = args.optInt("limit", 50);
        if (offset < 0 || offset > entries.length() || limit < 1 || limit > 100)
            throw new IOException("Position invalide ou limite hors de 1 à 100.");
        String token = snapshot(entries);
        if (args.has("snapshot") && !token.equals(args.getString("snapshot"))) throw changed();
        long bytes = 0;
        int unknown = 0, chars = 0;
        JSONArray items = new JSONArray();
        for (int i = 0; i < entries.length(); i++) {
            JSONObject row = entries.getJSONObject(i);
            long size = row.getLong("size");
            if (size < 0) unknown++;
            bytes = addBytes(bytes, size);
            if (i == offset + items.length() && items.length() < limit) {
                int length = row.toString().length() + 1;
                if (items.length() == 0 || chars + length <= 20000) {
                    items.put(row);
                    chars += length;
                }
            }
        }
        int end = offset + items.length();
        return new JSONObject().put("operation", "inspect").put("items", items)
                .put("total", entries.length()).put("total_bytes", bytes)
                .put("unknown_sizes", unknown).put("offset", offset)
                .put("next_offset", end < entries.length() ? end : -1)
                .put("snapshot", token).put("local_confirmation_required", true);
    }

    static Review plan(JSONArray entries, JSONObject args) throws Exception {
        String token = snapshot(entries);
        if (!token.equals(args.optString("snapshot"))) throw changed();
        boolean all = Boolean.TRUE.equals(args.opt("all"));
        JSONArray requested = args.optJSONArray("ids");
        if (entries.length() == 0) throw new IOException("Corbeille vide.");
        if (all ? args.has("ids") : requested == null || requested.length() == 0 || requested.length() > 100)
            throw new IOException("Choisis all=true ou une liste de 1 à 100 identifiants.");
        Set<String> selected = new LinkedHashSet<>();
        if (!all) for (int i=0; i<requested.length(); i++)
            if (!selected.add(requested.getString(i))) throw new IOException("Identifiant en double.");
        int found = 0;
        for (int i=0; i<entries.length(); i++) {
            String id = entries.getJSONObject(i).getString("id");
            if (all) selected.add(id);
            if (selected.contains(id)) found++;
        }
        if (found != selected.size()) throw changed();
        return new Review(token, selected);
    }

    static JSONObject command(Context app, WorkspaceStore store, JSONObject args) throws Exception {
        String op = args.getString("operation");
        JSONArray entries = store.trashEntries();
        if ("inspect".equals(op)) return inspect(entries, args);
        if (!"review".equals(op)) throw new IOException("Utiliser inspect ou review.");
        Review review = plan(entries, args);
        long bytes = 0;
        int unknown = 0;
        for (int i = 0; i < entries.length(); i++) {
            JSONObject row = entries.getJSONObject(i);
            if (!review.ids.contains(row.getString("id"))) continue;
            long size = row.getLong("size");
            if (size < 0) unknown++;
            bytes = addBytes(bytes, size);
        }
        WorkspaceCommands.UI.post(() -> {
            pending = review;
            if (!NativeKeyboard.foreground()) return;
            try {
                NativeKeyboard.activity().startActivity(new Intent(app, WorkspaceTrashActivity.class)
                        .putExtra("space", "files"));
            } catch (Exception ignored) { /* selection also available on manual opening */ }
        });
        return new JSONObject().put("operation", op).put("snapshot", review.snapshot)
                .put("selected_count", review.ids.size()).put("selected_bytes", bytes)
                .put("unknown_sizes", unknown).put("owner_action_required", true).put("deleted", 0)
                .put("expires_in_seconds", TTL / 1000)
                .put("message", "Ouvre ou actualise Fichiers → Corbeille dans les 5 minutes. "
                        + "Vérifie la sélection puis confirme sur le téléphone. Aucun fichier supprimé.");
    }

    static Review takeReview() {
        Review request = pending;
        pending = null;
        return request != null && request.expiresAt > SystemClock.elapsedRealtime() ? request : null;
    }
}
