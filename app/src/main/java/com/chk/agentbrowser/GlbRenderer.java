package com.chk.agentbrowser;

import android.app.ActivityManager;
import android.content.Context;
import android.content.pm.ConfigurationInfo;
import android.graphics.Bitmap;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Choreographer;
import android.view.PixelCopy;
import android.view.Surface;
import android.view.SurfaceView;

import com.google.android.filament.Box;
import com.google.android.filament.Camera;
import com.google.android.filament.Engine;
import com.google.android.filament.EntityManager;
import com.google.android.filament.Fence;
import com.google.android.filament.IndirectLight;
import com.google.android.filament.LightManager;
import com.google.android.filament.RenderableManager;
import com.google.android.filament.Renderer;
import com.google.android.filament.Scene;
import com.google.android.filament.SwapChain;
import com.google.android.filament.SwapChainFlags;
import com.google.android.filament.Texture;
import com.google.android.filament.TransformManager;
import com.google.android.filament.View;
import com.google.android.filament.Viewport;
import com.google.android.filament.android.DisplayHelper;
import com.google.android.filament.android.UiHelper;
import com.google.android.filament.gltfio.Animator;
import com.google.android.filament.gltfio.AssetLoader;
import com.google.android.filament.gltfio.FilamentAsset;
import com.google.android.filament.gltfio.Gltfio;
import com.google.android.filament.gltfio.ResourceLoader;
import com.google.android.filament.gltfio.UbershaderProvider;

import java.nio.ByteBuffer;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** Each engine belongs exclusively to its creating thread (UI or preview worker). */
final class GlbRenderer implements Choreographer.FrameCallback {
    interface Listener {
        void onProgress(int percent);
        void onModelLoaded(String[] animationNames);
        void onFirstFrame();
        void onError(String message);
    }

    private static final long FRAME_INTERVAL_NS = 33_333_333L;
    private static final int CHECK_SIZE = 160, MAX_FRAME_CHECKS = 7;
    private final SurfaceView surface;
    private final Listener listener;
    private final Handler main;
    private final Choreographer choreographer;
    private Engine engine;
    private Renderer renderer;
    private Scene scene;
    private View view;
    private Camera camera;
    private UiHelper uiHelper;
    private DisplayHelper displayHelper;
    private SwapChain swapChain;
    private UbershaderProvider materials;
    private AssetLoader assetLoader;
    private ResourceLoader resources;
    private FilamentAsset asset;
    private Animator animator;
    private IndirectLight environment;
    private int cameraEntity;
    private final int[] lights = new int[2];
    private int[] modelEntities;
    private float[][] originalTransforms;
    private ByteBuffer sourceBuffer;
    private boolean destroyed, resumed, framePosted, loading, ready;
    private boolean playing, firstFrameRequested, firstFrameDelivered;
    private boolean uniformFrameSeen;
    private int surfaceGeneration, frameChecks;
    private long nextFrameCheck, frameCheckDeadline;
    private int selectedAnimation, animationCount, lastProgress = -1, settleFrames = 6;
    private int width = 1, height = 1;
    private long lastFrameNanos, previousAnimationFrame, activeLoadingNanos;
    private double animationSeconds;
    private double yaw, pitch, radius = 1.0, distance = 4.0, fittedDistance = 4.0;

    GlbRenderer(SurfaceView surface, Listener listener) {
        this(surface.getContext(), surface, listener, 1, 1);
    }

    GlbRenderer(Context app, int w, int h) {
        this(app, null, null, w, h);
    }

    private GlbRenderer(Context context, SurfaceView surface, Listener listener, int initialWidth, int initialHeight) {
        this.main = surface == null ? null : new Handler(Looper.getMainLooper());
        this.choreographer = surface == null ? null : Choreographer.getInstance();
        this.surface = surface;
        this.listener = listener;
        try {
            ActivityManager activityManager = (ActivityManager) context
                    .getSystemService(Context.ACTIVITY_SERVICE);
            ConfigurationInfo configuration = activityManager == null
                    ? null : activityManager.getDeviceConfigurationInfo();
            if (configuration != null && configuration.reqGlEsVersion != 0
                    && configuration.reqGlEsVersion < 0x30000) {
                throw new IllegalStateException("Le lecteur 3D nécessite OpenGL ES 3.0 ou supérieur sur cet appareil.");
            }
            Gltfio.init();
            engine = Engine.create(Engine.Backend.OPENGL);
            renderer = engine.createRenderer();
            scene = engine.createScene();
            cameraEntity = EntityManager.get().create();
            camera = engine.createCamera(cameraEntity);
            camera.setExposure(16.0f, 1.0f / 125.0f, 100.0f);
            view = engine.createView();
            view.setScene(scene);
            view.setCamera(camera);
            view.setAntiAliasing(View.AntiAliasing.FXAA);
            Renderer.ClearOptions clear = new Renderer.ClearOptions();
            clear.clear = true;
            clear.clearColor = new double[] {0.035, 0.055, 0.09, 1.0};
            renderer.setClearOptions(clear);

            materials = new UbershaderProvider(engine);
            assetLoader = new AssetLoader(engine, materials, EntityManager.get());
            resources = new ResourceLoader(engine, true);
            environment = new IndirectLight.Builder()
                    .irradiance(1, new float[] {0.65f, 0.65f, 0.65f})
                    .intensity(30_000.0f).build(engine);
            scene.setIndirectLight(environment);
            addLight(0, -0.5f, -0.8f, -1.0f, 65_000.0f);
            addLight(1, 0.7f, 0.1f, 1.0f, 20_000.0f);

            if (surface == null) {
                width = initialWidth;
                height = initialHeight;
                view.setViewport(new Viewport(0, 0, width, height));
                view.setDithering(View.Dithering.NONE);
                swapChain = engine.createSwapChain(width, height, SwapChainFlags.CONFIG_READABLE);
                resetView();
                return;
            }
            displayHelper = new DisplayHelper(surface.getContext());
            uiHelper = new UiHelper(UiHelper.ContextErrorPolicy.DONT_CHECK);
            uiHelper.setRenderCallback(new UiHelper.RendererCallback() {
                @Override public void onNativeWindowChanged(Surface nativeSurface) {
                    if (destroyed) return;
                    cancelFrameCheck();
                    if (swapChain != null) engine.destroySwapChain(swapChain);
                    swapChain = engine.createSwapChain(nativeSurface);
                    if (surface.getDisplay() != null) displayHelper.attach(renderer, surface.getDisplay());
                    requestRender();
                }

                @Override public void onDetachedFromSurface() {
                    cancelFrameCheck();
                    displayHelper.detach();
                    if (swapChain != null) {
                        engine.destroySwapChain(swapChain);
                        engine.flushAndWait();
                        swapChain = null;
                    }
                }

                @Override public void onResized(int w, int h) {
                    if (destroyed || w <= 0 || h <= 0) return;
                    cancelFrameCheck();
                    double zoom = distance / fittedDistance;
                    width = w;
                    height = h;
                    view.setViewport(new Viewport(0, 0, w, h));
                    updateFit();
                    distance = fittedDistance * zoom;
                    updateCamera();
                    // Match Filament ModelViewer: drain pending GPU frames before the resized
                    // surface receives new buffers. Waiting only for the driver thread is weaker.
                    Fence fence = engine.createFence();
                    try { fence.wait(Fence.Mode.FLUSH, Fence.WAIT_FOR_EVER); }
                    finally { engine.destroyFence(fence); }
                    requestRender();
                }
            });
            uiHelper.attachTo(surface);
        } catch (RuntimeException | LinkageError | OutOfMemoryError error) {
            destroy();
            throw error;
        }
    }

    private void addLight(int index, float x, float y, float z, float intensity) {
        lights[index] = EntityManager.get().create();
        new LightManager.Builder(LightManager.Type.DIRECTIONAL)
                .color(1.0f, 1.0f, 1.0f).intensity(intensity)
                .direction(x, y, z).castShadows(false).build(engine, lights[index]);
        scene.addEntity(lights[index]);
    }

    void load(ByteBuffer content) {
        if (destroyed) return;
        sourceBuffer = content;
        asset = assetLoader.createAsset(content);
        if (asset == null) throw new IllegalArgumentException("Le moteur 3D ne peut pas décoder ce GLB.");
        for (String uri : asset.getResourceUris()) {
            if (!uri.startsWith("data:")) {
                throw new IllegalArgumentException("Ce GLB dépend de fichiers externes. Exporte un GLB avec textures intégrées.");
            }
        }
        if (asset.getRenderableEntities().length == 0) {
            throw new IllegalArgumentException("Ce GLB ne contient aucun objet 3D affichable.");
        }
        normalizeModel();
        modelEntities = asset.getEntities();
        TransformManager transforms = engine.getTransformManager();
        originalTransforms = new float[modelEntities.length][];
        for (int i = 0; i < modelEntities.length; i++) {
            int instance = transforms.getInstance(modelEntities[i]);
            if (instance != 0) originalTransforms[i] = transforms.getTransform(instance, new float[16]);
        }
        if (!resources.asyncBeginLoad(asset)) {
            throw new IllegalArgumentException("Chargement des textures ou de la géométrie impossible.");
        }
        // ResourceLoader creates the native Animator while starting resource loading.
        // Asking earlier caches a null native handle even for a static, otherwise valid GLB.
        animator = asset.getInstance().getAnimator();
        animationCount = animator.getAnimationCount();
        playing = animationCount > 0;
        loading = true;
        activeLoadingNanos = 0;
        requestRender();
    }

    private void normalizeModel() {
        Box bounds = asset.getBoundingBox();
        float[] center = bounds.getCenter();
        float[] extent = bounds.getHalfExtent();
        for (int i = 0; i < 3; i++) {
            if (!finite(center[i]) || !finite(extent[i]) || extent[i] < 0) {
                throw new IllegalArgumentException("Dimensions du modèle 3D invalides.");
            }
        }
        float largest = Math.max(extent[0], Math.max(extent[1], extent[2]));
        if (largest < 0.000001f) throw new IllegalArgumentException("Le modèle 3D est vide ou de taille nulle.");
        float scale = 1.0f / largest;
        float[] transform = new float[] {
                scale, 0, 0, 0, 0, scale, 0, 0, 0, 0, scale, 0,
                -center[0] * scale, -center[1] * scale, -center[2] * scale, 1
        };
        TransformManager manager = engine.getTransformManager();
        manager.setTransform(manager.getInstance(asset.getRoot()), transform);
        radius = Math.max(0.1, Math.sqrt((double) extent[0] * extent[0]
                + (double) extent[1] * extent[1] + (double) extent[2] * extent[2]) * scale);
        resetView();
    }

    private static boolean finite(float number) {
        return !Float.isNaN(number) && !Float.isInfinite(number);
    }

    void resetView() {
        yaw = 0;
        pitch = 0.04;
        updateFit();
        distance = fittedDistance;
        updateCamera();
        requestRender();
    }

    private void updateFit() {
        double halfVertical = Math.toRadians(45.0) / 2.0;
        double halfHorizontal = Math.atan(Math.tan(halfVertical) * width / Math.max(1.0, height));
        fittedDistance = radius * 1.12 / Math.sin(Math.min(halfVertical, halfHorizontal));
    }

    private void updateCamera() {
        if (camera == null) return;
        camera.setProjection(45.0, width / Math.max(1.0, height),
                Math.max(0.002, radius * 0.005), Math.max(100.0, distance + radius * 12.0), Camera.Fov.VERTICAL);
        double horizontal = distance * Math.cos(pitch);
        camera.lookAt(horizontal * Math.sin(yaw), distance * Math.sin(pitch),
                horizontal * Math.cos(yaw), 0, 0, 0, 0, 1, 0);
    }

    void orbit(float dx, float dy) {
        if (destroyed) return;
        yaw -= dx * Math.PI * 2.0 / Math.max(1, width);
        pitch = Math.max(-1.45, Math.min(1.45, pitch + dy * Math.PI / Math.max(1, height)));
        updateCamera();
        requestRender();
    }

    void zoom(float factor) {
        if (destroyed || factor <= 0 || !finite(factor)) return;
        distance = Math.max(radius * 0.25, Math.min(fittedDistance * 12.0, distance / factor));
        updateCamera();
        requestRender();
    }

    void setPlaying(boolean value) {
        playing = value && animationCount > 0;
        previousAnimationFrame = 0;
        requestRender();
    }

    boolean isPlaying() { return playing; }
    int getAnimationCount() { return animationCount; }

    void selectAnimation(int index) {
        if (destroyed || animator == null || index < 0 || index >= animationCount) return;
        selectedAnimation = index;
        animationSeconds = 0;
        previousAnimationFrame = 0;
        TransformManager manager = engine.getTransformManager();
        for (int i = 0; i < modelEntities.length; i++) {
            if (originalTransforms[i] != null) {
                manager.setTransform(manager.getInstance(modelEntities[i]), originalTransforms[i]);
            }
        }
        animator.applyAnimation(index, 0);
        animator.updateBoneMatrices();
        requestRender();
    }

    void resume() {
        if (destroyed) return;
        resumed = true;
        previousAnimationFrame = 0;
        lastFrameNanos = 0;
        requestRender();
    }

    void pause() {
        resumed = false;
        cancelFrameCheck();
        previousAnimationFrame = 0;
        if (framePosted) choreographer.removeFrameCallback(this);
        framePosted = false;
    }

    private void requestRender() {
        settleFrames = Math.max(settleFrames, 6);
        postFrame();
    }

    private void postFrame() {
        if (choreographer != null && !destroyed && resumed && !framePosted) {
            framePosted = true;
            choreographer.postFrameCallback(this);
        }
    }

    // Surface lifecycle, rendering and copy callbacks all run on the UI thread.
    // A copy already submitted to Android must keep its own bitmap until completion.
    private void cancelFrameCheck() {
        surfaceGeneration++;
        firstFrameRequested = uniformFrameSeen = false;
        frameChecks = 0;
        frameCheckDeadline = nextFrameCheck = 0;
    }

    private boolean shouldCheckFrame() {
        if (!ready || firstFrameDelivered) return false;
        long now = SystemClock.uptimeMillis();
        if (frameCheckDeadline == 0) {
            frameCheckDeadline = now + 6500;
            nextFrameCheck = now + 100; // Allow the first textured frame to reach the surface.
        }
        if (now >= frameCheckDeadline || (!firstFrameRequested && frameChecks >= MAX_FRAME_CHECKS)) {
            throw new IllegalStateException(uniformFrameSeen
                    ? "GLB chargé, mais aucune géométrie visible sur la surface 3D."
                    : "Impossible de vérifier l’image de la surface 3D.");
        }
        return !firstFrameRequested && now >= nextFrameCheck && width > 1 && height > 1
                && surface.isShown() && surface.getHolder().getSurface().isValid();
    }

    private void checkedFrame(int generation, int[] pixels) {
        if (destroyed || !resumed || generation != surfaceGeneration || firstFrameDelivered) return;
        firstFrameRequested = false;
        if (pixels != null && surface.isShown() && surface.getHolder().getSurface().isValid()) {
            if (hasVisibleContent(pixels)) {
                firstFrameDelivered = true;
                listener.onFirstFrame();
                return;
            }
            uniformFrameSeen = true;
        }
        nextFrameCheck = SystemClock.uptimeMillis() + 180;
    }

    // Compare the two tails of each RGB channel, ignoring alpha, a few stray pixels
    // and low-amplitude dithering. No assumption about the colour of the corners.
    static boolean hasVisibleContent(int[] pixels) {
        int[] histogram = new int[3 * 256];
        for (int rgb : pixels) {
            histogram[rgb & 255]++;
            histogram[256 + ((rgb >>> 8) & 255)]++;
            histogram[512 + ((rgb >>> 16) & 255)]++;
        }
        int trim = Math.max(8, pixels.length / 1600);
        if (pixels.length <= 2 * trim) return false;
        for (int start = 0; start < histogram.length; start += 256) {
            int low = start, high = start + 255, left = trim, right = trim;
            while (histogram[low] <= left) left -= histogram[low++];
            while (histogram[high] <= right) right -= histogram[high--];
            if (high - low > 12) return true;
        }
        return false;
    }

    @android.annotation.TargetApi(24)
    private void checkPresentedSurface() {
        int generation = surfaceGeneration;
        // PixelCopy scales the complete SurfaceView, excluding all controls and overlays.
        int[] rgb = new int[CHECK_SIZE * CHECK_SIZE];
        Bitmap sample = Bitmap.createBitmap(CHECK_SIZE, CHECK_SIZE, Bitmap.Config.ARGB_8888);
        try {
            PixelCopy.request(surface, sample, status -> {
                boolean copied = generation == surfaceGeneration && status == PixelCopy.SUCCESS;
                try {
                    if (copied) sample.getPixels(rgb, 0, CHECK_SIZE, 0, 0, CHECK_SIZE, CHECK_SIZE);
                } finally { sample.recycle(); }
                checkedFrame(generation, copied ? rgb : null);
            }, main);
        } catch (IllegalArgumentException invalidSurface) {
            sample.recycle();
            checkedFrame(generation, null);
        }
    }

    // Android 6 has no PixelCopy. Sample a different band of the framebuffer on each retry.
    private void checkLegacyFrame() {
        int generation = surfaceGeneration;
        int w = Math.min(width, 1024), h = Math.min(height, 24);
        int y = (height - h) * ((frameChecks * 3) % 7) / 6;
        int[] rgb = new int[w * h];
        ByteBuffer rgba = ByteBuffer.allocateDirect(w * h * 4);
        renderer.readPixels((width - w) / 2, y, w, h, new Texture.PixelBufferDescriptor(
                rgba, Texture.Format.RGBA, Texture.Type.UBYTE, 1, 0, 0, 0, main, () -> {
                    if (generation != surfaceGeneration) return;
                    for (int i = 0; i < rgb.length; i++) rgb[i] = rgba.getInt(i * 4) >>> 8;
                    checkedFrame(generation, rgb);
                }));
    }

    @Override public void doFrame(long frameTimeNanos) {
        framePosted = false;
        if (destroyed || !resumed) return;
        if (lastFrameNanos != 0 && frameTimeNanos - lastFrameNanos < FRAME_INTERVAL_NS) {
            postFrame();
            return;
        }
        long delta = lastFrameNanos == 0 ? 0 : frameTimeNanos - lastFrameNanos;
        lastFrameNanos = frameTimeNanos;
        boolean frameBegun = false;
        try {
            if (loading) {
                activeLoadingNanos += Math.min(delta, 250_000_000L);
                if (activeLoadingNanos > 45_000_000_000L) {
                    throw new IllegalStateException("Le chargement 3D a dépassé 45 secondes. Réduis la taille des textures.");
                }
                resources.asyncUpdateLoad();
                int percent = Math.max(0, Math.min(100, Math.round(resources.asyncGetLoadProgress() * 100)));
                if (percent != lastProgress) {
                    lastProgress = percent;
                    listener.onProgress(percent);
                }
                if (resources.asyncGetLoadProgress() >= 1.0f) finishLoading();
            }
            if (ready && animator != null) {
                if (playing && previousAnimationFrame != 0) {
                    animationSeconds += (frameTimeNanos - previousAnimationFrame) / 1_000_000_000.0;
                }
                previousAnimationFrame = playing ? frameTimeNanos : 0;
                if (animationCount > 0) {
                    float duration = animator.getAnimationDuration(selectedAnimation);
                    float time = duration > 0 ? (float) (animationSeconds % duration) : 0;
                    animator.applyAnimation(selectedAnimation, time);
                }
                animator.updateBoneMatrices();
            }
            boolean check = shouldCheckFrame();
            if (uiHelper.isReadyToRender() && swapChain != null && renderer.beginFrame(swapChain, frameTimeNanos)) {
                frameBegun = true;
                renderer.render(view);
                if (check) {
                    firstFrameRequested = true;
                    frameChecks++;
                    if (Build.VERSION.SDK_INT < 24) checkLegacyFrame();
                }
                renderer.endFrame();
                frameBegun = false;
                if (check && Build.VERSION.SDK_INT >= 24) checkPresentedSurface();
                if (settleFrames > 0) settleFrames--;
            }
        } catch (RuntimeException | LinkageError | OutOfMemoryError error) {
            if (frameBegun) {
                try { renderer.endFrame(); } catch (RuntimeException ignored) { }
            }
            pause();
            listener.onError(error instanceof OutOfMemoryError
                    ? "Mémoire insuffisante pour ce modèle. Réduis les textures ou la géométrie."
                    : "Rendu 3D impossible : " + usefulMessage(error));
            return;
        }
        if (loading || playing || settleFrames > 0 || (ready && !firstFrameDelivered)) postFrame();
    }

    private void finishLoading() {
        loading = false;
        asset.releaseSourceData();
        sourceBuffer = null;
        resources.evictResourceData();
        RenderableManager renderables = engine.getRenderableManager();
        // Skinned/morph animation may leave the static glTF AABB; avoid disappearing limbs.
        if (animationCount > 0) {
            for (int entity : asset.getRenderableEntities()) {
                renderables.setCulling(renderables.getInstance(entity), false);
            }
        }
        scene.addEntities(modelEntities);
        ready = true;
        if (listener != null) listener.onModelLoaded(animationNames());
        requestRender();
    }

    String[] animationNames() {
        String[] names = new String[animationCount];
        for (int i = 0; i < animationCount; i++) {
            String name = animator.getAnimationName(i);
            names[i] = name == null || name.trim().isEmpty() ? "Animation " + (i + 1) : name;
        }
        return names;
    }

    private static long remaining(long deadline) throws TimeoutException, InterruptedException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedException("Rendu GLB annulé.");
        long left = deadline - SystemClock.elapsedRealtime();
        if (left <= 0) throw new TimeoutException("Délai du rendu GLB dépassé.");
        return left;
    }

    void loadOffscreen(ByteBuffer data, double yawDegrees, double pitchDegrees, double zoom, long deadline)
            throws InterruptedException, TimeoutException {
        if (surface != null) throw new IllegalStateException("Rendu réservé au moteur hors écran.");
        remaining(deadline);
        load(data);
        while (loading) {
            remaining(deadline);
            resources.asyncUpdateLoad();
            engine.flush();
            if (resources.asyncGetLoadProgress() >= 1.0f) finishLoading();
            else Thread.sleep(8);
        }
        yaw = Math.toRadians(yawDegrees);
        pitch = Math.toRadians(pitchDegrees);
        distance = fittedDistance / zoom;
        updateCamera();
        animator.updateBoneMatrices();
    }

    float animationDuration(int index) {
        if (index < 0 || index >= animationCount) throw new IllegalArgumentException("Animation GLB introuvable.");
        float duration = animator.getAnimationDuration(index);
        if (!finite(duration) || duration < 0) throw new IllegalArgumentException("Durée GLB invalide.");
        return duration;
    }

    // Read the whole framebuffer, including a reference frame with the model hidden.
    // No SurfaceView, display vsync, main-thread callback or running Activity is required.
    int[] offscreenPixels(boolean background, int index, double time, long deadline)
            throws InterruptedException, TimeoutException {
        if (surface != null || !ready) throw new IllegalStateException("Moteur hors écran indisponible.");
        if (background) scene.removeEntities(modelEntities);
        else if (index >= 0) {
            animator.applyAnimation(index, (float) time);
            animator.updateBoneMatrices();
        }
        ByteBuffer pixels = ByteBuffer.allocateDirect(width * height * 4);
        CountDownLatch copied = new CountDownLatch(1);
        Texture.PixelBufferDescriptor descriptor = new Texture.PixelBufferDescriptor(
                pixels, Texture.Format.RGBA, Texture.Type.UBYTE, 1, 0, 0, 0,
                (Executor) Runnable::run, copied::countDown);
        try {
            boolean submitted = false;
            do {
                remaining(deadline);
                if (renderer.beginFrame(swapChain, System.nanoTime())) {
                    try {
                        renderer.render(view);
                        if (!submitted) {
                            renderer.readPixels(0, 0, width, height, descriptor);
                            submitted = true;
                        }
                    } finally {
                        renderer.endFrame();
                    }
                }
                // Drain asynchronous readbacks even on drivers needing another frame.
                engine.flushAndWait(TimeUnit.MILLISECONDS.toNanos(Math.min(100, remaining(deadline))));
            } while (!copied.await(Math.min(12, remaining(deadline)), TimeUnit.MILLISECONDS));
        } finally {
            if (background) scene.addEntities(modelEntities);
        }
        int[] rgb = new int[width * height];
        // A failed driver mapping can still release the descriptor and run its
        // callback. Reject an untouched, zero-filled buffer (including alpha).
        int received = 0;
        pixels.rewind();
        for (int i = 0; i < rgb.length; i++) {
            rgb[i] = 0xff000000 | ((pixels.get() & 255) << 16)
                    | ((pixels.get() & 255) << 8) | (pixels.get() & 255);
            received |= (rgb[i] & 0x00ffffff) | (pixels.get() & 255);
        }
        if (received == 0) throw new IllegalStateException("Lecture GPU vide, aperçu GLB non vérifié.");
        return rgb;
    }

    private static String usefulMessage(Throwable error) {
        String value = error.getMessage();
        return value == null || value.trim().isEmpty() ? error.getClass().getSimpleName() : value;
    }

    void destroy() {
        if (destroyed) return;
        pause();
        destroyed = true;
        if (engine == null) return;
        if (uiHelper != null) uiHelper.detach();
        if (swapChain != null) {
            engine.destroySwapChain(swapChain);
            swapChain = null;
        }
        if (displayHelper != null) displayHelper.detach();
        if (resources != null) resources.asyncCancelLoad();
        if (asset != null) {
            if (modelEntities != null && scene != null) scene.removeEntities(modelEntities);
            assetLoader.destroyAsset(asset);
            asset = null;
        }
        if (resources != null) {
            resources.evictResourceData();
            resources.destroy();
            resources = null;
        }
        if (assetLoader != null) { assetLoader.destroy(); assetLoader = null; }
        if (materials != null) {
            materials.destroyMaterials();
            materials.destroy();
            materials = null;
        }
        if (environment != null) engine.destroyIndirectLight(environment);
        for (int entity : lights) {
            if (entity != 0) {
                engine.destroyEntity(entity);
                EntityManager.get().destroy(entity);
            }
        }
        if (view != null) engine.destroyView(view);
        if (scene != null) engine.destroyScene(scene);
        if (cameraEntity != 0) {
            engine.destroyCameraComponent(cameraEntity);
            EntityManager.get().destroy(cameraEntity);
        }
        if (renderer != null) engine.destroyRenderer(renderer);
        engine.destroy();
        engine = null;
        sourceBuffer = null;
        originalTransforms = null;
        animator = null;
    }
}
