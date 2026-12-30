package com.chk.agentbrowser;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.view.PixelCopy;
import android.view.SurfaceView;
import android.view.View;
import android.view.WindowManager;
import org.json.JSONObject;

/** SurfaceView owns a second buffer. Neither a Window copy nor View.draw proves its contents. */
@android.annotation.TargetApi(24)
final class GlbSurfaceCapture {
    private final Context app;
    private final View root;
    private final SurfaceView surface;
    private final JSONObject info;
    private final AgentClient.ResultCallback callback;
    private boolean done;

    GlbSurfaceCapture(Context app, View root, SurfaceView surface, JSONObject info, AgentClient.ResultCallback cb) {
        this.app = app;
        this.root = root;
        this.surface = surface;
        this.info = info;
        callback = cb;
    }

    void start() {
        WorkspaceCommands.UI.postDelayed(() -> reject("Délai de capture 3D dépassé."), 4500);
        copy(2);
    }

    private Rect bounds() throws Exception {
        if (!AgentClient.get(app).isPreviewAllowed()
                || (NativeKeyboard.window().getAttributes().flags & WindowManager.LayoutParams.FLAG_SECURE) != 0
                || !AgentVision.visibleWindow(root) || !root.hasWindowFocus()
                || !AgentVision.context(root).equals(info.getString("context"))
                || !(NativeKeyboard.activity() instanceof GlbViewerActivity)
                || !((GlbViewerActivity) NativeKeyboard.activity()).isModelReady()
                || !surface.isShown() || !surface.isAttachedToWindow()
                || surface.getRootView() != root || !surface.getHolder().getSurface().isValid())
            throw new IllegalStateException("Surface 3D non visible ou modèle en attente. Utiliser files_render avec le chemin CHK.");
        int[] pos = new int[2];
        surface.getLocationInWindow(pos);
        float sx = info.getInt("image_width") / (float)root.getWidth();
        float sy = info.getInt("image_height") / (float)root.getHeight();
        Rect area = new Rect(Math.round(pos[0] * sx), Math.round(pos[1] * sy),
                Math.round((pos[0] + surface.getWidth()) * sx), Math.round((pos[1] + surface.getHeight()) * sy));
        if (area.width() < 4 || area.height() < 4 || area.left < 0 || area.top < 0
                || area.right > info.getInt("image_width") || area.bottom > info.getInt("image_height"))
            throw new IllegalStateException("Surface 3D hors cadre.");
        return area;
    }

    private void copy(int retries) {
        if (done || !callback.isActive()) return;
        try {
            Rect area = bounds();
            int generation = ((GlbViewerActivity) NativeKeyboard.activity()).surfaceGeneration();
            Bitmap pixels = Bitmap.createBitmap(area.width(), area.height(), Bitmap.Config.ARGB_8888);
            try {
                PixelCopy.request(surface, pixels, status -> {
                    try {
                        if (done || !callback.isActive()) return;
                        if (!bounds().equals(area) || generation != ((GlbViewerActivity) NativeKeyboard.activity()).surfaceGeneration())
                            throw new IllegalStateException("Surface 3D remplacée.");
                        if (status == PixelCopy.ERROR_SOURCE_NO_DATA && retries > 0) {
                            WorkspaceCommands.UI.postDelayed(() -> copy(retries - 1), 100);
                            return;
                        }
                        if (status != PixelCopy.SUCCESS) throw new IllegalStateException("PixelCopy 3D indisponible (" + status + ").");
                        if (!hasContent(pixels)) throw new IllegalStateException("Surface 3D uniforme. Rendu non confirmé.");
                        // Keep the original screen coordinates and include the viewer controls.
                        Bitmap output = Bitmap.createBitmap(info.getInt("image_width"), info.getInt("image_height"), Bitmap.Config.ARGB_8888);
                        try {
                            Canvas canvas = new Canvas(output);
                            canvas.save();
                            canvas.scale(output.getWidth()/(float)root.getWidth(), output.getHeight()/(float)root.getHeight());
                            root.draw(canvas);
                            canvas.restore();
                            canvas.drawBitmap(pixels, null, area, null);
                            info.put("render_verified", true).put("surface_pixels", true)
                                    .put("surface_image_bounds", new JSONObject().put("x", area.left).put("y", area.top)
                                            .put("width", area.width()).put("height", area.height()));
                            AgentVision.finish(output, info, "glb_surface_pixelcopy", callback);
                            done = true;
                        } finally { if (!output.isRecycled()) output.recycle(); }
                    } catch (Exception e) { reject(e.getMessage()); }
                    finally { pixels.recycle(); }
                }, WorkspaceCommands.UI);
            } catch (RuntimeException e) { pixels.recycle(); throw e; }
        } catch (Exception e) { reject(e.getMessage()); }
    }

    static boolean hasContent(Bitmap image) {
        int base = image.getPixel(0, 0), different = 0;
        int threshold = Math.max(12, image.getWidth() * image.getHeight() / 12000);
        for (int y = 1; y < image.getHeight(); y += 3) {
            for (int x = 1; x < image.getWidth(); x += 3) {
                int rgb = image.getPixel(x, y);
                if (Math.abs((base & 255) - (rgb & 255)) > 12
                        || Math.abs((base >> 8 & 255) - (rgb >> 8 & 255)) > 12
                        || Math.abs((base >> 16 & 255) - (rgb >> 16 & 255)) > 12)
                    if (++different >= threshold) return true;
            }
        }
        return false;
    }

    private void reject(String reason) {
        if (done || !callback.isActive()) return;
        done = true;
        callback.finish(false, reason == null ? "Capture du modèle 3D non confirmée." : reason);
    }
}
