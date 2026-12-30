package com.chk.agentbrowser;

import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.util.Base64;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.PixelCopy;
import android.view.SurfaceView;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.json.JSONObject;
import org.json.JSONArray;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

/**
 * Real GLB files, embedded PNG textures, a glTF animation and native GPU pixels.
 * No network, renderer mock, fake success acknowledgement or user-file mutation.
 */
@RunWith(AndroidJUnit4.class)
public final class GlbViewerIntegrationTest {
    private final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
    private final Context app = instrumentation.getTargetContext();
    private boolean savedSuccessfulFrame;

    @Test public void offscreenAnimationWhileAndroidSettingsKeepsFocus() throws Exception {
        File file = File.createTempFile("glb-offscreen-", ".glb", app.getCacheDir());
        String settingsPackage = "";
        try {
            write(file, texturedAnimatedGlb());
            String original = WorkspaceTransfer.hash(file);
            String opened = shell("am start -W -a android.settings.SETTINGS");
            assertTrue("Android Settings not launched", opened.contains("Status: ok"));
            long until = SystemClock.elapsedRealtime() + 5000;
            do {
                SystemClock.sleep(100);
                String foreground = foregroundPackage();
                if (!foreground.isEmpty() && !app.getPackageName().equals(foreground)
                        && opened.contains(foreground + "/")) {
                    settingsPackage = foreground;
                    break;
                }
            } while (SystemClock.elapsedRealtime() < until);
            assertFalse("Expected Settings in foreground", settingsPackage.isEmpty());
            JSONObject args = new JSONObject().put("width", 384).put("height", 320)
                    .put("test_animation", true).put("yaw", 12).put("pitch", 5).put("zoom", 1.1);
            JSONObject first = GlbOffscreen.render(app, file, args);
            assertEquals(settingsPackage, foregroundPackage());
            assertEquals("Translation test", first.getJSONArray("animation_names").getString(0));
            assertTrue(first.getBoolean("animation_verified"));
            assertTrue(first.getInt("animation_changed_pixels") > 1000);
            Pixels left = offscreenProof(first, "offscreen-0");
            JSONObject second = GlbOffscreen.render(app, file, args.put("test_animation", false).put("time_s", 1));
            assertEquals(settingsPackage, foregroundPackage());
            Pixels right = offscreenProof(second, "offscreen-1");
            assertTrue("Expected translation between t=0 and t=1", right.centerX() > left.centerX() + 20);
            assertEquals(original, WorkspaceTransfer.hash(file));
        } finally {
            file.delete();
            if (!settingsPackage.isEmpty() && settingsPackage.equals(foregroundPackage())) {
                shell("input keyevent KEYCODE_BACK");
            }
        }
    }

    private String foregroundPackage() {
        AccessibilityNodeInfo root = instrumentation.getUiAutomation().getRootInActiveWindow();
        if (root == null) return "";
        try { return root.getPackageName() == null ? "" : root.getPackageName().toString(); }
        finally { root.recycle(); }
    }

    private Pixels offscreenProof(JSONObject result, String name) throws Exception {
        assertTrue(result.getBoolean("render_verified"));
        byte[] jpeg = Base64.decode(result.getString("jpeg_base64"), Base64.NO_WRAP);
        assertTrue(jpeg.length > 0 && jpeg.length <= 125000);
        Bitmap decoded = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length);
        assertNotNull(decoded);
        try {
            assertEquals(384, decoded.getWidth());
            assertEquals(320, decoded.getHeight());
            Pixels pixels = new Pixels(decoded);
            assertTrue("Embedded texture lost", pixels.red > 100 && pixels.green > 100);
            File dir = new File(app.getCacheDir(), "glb-proof");
            assertTrue(dir.isDirectory() || dir.mkdirs());
            write(new File(dir, name + ".jpg"), jpeg);
            result.remove("jpeg_base64");
            write(new File(dir, name + ".json"), result.toString(2).getBytes(StandardCharsets.UTF_8));
            return pixels;
        } finally { decoded.recycle(); }
    }

    @Test public void contentDetectionAndSharingMimeRecognizeGlb() throws Exception {
        assertEscapedJsonNormalizationPreservesMeaning();
        assertTextureColorClassification();
        WorkspaceStore store = new WorkspaceStore(app);
        String path = "glb-detect-" + UUID.randomUUID() + ".GLB";
        String renamed = path + ".bin";
        File file = store.file(path), binary = store.file(renamed);
        try {
            write(file, texturedAnimatedGlb());
            String hash = WorkspaceTransfer.hash(file);
            JSONObject detected = FileFormats.detect(app, path);
            assertEquals("glb", detected.getString("format"));
            assertEquals("model", detected.getString("kind"));
            assertEquals("model/gltf-binary", detected.getString("mime_type"));
            assertEquals("model/gltf-binary", store.mime(path));
            assertFalse(detected.getBoolean("editable"));
            assertFalse(detected.optString("warning").contains("pas de moteur 3D"));
            assertEquals(hash, WorkspaceTransfer.hash(file));

            assertTrue(file.renameTo(binary));
            // A renamed extension does not hide a genuine GLB header.
            JSONObject byContent = FileFormats.detect(app, renamed);
            assertEquals("glb", byContent.getString("format"));
            assertEquals("model/gltf-binary", byContent.getString("mime_type"));
            assertEquals(hash, WorkspaceTransfer.hash(binary));
        } finally {
            file.delete();
            binary.delete();
        }
    }

    @Test public void fileTapRendersTexturesAnimatesPausesAndReopensWithoutChangingSource() throws Exception {
        WorkspaceStore store = new WorkspaceStore(app);
        String folder = "GLB test " + UUID.randomUUID();
        store.mkdir(folder);
        String path = folder + "/Krazek modele.GLb";
        String renamedPath = folder + "/Krazek modele.bin";
        File source = store.file(path), renamed = store.file(renamedPath);
        GlbViewerActivity viewer = null;
        try {
            write(source, texturedAnimatedGlb());
            String originalHash = WorkspaceTransfer.hash(source);
            // This is the same generic entry point used by CHK's Files cards.
            viewer = openThroughFileReader(path);
            awaitReady(viewer);
            GlbViewerActivity first = viewer;
            AtomicInteger count = new AtomicInteger();
            instrumentation.runOnMainSync(() -> count.set(first.getAnimationCount()));
            assertEquals("The embedded glTF animation is available", 1, count.get());

            instrumentation.runOnMainSync(() -> {
                if (!first.isAnimationPlaying()) first.findViewById(R.id.glb_play_pause).performClick();
                assertTrue("Animation starts from the native control", first.isAnimationPlaying());
            });
            // Both the texture and animation must reach the real display surface.
            double minX = Double.POSITIVE_INFINITY, maxX = Double.NEGATIVE_INFINITY;
            int width = 0;
            for (int i = 0; i < 5; i++) {
                Pixels pixels = capturePixels(first);
                assertTexture(pixels);
                width = pixels.width;
                minX = Math.min(minX, pixels.centerX());
                maxX = Math.max(maxX, pixels.centerX());
                if (i < 4) Thread.sleep(350);
            }
            assertTrue("Animation must move real rendered pixels, range=" + (maxX - minX),
                maxX - minX > Math.max(2, width * .008));

            instrumentation.runOnMainSync(() -> {
                if (first.isAnimationPlaying()) first.findViewById(R.id.glb_play_pause).performClick();
                assertFalse("Pause stops animation", first.isAnimationPlaying());
            });
            Thread.sleep(350); // Allow the already-submitted GPU frame to finish.
            Pixels paused = capturePixels(first);
            Thread.sleep(350);
            Pixels stillPaused = capturePixels(first);
            assertTexture(paused);
            assertTexture(stillPaused);
            assertEquals("Pause retains the model and its current pose",
                paused.centerX(), stillPaused.centerX(), 1.5);

            instrumentation.runOnMainSync(() -> first.findViewById(R.id.glb_reset).performClick());
            assertTexture(capturePixels(first));
            assertEquals(originalHash, WorkspaceTransfer.hash(source));
            close(first);
            viewer = null;

            // Recreate JNI resources and route an unknown extension by its real GLB signature.
            assertTrue(source.renameTo(renamed));
            viewer = openThroughFileReader(renamedPath);
            assertNotSame(first, viewer);
            awaitReady(viewer);
            assertTexture(capturePixels(viewer));
            assertEquals("Viewing never rewrites the GLB", originalHash, WorkspaceTransfer.hash(renamed));
        } finally {
            if (viewer != null) close(viewer);
            source.delete();
            renamed.delete();
            store.file(folder).delete();
        }
    }

    @Test public void contentUriOpensStaticEmbeddedModelInsideChk() throws Exception {
        WorkspaceStore store = new WorkspaceStore(app);
        String path = "glb-content-" + UUID.randomUUID() + ".glb";
        File source = store.file(path);
        GlbViewerActivity viewer = null;
        try {
            write(source, texturedGlb(false));
            String hash = WorkspaceTransfer.hash(source);
            Intent open = new Intent(Intent.ACTION_VIEW, store.uri(path), app, GlbViewerActivity.class)
                .setDataAndType(store.uri(path), "model/gltf-binary")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_GRANT_READ_URI_PERMISSION);
            viewer = (GlbViewerActivity) instrumentation.startActivitySync(open);
            awaitReady(viewer);
            assertTexture(capturePixels(viewer));
            assertNativeAgentCapture();
            GlbViewerActivity staticViewer = viewer;
            instrumentation.runOnMainSync(() -> {
                assertEquals(0, staticViewer.getAnimationCount());
                assertFalse(staticViewer.isAnimationPlaying());
                assertFalse("A static GLB has no pretend playback", staticViewer.findViewById(R.id.glb_play_pause).isEnabled());
            });
            assertEquals(hash, WorkspaceTransfer.hash(source));
        } finally {
            if (viewer != null) close(viewer);
            source.delete();
        }
    }

    @Test public void truncatedGlbShowsErrorAndDoesNotAcknowledgeAVisibleModel() throws Exception {
        WorkspaceStore store = new WorkspaceStore(app);
        String path = "glb-truncated-" + UUID.randomUUID() + ".glb";
        File source = store.file(path);
        GlbViewerActivity viewer = null;
        Instrumentation.ActivityMonitor monitor = instrumentation.addMonitor(
            GlbViewerActivity.class.getName(), null, false);
        CountDownLatch completed = new CountDownLatch(1);
        AtomicBoolean accepted = new AtomicBoolean(true);
        AtomicReference<String> response = new AtomicReference<>("");
        try {
            byte[] valid = texturedAnimatedGlb();
            byte[] truncated = java.util.Arrays.copyOf(valid, 32);
            write(source, truncated);
            String hash = WorkspaceTransfer.hash(source);
            FileOpenRequests.open(app, path, (ok, detail) -> {
                accepted.set(ok);
                response.set(detail);
                completed.countDown();
            });
            viewer = (GlbViewerActivity) monitor.waitForActivityWithTimeout(15000);
            assertNotNull("GLB errors stay inside the dedicated viewer", viewer);
            assertTrue("The failed open is answered, not left pending", completed.await(30, TimeUnit.SECONDS));
            assertFalse("A failed GLB load must not report opened/visible success: " + response.get(), accepted.get());
            GlbViewerActivity failed = viewer;
            instrumentation.runOnMainSync(() -> {
                assertFalse(failed.isModelReady());
                assertNotNull(failed.getLoadError());
                assertFalse("A readable error is displayed", failed.getLoadError().trim().isEmpty());
            });
            assertEquals(hash, WorkspaceTransfer.hash(source));
        } finally {
            instrumentation.removeMonitor(monitor);
            if (viewer != null) close(viewer);
            source.delete();
        }
    }

    private GlbViewerActivity openThroughFileReader(String path) {
        Instrumentation.ActivityMonitor monitor = instrumentation.addMonitor(
            GlbViewerActivity.class.getName(), null, false);
        try {
            instrumentation.runOnMainSync(() -> app.startActivity(new Intent(app, FileViewerActivity.class)
                .putExtra("path", path).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)));
            GlbViewerActivity opened = (GlbViewerActivity) monitor.waitForActivityWithTimeout(15000);
            assertNotNull("A file tap must open the native GLB viewer instead of hexadecimal text", opened);
            return opened;
        } finally {
            instrumentation.removeMonitor(monitor);
        }
    }

    private void awaitReady(GlbViewerActivity viewer) throws Exception {
        long deadline = SystemClock.elapsedRealtime() + 60000;
        AtomicBoolean ready = new AtomicBoolean();
        AtomicReference<String> error = new AtomicReference<>("");
        while (SystemClock.elapsedRealtime() < deadline) {
            instrumentation.runOnMainSync(() -> {
                ready.set(viewer.isModelReady());
                error.set(viewer.getLoadError());
            });
            if (ready.get()) return;
            if (error.get() != null && !error.get().isEmpty()) fail("Native GLB load failed: " + error.get());
            Thread.sleep(100);
        }
        fail("The GLB never reached its first rendered frame");
    }

    private void close(GlbViewerActivity viewer) throws Exception {
        instrumentation.runOnMainSync(viewer::finish);
        long deadline = SystemClock.elapsedRealtime() + 10000;
        AtomicBoolean destroyed = new AtomicBoolean();
        while (SystemClock.elapsedRealtime() < deadline) {
            instrumentation.runOnMainSync(() -> destroyed.set(viewer.isDestroyed()));
            if (destroyed.get()) return;
            Thread.sleep(50);
        }
        fail("The GLB Activity did not release its lifecycle after closing");
    }

    private Pixels capturePixels(GlbViewerActivity viewer) throws Exception {
        AtomicReference<SurfaceView> surface = new AtomicReference<>();
        AtomicInteger width = new AtomicInteger(), height = new AtomicInteger();
        instrumentation.runOnMainSync(() -> {
            SurfaceView found = viewer.findViewById(R.id.glb_surface);
            assertNotNull("Native 3D surface exists", found);
            surface.set(found);
            width.set(found.getWidth());
            height.set(found.getHeight());
        });
        assertTrue("Native surface has a visible viewport", width.get() > 0 && height.get() > 0);
        Bitmap frame = Bitmap.createBitmap(width.get(), height.get(), Bitmap.Config.ARGB_8888);
        try {
            AtomicInteger status = new AtomicInteger(-1);
            Pixels latest = null;
            for (int attempt = 0; attempt < 30; attempt++) {
                CountDownLatch copied = new CountDownLatch(1);
                instrumentation.runOnMainSync(() -> PixelCopy.request(surface.get(), frame,
                    result -> { status.set(result); copied.countDown(); }, new Handler(Looper.getMainLooper())));
                assertTrue("PixelCopy returned a result", copied.await(10, TimeUnit.SECONDS));
                if (status.get() == PixelCopy.SUCCESS) {
                    latest = new Pixels(frame);
                    // A submitted first frame can precede SurfaceFlinger's presentation.
                    if (latest.red > 15 && latest.green > 15) {
                        if (!savedSuccessfulFrame) {
                            savedSuccessfulFrame = true;
                            saveProof(viewer, frame, latest, status.get(), "rendered");
                        }
                        return latest;
                    }
                }
                Thread.sleep(100);
            }
            String proof = saveProof(viewer, frame, latest, status.get(), "failed");
            fail("Native surface never displayed the embedded texture: PixelCopy=" + status.get()
                + ", red=" + (latest == null ? 0 : latest.red) + ", green=" + (latest == null ? 0 : latest.green)
                + "; " + proof);
            return null;
        } finally {
            frame.recycle();
        }
    }

    private void assertNativeAgentCapture() throws Exception {
        AgentClient client = AgentClient.get(app);
        android.content.SharedPreferences prefs = app.getSharedPreferences("browser_mcp_v1", Context.MODE_PRIVATE);
        boolean wasPresent = prefs.contains("preview_allowed");
        boolean previous = client.isPreviewAllowed();
        JSONObject request = new JSONObject().put("target", "native").put("capture", true);
        CountDownLatch completed = new CountDownLatch(1);
        AtomicReference<String> response = new AtomicReference<>();
        AtomicBoolean success = new AtomicBoolean();
        try {
            client.setPreviewAllowed(true);
            instrumentation.runOnMainSync(() -> AgentVision.execute(app, null, request, (ok, data) -> {
                success.set(ok);
                response.set(data);
                completed.countDown();
            }));
            assertTrue("AgentVision timed out", completed.await(10, TimeUnit.SECONDS));
        } finally {
            if (wasPresent) client.setPreviewAllowed(previous);
            else prefs.edit().remove("preview_allowed").apply();
        }
        assertTrue(success.get() ? "" : response.get(), success.get());
        JSONObject info = new JSONObject(response.get());
        assertEquals("glb_surface_pixelcopy", info.getString("capture_source"));
        assertTrue(info.getBoolean("render_verified"));
        byte[] jpeg = Base64.decode(info.getString("jpeg_base64"), Base64.NO_WRAP);
        Bitmap captured = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length);
        assertNotNull("Native preview is not a readable JPEG", captured);
        try {
            Pixels pixels = new Pixels(captured);
            assertTexture(pixels);
            assertTrue("The captured surface must contain the textured model, not just controls.",
                    pixels.red > pixels.samples / 100 && pixels.green > pixels.samples / 100);
        } finally { captured.recycle(); }
    }

    private static void assertTexture(Pixels pixels) {
        assertTrue("Embedded red texture must be rendered, samples=" + pixels.red, pixels.red > 15);
        assertTrue("Embedded green texture must be rendered, samples=" + pixels.green, pixels.green > 15);
    }

    /** Preserve only synthetic test content, before Gradle uninstalls the instrumentation APK. */
    private String saveProof(GlbViewerActivity viewer, Bitmap frame, Pixels pixels, int copyCode, String outcome) {
        String base = "glb-" + outcome + "-" + System.currentTimeMillis();
        try {
            JSONObject detail = pixels == null ? new JSONObject() : pixels.stats();
            detail.put("pixelCopy", copyCode).put("outcome", outcome);
            instrumentation.runOnMainSync(() -> {
                try {
                    detail.put("ready", viewer.isModelReady()).put("animations", viewer.getAnimationCount())
                        .put("playing", viewer.isAnimationPlaying()).put("error", viewer.getLoadError());
                    detail.put("uiStatus", ((android.widget.TextView) viewer.findViewById(R.id.glb_status)).getText().toString());
                    Object renderer = field(viewer, "renderer");
                    if (renderer != null) {
                        for (String name : new String[]{"width", "height", "radius", "distance", "fittedDistance", "yaw", "pitch", "ready", "loading", "firstFrameDelivered"})
                            detail.put("renderer_" + name, field(renderer, name));
                        com.google.android.filament.Scene scene = (com.google.android.filament.Scene) field(renderer, "scene");
                        detail.put("sceneEntities", scene.getEntityCount()).put("sceneRenderables", scene.getRenderableCount());
                        com.google.android.filament.View view = (com.google.android.filament.View) field(renderer, "view");
                        com.google.android.filament.Viewport viewport = view.getViewport();
                        detail.put("viewport", new JSONArray().put(viewport.left).put(viewport.bottom).put(viewport.width).put(viewport.height));
                        detail.put("postProcessing", view.isPostProcessingEnabled()).put("visibleLayers", view.getVisibleLayers());
                        com.google.android.filament.Camera camera = (com.google.android.filament.Camera) field(renderer, "camera");
                        detail.put("cameraModelMatrix", doubleArray(camera.getModelMatrix(new double[16])));
                        detail.put("cameraViewMatrix", doubleArray(camera.getViewMatrix(new double[16])));
                        detail.put("cameraProjectionMatrix", doubleArray(camera.getProjectionMatrix(new double[16])));
                        com.google.android.filament.Renderer gpu = (com.google.android.filament.Renderer) field(renderer, "renderer");
                        detail.put("clearColor", doubleArray(gpu.getClearOptions().clearColor)).put("clearEnabled", gpu.getClearOptions().clear);
                        com.google.android.filament.Engine engine = (com.google.android.filament.Engine) field(renderer, "engine");
                        com.google.android.filament.gltfio.FilamentAsset asset = (com.google.android.filament.gltfio.FilamentAsset) field(renderer, "asset");
                        com.google.android.filament.TransformManager transforms = engine.getTransformManager();
                        detail.put("rootWorldMatrix", floatArray(transforms.getWorldTransform(transforms.getInstance(asset.getRoot()), new float[16])));
                        detail.put("bboxCenter", floatArray(asset.getBoundingBox().getCenter()));
                        detail.put("bboxHalfExtent", floatArray(asset.getBoundingBox().getHalfExtent()));
                        JSONArray entities = new JSONArray();
                        for (int entity : asset.getRenderableEntities()) {
                            if (entities.length() >= 4) break;
                            entities.put(new JSONObject().put("id", entity).put("worldMatrix",
                                floatArray(transforms.getWorldTransform(transforms.getInstance(entity), new float[16]))));
                        }
                        detail.put("renderables", entities);
                    }
                } catch (Exception problem) {
                    try { detail.put("rendererDiagnosticError", problem.toString()); } catch (Exception ignored) { }
                }
            });
            File cache = new File(app.getCacheDir(), "glb-proof");
            if (!cache.isDirectory() && !cache.mkdirs()) throw new java.io.IOException("Cannot create proof cache");
            File image = new File(cache, base + ".png");
            try (FileOutputStream out = new FileOutputStream(image)) {
                if (!frame.compress(Bitmap.CompressFormat.PNG, 100, out)) throw new java.io.IOException("PNG encoding failed");
            }
            File screenImage = new File(cache, base + "-screen.png");
            Bitmap screen = instrumentation.getUiAutomation().takeScreenshot();
            if (screen != null) {
                try (FileOutputStream out = new FileOutputStream(screenImage)) {
                    screen.compress(Bitmap.CompressFormat.PNG, 100, out);
                } finally { screen.recycle(); }
            }
            // Preserve the actual screen first. Diagnostics run only after the displayed-pixel
            // check failed, and neither diagnostic image can satisfy or weaken that assertion.
            File nativeImage = null, nativeNoPostImage = null;
            if ("failed".equals(outcome)) {
                nativeImage = captureNativeProof(viewer, cache, base, detail, false);
                nativeNoPostImage = captureNativeProof(viewer, cache, base, detail, true);
            }
            File json = new File(cache, base + ".json");
            write(json, detail.toString(2).getBytes(StandardCharsets.UTF_8));
            android.util.Log.i("CHKGlbTest", detail.toString());
            File fixture = new File(cache, base + ".glb");
            String path = viewer.getIntent().getStringExtra("path");
            try (InputStream input = path == null
                    ? app.getContentResolver().openInputStream(viewer.getIntent().getData())
                    : new FileInputStream(new WorkspaceStore(app).file(path));
                 FileOutputStream output = new FileOutputStream(fixture)) {
                if (input == null) throw new java.io.IOException("Synthetic GLB unavailable");
                copy(input, output);
            }
            File exported = new File(app.getExternalFilesDir(null), "glb-proof");
            if (!exported.isDirectory() && !exported.mkdirs()) throw new java.io.IOException("Cannot create proof export");
            // UiAutomation executes an argv command, not shell text: quotes would be literal.
            // Only our generated, space-free Android paths enter these commands.
            if (!exported.getAbsolutePath().matches("/[A-Za-z0-9_./-]+"))
                throw new java.io.IOException("Unexpected proof export path");
            shell("mkdir -p /data/local/tmp/chk-glb-proof");
            for (File source : new File[]{image, screenImage, json, fixture, nativeImage, nativeNoPostImage}) {
                if (source == null || !source.isFile()) continue;
                File externalCopy = new File(exported, source.getName());
                try (InputStream in = new FileInputStream(source);
                     FileOutputStream out = new FileOutputStream(externalCopy)) { copy(in, out); }
                String destination = "/data/local/tmp/chk-glb-proof/" + source.getName();
                shell("cp " + externalCopy.getAbsolutePath() + " " + destination);
                String actualBytes = shell("stat -c %s " + destination).trim();
                if (!Long.toString(source.length()).equals(actualBytes))
                    throw new java.io.IOException("Proof copy not verified: " + source.getName()
                        + ", expected=" + source.length() + ", actual=" + actualBytes);
            }
            return "proof=" + base + ", RGB=" + detail.opt("minRGB") + ".." + detail.opt("maxRGB")
                + ", center=" + detail.optString("centerARGB") + ", export=verified";
        } catch (Exception problem) {
            android.util.Log.e("CHKGlbTest", "Proof export failed", problem);
            return "proof export failed: " + problem;
        }
    }

    /** Read the real framebuffer to distinguish rendering from SurfaceFlinger/PixelCopy failures. */
    private File captureNativeProof(GlbViewerActivity viewer, File cache, String base,
                                    JSONObject detail, boolean disablePostProcessing) {
        String key = disablePostProcessing ? "nativeWithoutPostProcessing" : "nativeFramebuffer";
        AtomicReference<GlbRenderer> owner = new AtomicReference<>();
        AtomicReference<com.google.android.filament.Renderer> gpu = new AtomicReference<>();
        AtomicReference<com.google.android.filament.View> view = new AtomicReference<>();
        AtomicReference<com.google.android.filament.SwapChain> swapChain = new AtomicReference<>();
        AtomicReference<ByteBuffer> bytes = new AtomicReference<>();
        AtomicReference<Throwable> problem = new AtomicReference<>();
        AtomicInteger width = new AtomicInteger(), height = new AtomicInteger();
        AtomicBoolean wasResumed = new AtomicBoolean(), hadPostProcessing = new AtomicBoolean();
        AtomicBoolean initialized = new AtomicBoolean(), submitted = new AtomicBoolean();
        CountDownLatch copied = new CountDownLatch(1);
        try {
            instrumentation.runOnMainSync(() -> {
                try {
                    owner.set((GlbRenderer) field(viewer, "renderer"));
                    if (owner.get() == null) throw new IllegalStateException("No native renderer");
                    gpu.set((com.google.android.filament.Renderer) field(owner.get(), "renderer"));
                    view.set((com.google.android.filament.View) field(owner.get(), "view"));
                    swapChain.set((com.google.android.filament.SwapChain) field(owner.get(), "swapChain"));
                    wasResumed.set((Boolean) field(owner.get(), "resumed"));
                    hadPostProcessing.set(view.get().isPostProcessingEnabled());
                    com.google.android.filament.Viewport viewport = view.get().getViewport();
                    width.set(viewport.width); height.set(viewport.height);
                    if (width.get() <= 0 || height.get() <= 0 || swapChain.get() == null)
                        throw new IllegalStateException("No native viewport or swap chain");
                    bytes.set(ByteBuffer.allocateDirect(width.get() * height.get() * 4));
                    owner.get().pause();
                    initialized.set(true);
                    if (disablePostProcessing) view.get().setPostProcessingEnabled(false);
                } catch (Exception | LinkageError error) { problem.set(error); }
            });
            for (int attempt = 0; attempt < 10 && !submitted.get() && problem.get() == null; attempt++) {
                instrumentation.runOnMainSync(() -> {
                    boolean begun = false;
                    try {
                        if (!gpu.get().beginFrame(swapChain.get(), System.nanoTime())) return;
                        begun = true;
                        gpu.get().render(view.get());
                        com.google.android.filament.Texture.PixelBufferDescriptor pixels =
                            new com.google.android.filament.Texture.PixelBufferDescriptor(bytes.get(),
                                com.google.android.filament.Texture.Format.RGBA,
                                com.google.android.filament.Texture.Type.UBYTE,
                                1, 0, 0, 0, new Handler(Looper.getMainLooper()), copied::countDown);
                        gpu.get().readPixels(0, 0, width.get(), height.get(), pixels);
                        gpu.get().endFrame();
                        begun = false;
                        submitted.set(true);
                    } catch (Exception | LinkageError error) { problem.set(error); }
                    finally {
                        if (begun) {
                            try { gpu.get().endFrame(); } catch (Exception ignored) { }
                        }
                    }
                });
                if (!submitted.get() && problem.get() == null) Thread.sleep(50);
            }
            if (problem.get() != null) throw new IllegalStateException("Native readback failed", problem.get());
            if (!submitted.get()) throw new IllegalStateException("Native frame submission was skipped");
            if (!copied.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("Native readback timed out");
            int[] colors = new int[width.get() * height.get()];
            ByteBuffer rgba = bytes.get();
            for (int y = 0; y < height.get(); y++) {
                for (int x = 0; x < width.get(); x++) {
                    int offset = (y * width.get() + x) * 4;
                    colors[(height.get() - 1 - y) * width.get() + x] = Color.argb(
                        rgba.get(offset + 3) & 255, rgba.get(offset) & 255,
                        rgba.get(offset + 1) & 255, rgba.get(offset + 2) & 255);
                }
            }
            Bitmap bitmap = Bitmap.createBitmap(colors, width.get(), height.get(), Bitmap.Config.ARGB_8888);
            File image = new File(cache, base + (disablePostProcessing ? "-native-no-post.png" : "-native.png"));
            try {
                detail.put(key, new Pixels(bitmap).stats().put("postProcessing",
                    disablePostProcessing ? false : hadPostProcessing.get()));
                try (FileOutputStream output = new FileOutputStream(image)) {
                    if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, output))
                        throw new java.io.IOException("Native PNG encoding failed");
                }
            } finally { bitmap.recycle(); }
            return image;
        } catch (Exception | LinkageError error) {
            try { detail.put(key + "Error", error.toString()); } catch (Exception ignored) { }
            return null;
        } finally {
            if (initialized.get()) {
                instrumentation.runOnMainSync(() -> {
                    view.get().setPostProcessingEnabled(hadPostProcessing.get());
                    if (wasResumed.get()) owner.get().resume();
                });
            }
        }
    }

    private static Object field(Object owner, String name) throws Exception {
        Field field = owner.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(owner);
    }

    private static JSONArray floatArray(float[] values) throws Exception {
        JSONArray out = new JSONArray();
        for (float value : values) out.put(value);
        return out;
    }

    private static JSONArray doubleArray(double[] values) throws Exception {
        JSONArray out = new JSONArray();
        for (double value : values) out.put(value);
        return out;
    }

    private static void assertEscapedJsonNormalizationPreservesMeaning() throws Exception {
        String original = "{\"mimeType\":\"image\\/png\",\"uri\":\"data:image\\/png;base64,ABCD\\/EF==\","
            + "\"literal\":\"keep\\\\/literal\",\"quote\":\"a\\\"b\",\"unicode\":\"\\u002f\"}";
        byte[] bytes = original.getBytes(StandardCharsets.UTF_8);
        int length = bytes.length;
        JSONObject before = new JSONObject(original);
        assertTrue("Escaped slashes need normalization for the native parser", GlbDocument.normalizeEscapedSlashes(bytes));
        assertEquals("GLB chunk length remains unchanged", length, bytes.length);
        String normalized = new String(bytes, StandardCharsets.UTF_8);
        assertTrue("Removed escape bytes become legal JSON padding", normalized.endsWith("   "));
        assertTrue(normalized.contains("\"mimeType\":\"image/png\""));
        assertTrue(normalized.contains("data:image/png;base64,ABCD/EF=="));
        assertTrue("Literal backslash followed by slash is not consumed", normalized.contains("keep\\\\/literal"));
        assertTrue("Escaped quote remains escaped", normalized.contains("a\\\"b"));
        assertTrue("Unicode escape is not rewritten", normalized.contains("\\u002f"));
        JSONObject after = new JSONObject(normalized);
        for (String key : new String[]{"mimeType", "uri", "literal", "quote", "unicode"})
            assertEquals("JSON meaning preserved for " + key, before.getString(key), after.getString(key));
        assertFalse("Normalization is idempotent", GlbDocument.normalizeEscapedSlashes(bytes));
    }

    private static void assertTextureColorClassification() {
        Bitmap sample = Bitmap.createBitmap(3, 3, Bitmap.Config.ARGB_8888);
        try {
            sample.eraseColor(Color.RED);
            Pixels red = new Pixels(sample);
            assertEquals("Source red remains distinguishable", 1, red.red);
            assertEquals(0, red.green);
            for (int color : new int[]{Color.GREEN, 0xFF96E457}) {
                sample.eraseColor(color);
                Pixels green = new Pixels(sample);
                assertEquals("Source green and displayed ACES green are recognized", 1, green.green);
                assertEquals(0, green.red);
            }
            for (int color : new int[]{Color.WHITE, 0xFFFEF8EF, Color.GRAY, 0xFF263851,
                    Color.YELLOW, Color.CYAN}) {
                sample.eraseColor(color);
                Pixels other = new Pixels(sample);
                assertEquals("Background or unrelated color is not the embedded texture: "
                    + Integer.toHexString(color), 0, other.red + other.green);
            }
        } finally { sample.recycle(); }
    }

    private static void copy(InputStream input, FileOutputStream output) throws Exception {
        byte[] buffer = new byte[8192];
        int count;
        while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
    }

    private String shell(String command) throws Exception {
        ParcelFileDescriptor descriptor = instrumentation.getUiAutomation().executeShellCommand(command);
        try (InputStream input = new ParcelFileDescriptor.AutoCloseInputStream(descriptor);
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[1024];
            int count;
            while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
            return output.toString("UTF-8");
        }
    }

    private static final class Pixels {
        final int width;
        final int height, center, topLeft, topRight, bottomLeft, bottomRight;
        final int modelCenter;
        int red, green, samples;
        final int[] minRGB = {255,255,255}, maxRGB = {0,0,0};
        final java.util.Map<Integer,Integer> colors = new java.util.HashMap<>();
        long sumX;
        Pixels(Bitmap image) {
            width = image.getWidth();
            height = image.getHeight();
            center = image.getPixel(width / 2, height / 2);
            topLeft = image.getPixel(0,0); topRight = image.getPixel(width-1,0);
            bottomLeft = image.getPixel(0,height-1); bottomRight = image.getPixel(width-1,height-1);
            float[] hsv = new float[3];
            for (int y = 0; y < image.getHeight(); y += 3) {
                for (int x = 0; x < image.getWidth(); x += 3) {
                    int color = image.getPixel(x, y), r = Color.red(color), g = Color.green(color), b = Color.blue(color);
                    samples++;
                    colors.put(color, colors.containsKey(color) ? colors.get(color)+1 : 1);
                    int[] rgb = {r,g,b};
                    for (int channel=0; channel<3; channel++) { minRGB[channel]=Math.min(minRGB[channel],rgb[channel]); maxRGB[channel]=Math.max(maxRGB[channel],rgb[channel]); }
                    if (r > 70 && r > g * 1.6 && r > b * 1.6) { red++; sumX += x; }
                    else {
                        // Filament 1.75's default ACESLegacy maps source green to yellow-green
                        // (#96E457, hue ~93 degrees). Validate its visible hue and saturation,
                        // not unchanged RGB primaries; blue/cream/yellow/cyan remain excluded.
                        Color.colorToHSV(color, hsv);
                        if (hsv[0] >= 85 && hsv[0] <= 155 && hsv[1] >= .45f && hsv[2] >= .30f) {
                            green++; sumX += x;
                        }
                    }
                }
            }
            // The test quad moves horizontally, so the transparent cutout follows its centroid.
            modelCenter = image.getPixel((int) centerX(), height / 2);
        }
        double centerX() { return sumX / (double) Math.max(1, red + green); }
        JSONObject stats() throws Exception {
            java.util.List<java.util.Map.Entry<Integer,Integer>> entries = new java.util.ArrayList<>(colors.entrySet());
            java.util.Collections.sort(entries,(a,b)->Integer.compare(b.getValue(),a.getValue()));
            JSONArray frequent = new JSONArray();
            for (int i=0; i<Math.min(8,entries.size()); i++) frequent.put(new JSONObject()
                .put("ARGB",hex(entries.get(i).getKey())).put("samples",entries.get(i).getValue()));
            return new JSONObject().put("width",width).put("height",height).put("samples",samples)
                .put("redSamples",red).put("greenSamples",green).put("centerX",centerX())
                .put("minRGB",new JSONArray().put(minRGB[0]).put(minRGB[1]).put(minRGB[2]))
                .put("maxRGB",new JSONArray().put(maxRGB[0]).put(maxRGB[1]).put(maxRGB[2]))
                .put("centerARGB",hex(center)).put("cornersARGB",new JSONArray().put(hex(topLeft))
                    .put(hex(topRight)).put(hex(bottomLeft)).put(hex(bottomRight)))
                .put("frequentColors",frequent);
        }
        private static String hex(int color) { return String.format(java.util.Locale.ROOT,"#%08X",color); }
    }

    /** Lossless Meshopt encoding of the fixture's positions, indices and animation keys.
     * Generated with meshoptimizer 0.20, then embedded in the physical BIN chunk.
     * The decoded buffer has no URI and its original accessors must use Meshopt. */
    private static byte[] meshoptGlb(String defect) throws Exception {
        return meshoptGlb(defect, false);
    }

    private static byte[] meshoptGlb(String defect, boolean webp) throws Exception {
        byte[] source = texturedGlb(true, webp);
        ByteBuffer in = ByteBuffer.wrap(source).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        int jsonLength = in.getInt(12);
        JSONObject model = new JSONObject(new String(source, 20, jsonLength, StandardCharsets.UTF_8).trim());
        JSONArray buffers = model.getJSONArray("buffers");
        int binaryLength = in.getInt(20 + jsonLength);
        byte[] bin = java.util.Arrays.copyOfRange(source, 28 + jsonLength, 28 + jsonLength + binaryLength);
        // Keep the remaining attributes and image intact but poison the original
        // position and translation data so only the compressed streams can work.
        java.util.Arrays.fill(bin, 0, 48, (byte) 0);
        java.util.Arrays.fill(bin, 128, 140, (byte) 0);
        java.util.Arrays.fill(bin, 152, 188, (byte) 0);
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        data.write(bin);
        model.getJSONArray("extensionsUsed").put("EXT_meshopt_compression");
        JSONArray required = model.optJSONArray("extensionsRequired");
        if (required == null) required = new JSONArray();
        model.put("extensionsRequired", required.put("EXT_meshopt_compression"));
        buffers.put(new JSONObject().put("byteLength", 96)
                .put("extensions", new JSONObject().put("EXT_meshopt_compression", new JSONObject().put("fallback", true))));
        JSONArray views = model.getJSONArray("bufferViews");
        String[] payloads = {
            "a00000000133000000ffff000000010c000000ff000000000000000000000000000000000000000000000000000080bf000080bf00000000",
            "a0000000013c000000ffff00000000000000000000000000000000000000000000000000000000000000bf0000000000000000",
            "d100040406080400000000"
        };
        for (int i = 0; i < payloads.length; i++) {
            while (data.size() % 4 != 0) data.write(0);
            String encoded = payloads[i];
            int start = data.size();
            for (int b = 0; b < encoded.length(); b += 2)
                data.write(Integer.parseInt(encoded.substring(b, b + 2), 16));
            JSONObject compression = new JSONObject().put("buffer", 0).put("byteOffset", start)
                    .put("byteLength", encoded.length() / 2).put("byteStride", i == 2 ? 2 : 12)
                    .put("count", i == 0 ? 4 : i == 1 ? 3 : 6).put("mode", i == 2 ? "INDICES" : "ATTRIBUTES");
            views.getJSONObject(i == 0 ? 0 : i == 1 ? 5 : 3).put("buffer", 1).put("byteOffset", i == 0 ? 0 : i == 1 ? 48 : 84)
                    .put("extensions", new JSONObject().put("EXT_meshopt_compression", compression));
        }
        buffers.getJSONObject(0).put("byteLength", data.size());
        JSONObject first = views.getJSONObject(0).getJSONObject("extensions").getJSONObject("EXT_meshopt_compression");
        switch (defect) {
            case "not_required": model.remove("extensionsRequired"); break;
            case "missing_compression": views.getJSONObject(0).remove("extensions"); break;
            case "virtual_source": first.put("buffer", 1).put("byteOffset", 0); break;
            case "bad_range": first.put("byteOffset", data.size()); break;
            case "bad_count": first.put("count", 999999999L); break;
            case "bad_filter": first.put("filter","QUATERNION"); break;
            case "bad_mode": first.put("mode","UNKNOWN"); break;
            case "short_fallback": buffers.getJSONObject(1).put("byteLength", 48); break;
        }
        while (data.size() % 4 != 0) data.write(0);
        byte[] json = model.toString().getBytes(StandardCharsets.UTF_8);
        int padded = (json.length + 3) & ~3;
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        littleInt(out, 0x46546c67);
        littleInt(out, 2);
        littleInt(out, 28 + padded + data.size());
        littleInt(out, padded);
        littleInt(out, 0x4e4f534a);
        out.write(json);
        for (int i = json.length; i < padded; i++) out.writeByte(' ');
        littleInt(out, data.size());
        littleInt(out, 0x004e4942);
        out.write(data.toByteArray());
        out.flush();
        return bytes.toByteArray();
    }

    @Test public void meshoptFallbackRendersTexturesAndAnimationOffscreen() throws Exception {
        File file = File.createTempFile("glb-meshopt-", ".glb", app.getCacheDir());
        try {
            write(file, meshoptGlb(""));
            String original = WorkspaceTransfer.hash(file);
            JSONObject args = new JSONObject().put("width",384).put("height",320)
                    .put("test_animation",true);
            JSONObject first = GlbOffscreen.render(app,file,args);
            assertTrue(first.getBoolean("animation_verified"));
            Pixels left = offscreenProof(first, "meshopt-0");
            assertTexture(left);
            JSONObject next = GlbOffscreen.render(app,file,args.put("time_s",1).put("test_animation",false));
            Pixels right = offscreenProof(next, "meshopt-1");
            assertTexture(right);
            assertTrue("La translation animée doit modifier la position du modèle", right.centerX() > left.centerX() + 20);
            assertEquals(original,WorkspaceTransfer.hash(file));
        } finally { file.delete(); }
    }

    @Test public void rejectsInvalidMeshoptBeforeNativeDecoding() throws Exception {
        File file = File.createTempFile("glb-meshopt-invalid-", ".glb", app.getCacheDir());
        try {
            for (String defect : new String[]{"not_required","missing_compression","virtual_source","bad_range",
                    "bad_count","bad_filter","bad_mode","short_fallback"}) {
                write(file, meshoptGlb(defect));
                try (GlbDocument ignored = GlbDocument.readLocal(file)) { fail("Accepted " + defect); }
                catch (java.io.IOException expected) { assertNotNull(expected.getMessage()); }
            }
        } finally { file.delete(); }
    }

    private static void assertMaskedTexture(Pixels pixels) {
        assertTexture(pixels);
        int hole = pixels.modelCenter, background = pixels.topLeft;
        // The hole must show the actual clear color, including after JPEG compression.
        assertTrue("Center of the moving mask must show the background: "
                + Pixels.hex(hole) + " vs " + Pixels.hex(background),
                Math.abs(Color.red(hole) - Color.red(background)) < 20
                && Math.abs(Color.green(hole) - Color.green(background)) < 20
                && Math.abs(Color.blue(hole) - Color.blue(background)) < 20);
    }

    @Test public void fileTapShowsMeshoptWithRequiredWebpMaskOnSurface() throws Exception {
        WorkspaceStore store = new WorkspaceStore(app);
        String path = "glb-webp-" + UUID.randomUUID() + ".glb";
        File file = store.file(path);
        GlbViewerActivity viewer = null;
        try {
            write(file, meshoptGlb("", true));
            String original = WorkspaceTransfer.hash(file);
            viewer = openThroughFileReader(path);
            awaitReady(viewer);
            GlbViewerActivity opened = viewer;
            instrumentation.runOnMainSync(() -> assertEquals(1, opened.getAnimationCount()));
            assertMaskedTexture(capturePixels(viewer));
            close(viewer);
            viewer = null;
            assertEquals(original, WorkspaceTransfer.hash(file));
        } finally {
            if (viewer != null) close(viewer);
            file.delete();
        }
    }

    @Test public void meshoptWebpMaskSurvivesConversionAndMovesOffscreen() throws Exception {
        File file = File.createTempFile("glb-webp-", ".glb", app.getCacheDir());
        try {
            write(file, meshoptGlb("", true));
            String original = WorkspaceTransfer.hash(file);
            try (GlbDocument document = GlbDocument.readLocal(file)) {
                ByteBuffer data = document.content.duplicate().order(java.nio.ByteOrder.LITTLE_ENDIAN);
                assertEquals(data.limit(), data.getInt(8));
                byte[] json = new byte[data.getInt(12)];
                data.position(20);
                data.get(json);
                JSONObject model = new JSONObject(new String(json, StandardCharsets.UTF_8).trim());
                assertFalse("The native loader must not require WebP", model.toString().contains("EXT_texture_webp"));
                assertEquals("MASK", model.getJSONArray("materials").getJSONObject(0).getString("alphaMode"));
                int source = model.getJSONArray("textures").getJSONObject(0).getInt("source");
                JSONObject image = model.getJSONArray("images").getJSONObject(source);
                assertEquals("image/png", image.getString("mimeType"));
                JSONObject view = model.getJSONArray("bufferViews").getJSONObject(image.getInt("bufferView"));
                assertEquals(0, view.getInt("buffer"));
                byte[] png = new byte[view.getInt("byteLength")];
                data.position(28 + json.length + view.optInt("byteOffset", 0));
                data.get(png);
                assertEquals(0x89504e47, ByteBuffer.wrap(png).getInt());
                Bitmap decoded = BitmapFactory.decodeByteArray(png, 0, png.length);
                assertNotNull(decoded);
                try {
                    assertEquals(0, Color.alpha(decoded.getPixel(decoded.getWidth()/2, decoded.getHeight()/2)));
                    assertEquals(255, Color.alpha(decoded.getPixel(0, 0)));
                } finally { decoded.recycle(); }
            }
            JSONObject args = new JSONObject().put("width", 384).put("height", 320).put("test_animation", true);
            JSONObject first = GlbOffscreen.render(app, file, args);
            assertTrue(first.getBoolean("animation_verified"));
            Pixels left = offscreenProof(first, "meshopt-webp-0");
            assertMaskedTexture(left);
            JSONObject next = GlbOffscreen.render(app, file, args.put("test_animation", false).put("time_s", 1));
            Pixels right = offscreenProof(next, "meshopt-webp-1");
            assertMaskedTexture(right);
            assertTrue("Moving texture must shift between frames", right.centerX() > left.centerX() + 20);
            assertEquals(original, WorkspaceTransfer.hash(file));
        } finally { file.delete(); }
    }

    @Test public void corruptRequiredWebpIsRejectedWithoutChangingSource() throws Exception {
        File file = File.createTempFile("glb-bad-webp-", ".glb", app.getCacheDir());
        try {
            byte[] glb = texturedGlb(true, true);
            int jsonLength = ByteBuffer.wrap(glb).order(java.nio.ByteOrder.LITTLE_ENDIAN).getInt(12);
            JSONObject model = new JSONObject(new String(glb, 20, jsonLength, StandardCharsets.UTF_8).trim());
            JSONObject image = model.getJSONArray("bufferViews").getJSONObject(6);
            int start = 28 + jsonLength + image.getInt("byteOffset");
            // Keep the RIFF size and WEBP signature valid. Destroy only the encoded image.
            assertEquals("WEBP", new String(glb, start + 8, 4, StandardCharsets.US_ASCII));
            java.util.Arrays.fill(glb, start + 12, start + image.getInt("byteLength"), (byte) 0);
            write(file, glb);
            String original = WorkspaceTransfer.hash(file);
            try (GlbDocument ignored = GlbDocument.readLocal(file)) { fail("Accepted corrupt WebP"); }
            catch (java.io.IOException expected) { assertNotNull(expected.getMessage()); }
            assertEquals(original, WorkspaceTransfer.hash(file));
        } finally { file.delete(); }
    }

    private static byte[] texturedAnimatedGlb() throws Exception {
        return texturedGlb(true);
    }

    private static byte[] texturedGlb(boolean animated) throws Exception {
        return texturedGlb(animated, false);
    }

    /** Same animated quad, optionally with a mandatory WebP texture and no PNG fallback. */
    private static byte[] texturedGlb(boolean animated, boolean webp) throws Exception {
        ByteArrayOutputStream binaryBytes = new ByteArrayOutputStream();
        DataOutputStream binary = new DataOutputStream(binaryBytes);
        floats(binary, -1,-1,0, 1,-1,0, 1,1,0, -1,1,0); // 0: positions, 48 bytes
        floats(binary, 0,0,1, 0,0,1, 0,0,1, 0,0,1);       // 1: normals, 48 bytes
        floats(binary, 0,1, 1,1, 1,0, 0,0);               // 2: UV, 32 bytes
        for (int index : new int[]{0,1,2,0,2,3}) binary.writeShort(Short.reverseBytes((short) index));
        floats(binary, 0,1,2);                            // 4: key times, 12 bytes
        floats(binary, -.5f,0,0, .5f,0,0, -.5f,0,0);    // 5: animated translation, 36 bytes
        int imageOffset = binaryBytes.size();
        int size = webp ? 32 : 8;
        Bitmap image = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        ByteArrayOutputStream encodedImage = new ByteArrayOutputStream();
        try {
            for (int y = 0; y < size; y++) for (int x = 0; x < size; x++) {
                boolean cutout = webp && x >= 8 && x < 24 && y >= 8 && y < 24;
                image.setPixel(x, y, cutout ? Color.TRANSPARENT : x < size / 2 ? Color.RED : Color.GREEN);
            }
            Bitmap.CompressFormat format = Bitmap.CompressFormat.PNG;
            if (webp) format = android.os.Build.VERSION.SDK_INT >= 30
                    ? Bitmap.CompressFormat.WEBP_LOSSLESS : Bitmap.CompressFormat.WEBP;
            assertTrue(image.compress(format, 100, encodedImage));
        } finally {
            image.recycle();
        }
        binary.write(encodedImage.toByteArray());
        int rawBufferLength = binaryBytes.size();
        while (binaryBytes.size() % 4 != 0) binary.writeByte(0);
        String json = "{\"asset\":{\"version\":\"2.0\",\"generator\":\"CHK native GLB regression fixture\"},"
            + "\"extensionsUsed\":[\"KHR_materials_unlit\"],\"scene\":0,\"scenes\":[{\"nodes\":[0]}],"
            + "\"nodes\":[{\"name\":\"Textured quad\",\"mesh\":0}],"
            + "\"buffers\":[{\"byteLength\":" + rawBufferLength + "}],\"bufferViews\":["
            + "{\"buffer\":0,\"byteOffset\":0,\"byteLength\":48,\"target\":34962},"
            + "{\"buffer\":0,\"byteOffset\":48,\"byteLength\":48,\"target\":34962},"
            + "{\"buffer\":0,\"byteOffset\":96,\"byteLength\":32,\"target\":34962},"
            + "{\"buffer\":0,\"byteOffset\":128,\"byteLength\":12,\"target\":34963},"
            + "{\"buffer\":0,\"byteOffset\":140,\"byteLength\":12},"
            + "{\"buffer\":0,\"byteOffset\":152,\"byteLength\":36},"
            + "{\"buffer\":0,\"byteOffset\":" + imageOffset + ",\"byteLength\":" + encodedImage.size() + "}],"
            + "\"accessors\":["
            + "{\"bufferView\":0,\"componentType\":5126,\"count\":4,\"type\":\"VEC3\",\"min\":[-1,-1,0],\"max\":[1,1,0]},"
            + "{\"bufferView\":1,\"componentType\":5126,\"count\":4,\"type\":\"VEC3\"},"
            + "{\"bufferView\":2,\"componentType\":5126,\"count\":4,\"type\":\"VEC2\"},"
            + "{\"bufferView\":3,\"componentType\":5123,\"count\":6,\"type\":\"SCALAR\"},"
            + "{\"bufferView\":4,\"componentType\":5126,\"count\":3,\"type\":\"SCALAR\",\"min\":[0],\"max\":[2]},"
            + "{\"bufferView\":5,\"componentType\":5126,\"count\":3,\"type\":\"VEC3\"}],"
            + "\"images\":[{\"bufferView\":6,\"mimeType\":\"image/png\"}],"
            + "\"samplers\":[{\"magFilter\":9728,\"minFilter\":9728}],\"textures\":[{\"source\":0,\"sampler\":0}],"
            + "\"materials\":[{\"doubleSided\":true,\"extensions\":{\"KHR_materials_unlit\":{}},"
            + "\"pbrMetallicRoughness\":{\"baseColorTexture\":{\"index\":0},\"metallicFactor\":0,\"roughnessFactor\":1}}],"
            + "\"meshes\":[{\"primitives\":[{\"attributes\":{\"POSITION\":0,\"NORMAL\":1,\"TEXCOORD_0\":2},\"indices\":3,\"material\":0}]}],"
            + "\"animations\":[{\"name\":\"Translation test\",\"samplers\":[{\"input\":4,\"output\":5,\"interpolation\":\"LINEAR\"}],"
            + "\"channels\":[{\"sampler\":0,\"target\":{\"node\":0,\"path\":\"translation\"}}]}]}";
        if (webp) {
            JSONObject model = new JSONObject(json);
            model.getJSONArray("extensionsUsed").put("EXT_texture_webp");
            model.put("extensionsRequired", new JSONArray().put("EXT_texture_webp"));
            model.getJSONArray("images").getJSONObject(0).put("mimeType", "image/webp");
            JSONObject texture = model.getJSONArray("textures").getJSONObject(0);
            texture.remove("source");
            texture.put("extensions", new JSONObject().put("EXT_texture_webp", new JSONObject().put("source", 0)));
            model.getJSONArray("materials").getJSONObject(0).put("alphaMode", "MASK").put("alphaCutoff", 0.5);
            json = model.toString();
        }
        if (!animated) {
            JSONObject staticModel = new JSONObject(json);
            staticModel.remove("animations");
            json = staticModel.toString();
        }
        byte[] jsonBytes = json.getBytes(StandardCharsets.UTF_8);
        int paddedJsonLength = (jsonBytes.length + 3) & ~3;
        ByteArrayOutputStream complete = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(complete);
        littleInt(out, 0x46546c67);
        littleInt(out, 2);
        littleInt(out, 12 + 8 + paddedJsonLength + 8 + binaryBytes.size());
        littleInt(out, paddedJsonLength);
        littleInt(out, 0x4e4f534a);
        out.write(jsonBytes);
        for (int i = jsonBytes.length; i < paddedJsonLength; i++) out.writeByte(' ');
        littleInt(out, binaryBytes.size());
        littleInt(out, 0x004e4942);
        out.write(binaryBytes.toByteArray());
        out.flush();
        return complete.toByteArray();
    }

    private static void floats(DataOutputStream out, float... values) throws Exception {
        for (float value : values) littleInt(out, Float.floatToIntBits(value));
    }

    private static void littleInt(DataOutputStream out, int value) throws Exception {
        out.writeInt(Integer.reverseBytes(value));
    }

    private static void write(File destination, byte[] bytes) throws Exception {
        try (FileOutputStream out = new FileOutputStream(destination)) { out.write(bytes); }
    }
}
