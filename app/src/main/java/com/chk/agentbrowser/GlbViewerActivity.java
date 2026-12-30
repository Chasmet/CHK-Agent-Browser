package com.chk.agentbrowser;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.SurfaceView;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.ProgressBar;
import android.widget.Spinner;
import android.widget.TextView;

import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Integrated read-only GLB viewer, backed by bundled Filament JNI rather than a web page. */
public final class GlbViewerActivity extends Activity {
    private final ExecutorService inputWorker = Executors.newSingleThreadExecutor();
    private volatile boolean closed;
    private boolean resumed, modelReady;
    private int surfaceGeneration;
    int surfaceGeneration() { return surfaceGeneration; }
    private String path, requestId, loadError;
    private GlbRenderer renderer;
    private GlbDocument document;
    private TextView title, status;
    private ProgressBar progress;
    private Button reset, playback;
    private Spinner animations;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_glb_viewer);
        title = findViewById(R.id.glb_title);
        status = findViewById(R.id.glb_status);
        progress = findViewById(R.id.glb_progress);
        reset = findViewById(R.id.glb_reset);
        playback = findViewById(R.id.glb_play_pause);
        animations = findViewById(R.id.glb_animation);
        findViewById(R.id.glb_back).setOnClickListener(v -> finish());
        SurfaceView surface = findViewById(R.id.glb_surface);
        surface.getHolder().addCallback(new android.view.SurfaceHolder.Callback() {
            @Override public void surfaceCreated(android.view.SurfaceHolder holder) { surfaceGeneration++; }
            @Override public void surfaceDestroyed(android.view.SurfaceHolder holder) { surfaceGeneration++; }
            @Override public void surfaceChanged(android.view.SurfaceHolder holder, int format, int width, int height) {
                surfaceGeneration++;
            }
        });
        path = getIntent().getStringExtra("path");
        requestId = getIntent().getStringExtra("request_id");
        FileOpenRequests.beginModel(requestId);
        reset.setOnClickListener(v -> { if (renderer != null) renderer.resetView(); });
        playback.setOnClickListener(v -> {
            if (renderer != null && modelReady) {
                renderer.setPlaying(!renderer.isPlaying());
                updatePlaybackLabel();
            }
        });
        installGestures(surface);
        Uri uri = getIntent().getData();
        String suggestedName = getIntent().getStringExtra(Intent.EXTRA_TITLE);
        inputWorker.execute(() -> readDocument(uri, suggestedName));
    }

    private void readDocument(Uri uri, String suggestedName) {
        GlbDocument loaded = null;
        try {
            loaded = GlbDocument.read(getApplicationContext(), path, uri, suggestedName);
            if (closed) { loaded.close(); return; }
            GlbDocument value = loaded;
            runOnUiThread(() -> {
                if (closed) { value.close(); return; }
                document = value;
                title.setText(value.name);
                status.setText("Préparation du modèle et des textures…");
                try {
                    renderer = new GlbRenderer(findViewById(R.id.glb_surface), new GlbRenderer.Listener() {
                        @Override public void onProgress(int percent) {
                            if (closed) return;
                            progress.setIndeterminate(false);
                            progress.setProgress(percent);
                            status.setText("Chargement 3D : " + percent + " %");
                        }

                        @Override public void onModelLoaded(String[] names) {
                            if (closed) return;
                            document.releaseSourceBuffer();
                            bindAnimations(names);
                            status.setText("Affichage du modèle 3D…");
                        }

                        @Override public void onFirstFrame() {
                            if (closed) return;
                            modelReady = true;
                            // Keep the 4dp slot: removing it resizes a live EGL surface at first frame.
                            progress.setVisibility(View.INVISIBLE);
                            reset.setEnabled(true);
                            int count = renderer.getAnimationCount();
                            playback.setEnabled(count > 0);
                            status.setText(String.format(Locale.FRANCE, "GLB · %.1f Mo · %s",
                                    document.size / (1024.0 * 1024.0), count == 0
                                            ? "Modèle statique" : count + (count > 1 ? " animations" : " animation")));
                            updatePlaybackLabel();
                            acknowledge();
                        }

                        @Override public void onError(String message) { showError(message); }
                    });
                    renderer.load(value.content);
                    if (resumed) renderer.resume();
                } catch (OutOfMemoryError error) {
                    showError("Mémoire insuffisante pour ce GLB. Réduis les textures ou la géométrie.");
                } catch (LinkageError error) {
                    showError("Le moteur 3D n’est pas compatible avec le processeur de cet appareil.");
                } catch (RuntimeException error) {
                    showError("Ouverture du GLB impossible : " + message(error));
                }
            });
        } catch (Exception | OutOfMemoryError error) {
            if (loaded != null) loaded.close();
            if (closed) return;
            String reason = error instanceof OutOfMemoryError
                    ? "Mémoire insuffisante pour ce GLB. Réduis les textures ou la géométrie."
                    : "Ouverture du GLB impossible : " + message(error);
            runOnUiThread(() -> showError(reason));
        }
    }

    private void installGestures(SurfaceView surface) {
        ScaleGestureDetector pinch = new ScaleGestureDetector(this,
                new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                    @Override public boolean onScale(ScaleGestureDetector detector) {
                        if (renderer != null) renderer.zoom(detector.getScaleFactor());
                        return true;
                    }
                });
        GestureDetector drag = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent event) { return true; }
            @Override public boolean onDoubleTap(MotionEvent event) {
                if (renderer != null) renderer.resetView();
                return true;
            }
            @Override public boolean onScroll(MotionEvent first, MotionEvent current, float dx, float dy) {
                if (renderer != null && current.getPointerCount() == 1) renderer.orbit(dx, dy);
                return true;
            }
        });
        surface.setOnTouchListener((v, event) -> {
            pinch.onTouchEvent(event);
            if (!pinch.isInProgress()) drag.onTouchEvent(event);
            if (event.getActionMasked() == MotionEvent.ACTION_UP) v.performClick();
            return true;
        });
    }

    private void bindAnimations(String[] names) {
        if (names.length == 0) {
            animations.setVisibility(View.GONE);
            playback.setText("Statique");
            return;
        }
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, names);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        animations.setAdapter(adapter);
        animations.setVisibility(View.VISIBLE);
        animations.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View selected, int position, long id) {
                if (renderer != null) renderer.selectAnimation(position);
            }
            @Override public void onNothingSelected(AdapterView<?> parent) { }
        });
        updatePlaybackLabel();
    }

    private void updatePlaybackLabel() {
        if (renderer == null || renderer.getAnimationCount() == 0) {
            playback.setText("Statique");
            return;
        }
        boolean playing = renderer.isPlaying();
        playback.setText(playing ? "Pause" : "Lire");
        playback.setContentDescription(playing ? "Mettre l’animation 3D en pause" : "Lire l’animation 3D");
    }

    private void showError(String reason) {
        if (closed) return;
        modelReady = false;
        loadError = reason;
        progress.setVisibility(View.INVISIBLE);
        status.setText(reason);
        status.setTextColor(0xFFFFB4AB);
        reset.setEnabled(false);
        playback.setEnabled(false);
        animations.setVisibility(View.GONE);
        if (renderer != null) { renderer.destroy(); renderer = null; }
        if (document != null) { document.close(); document = null; }
        FileOpenRequests.failed(requestId, reason);
    }

    private static String message(Throwable error) {
        String value = error.getMessage();
        return value == null || value.trim().isEmpty() ? error.getClass().getSimpleName() : value;
    }

    private void acknowledge() {
        if (modelReady && hasWindowFocus()) FileOpenRequests.visible(requestId, path, "chk_native_glb");
    }

    @Override public void onWindowFocusChanged(boolean focus) {
        super.onWindowFocusChanged(focus);
        if (focus) acknowledge();
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        if (renderer != null) renderer.resume();
    }

    @Override protected void onPause() {
        resumed = false;
        if (renderer != null) renderer.pause();
        super.onPause();
    }

    @Override protected void onDestroy() {
        closed = true;
        inputWorker.shutdownNow();
        if (renderer != null) { renderer.destroy(); renderer = null; }
        if (document != null) { document.close(); document = null; }
        if (!modelReady && loadError == null && isFinishing()) {
            FileOpenRequests.failed(requestId, "Ouverture du GLB annulée avant son affichage.");
        }
        super.onDestroy();
    }

    // Package-private assertions used by device tests; ready follows an actual GPU readback.
    boolean isModelReady() { return modelReady; }
    boolean isAnimationPlaying() { return renderer != null && renderer.isPlaying(); }
    int getAnimationCount() { return renderer == null ? 0 : renderer.getAnimationCount(); }
    String getLoadError() { return loadError; }
}
