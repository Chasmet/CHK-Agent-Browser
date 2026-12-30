package com.chk.agentbrowser;

import android.content.Context;
import android.graphics.Bitmap;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;

/** Single-flight, bounded previews on a dedicated Filament thread. No UI state is shared. */
final class GlbOffscreen {
    private static final AtomicBoolean ACTIVE = new AtomicBoolean();
    private static final long TIMEOUT_MS = 25_000;
    private static final int MAX_JPEG_BYTES = 125_000;

    private GlbOffscreen() {}

    static JSONObject render(Context app, File file, JSONObject args) throws Exception {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            throw new IllegalStateException("Rendu hors écran demandé sur le fil principal.");
        }
        final Context context = app.getApplicationContext();
        final long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        FutureTask<JSONObject> task = new FutureTask<>(() -> {
            if (!ACTIVE.compareAndSet(false, true)) throw new IOException("Un rendu GLB est déjà en cours.");
            try {
                return preview(context, file, args, deadline);
            } catch (OutOfMemoryError | LinkageError unavailable) {
                throw new IOException("Mémoire ou moteur 3D indisponible sur cet appareil.", unavailable);
            } finally {
                ACTIVE.set(false);
            }
        });
        new Thread(task, "CHK-GLB-offscreen").start();
        try {
            return task.get(TIMEOUT_MS, TimeUnit.MILLISECONDS);
        } catch (TimeoutException timeout) {
            task.cancel(true);
            throw new TimeoutException("Délai du rendu GLB dépassé (25 s).");
        } catch (InterruptedException interrupted) {
            task.cancel(true);
            Thread.currentThread().interrupt();
            throw interrupted;
        } catch (ExecutionException failed) {
            Throwable cause = failed.getCause();
            if (cause instanceof Exception) throw (Exception) cause;
            throw new IOException("Échec du moteur GLB.", cause);
        }
    }

    private static JSONObject preview(Context app, File file, JSONObject args, long deadline) throws Exception {
        int width = integer(args, "width", 640, 64, 1024);
        int height = integer(args, "height", 640, 64, 1024);
        double yaw = number(args, "yaw", 0, -Double.MAX_VALUE, Double.MAX_VALUE) % 360;
        double pitch = number(args, "pitch", 0, -89, 89);
        double zoom = number(args, "zoom", 1, 0.1, 8);
        double time = number(args, "time_s", 0, 0, Double.MAX_VALUE);
        boolean test = args.optBoolean("test_animation", false);
        JSONObject result = new JSONObject().put("source", "filament_offscreen_readpixels")
                .put("width", width).put("height", height).put("yaw", yaw)
                .put("pitch", pitch).put("zoom", zoom);
        int[] frame;
        try (GlbDocument document = GlbDocument.readLocal(file)) {
            GlbRenderer renderer = new GlbRenderer(app, width, height);
            try {
                renderer.loadOffscreen(document.content, yaw, pitch, zoom, deadline);
                document.releaseSourceBuffer();
                int count = renderer.getAnimationCount();
                int index = integer(args, "animation_index", count > 0 ? 0 : -1, -1, count - 1);
                float duration = index == -1 ? 0 : renderer.animationDuration(index);
                time = duration > 0 ? time % duration : 0;
                JSONArray names = new JSONArray();
                for (String name : renderer.animationNames()) names.put(name);
                result.put("animation_count", count).put("animation_names", names)
                        .put("animation_index", index).put("animation_duration_s", duration)
                        .put("time_s", time);
                // Use the identical pipeline without any model entities as the control.
                int[] empty = renderer.offscreenPixels(true, -1, 0, deadline);
                frame = renderer.offscreenPixels(false, index, time, deadline);
                int threshold = Math.max(12, frame.length / 5000);
                int visible = changedPixels(empty, frame);
                boolean verified = visible >= threshold;
                result.put("model_pixels", visible).put("min_model_pixels", threshold)
                        .put("render_verified", verified);
                if (!verified) result.put("render_error", "Aucune géométrie visible confirmée pour cette vue.");
                if (test) {
                    int moved = 0;
                    boolean sampled = duration > 0;
                    boolean animated = false;
                    if (sampled) {
                        double otherTime = (time + duration * 0.37) % duration;
                        int[] other = renderer.offscreenPixels(false, index, otherTime, deadline);
                        int otherVisible = changedPixels(empty, other);
                        moved = changedPixels(frame, other);
                        animated = verified && otherVisible >= threshold && moved >= threshold;
                        result.put("animation_second_time_s", otherTime)
                                .put("animation_second_model_pixels", otherVisible);
                    }
                    result.put("animation_tested", sampled).put("animation_verified", animated)
                            .put("animation_changed_pixels", moved);
                }
            } finally {
                renderer.destroy();
            }
        }
        return result.put("jpeg_base64", jpeg(frame, width, height));
    }

    // Ignore alpha and small per-channel differences due to GPU rounding.
    static int changedPixels(int[] left, int[] right) {
        if (left.length != right.length) throw new IllegalArgumentException("Images de tailles différentes.");
        int changed = 0;
        for (int i = 0; i < left.length; i++) {
            int a = left[i], b = right[i];
            if (Math.abs((a & 255) - (b & 255)) > 8
                    || Math.abs(((a >> 8) & 255) - ((b >> 8) & 255)) > 8
                    || Math.abs(((a >> 16) & 255) - ((b >> 16) & 255)) > 8) changed++;
        }
        return changed;
    }

    private static String jpeg(int[] pixels, int width, int height) throws IOException {
        Bitmap image = Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888);
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            for (int quality : new int[]{88, 72, 54, 35, 18, 8, 3}) {
                out.reset();
                if (image.compress(Bitmap.CompressFormat.JPEG, quality, out) && out.size() <= MAX_JPEG_BYTES) {
                    return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP);
                }
            }
            throw new IOException("Aperçu GLB trop volumineux. Réduis la résolution.");
        } finally {
            image.recycle();
        }
    }

    private static double number(JSONObject args, String key, double fallback, double min, double max)
            throws JSONException {
        if (!args.has(key)) return fallback;
        double value = args.getDouble(key);
        if (!(value >= min && value <= max)) throw new IllegalArgumentException("Valeur GLB invalide pour " + key);
        return value;
    }

    private static int integer(JSONObject args, String key, int fallback, int min, int max) throws JSONException {
        double value = number(args, key, fallback, min, max);
        if (value != (int) value) throw new IllegalArgumentException("Entier requis pour " + key);
        return (int) value;
    }
}
