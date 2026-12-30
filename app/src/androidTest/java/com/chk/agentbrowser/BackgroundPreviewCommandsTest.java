package com.chk.agentbrowser;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.util.Base64;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;

/** Exercise the MCP command dispatcher with isolated files in the test application's workspace. */
@RunWith(AndroidJUnit4.class)
public final class BackgroundPreviewCommandsTest {
    private final Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
    private final SharedPreferences preferences = app.getSharedPreferences("browser_mcp_v1", Context.MODE_PRIVATE);
    private final String path = "chk-preview-" + UUID.randomUUID() + ".png";
    private File image, hidden, literal;
    private Boolean oldSharing;
    private String sha256;

    @Before public void prepare() throws Exception {
        oldSharing = preferences.contains("preview_allowed") ? AgentClient.get(app).isPreviewAllowed() : null;
        WorkspaceStore store = new WorkspaceStore(app);
        image = store.file(path);
        hidden = new File(image.getParentFile(), "." + path);
        literal = store.file(path + "#chk-preview?width=15");
        Bitmap bitmap = Bitmap.createBitmap(320, 160, Bitmap.Config.ARGB_8888);
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        try {
            bitmap.eraseColor(Color.BLUE);
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, png));
        } finally { bitmap.recycle(); }
        byte[] bytes = png.toByteArray();
        for (File file : new File[]{image, hidden, literal}) {
            try (FileOutputStream stream = new FileOutputStream(file)) { stream.write(bytes); }
        }
        StringBuilder digest = new StringBuilder();
        for (byte b : MessageDigest.getInstance("SHA-256").digest(bytes))
            digest.append(String.format(Locale.ROOT, "%02x", b & 255));
        sha256 = digest.toString();
    }

    @After public void cleanup() {
        SharedPreferences.Editor restore = preferences.edit();
        if (oldSharing == null) restore.remove("preview_allowed");
        else restore.putBoolean("preview_allowed", oldSharing);
        restore.commit();
        for (File file : new File[]{image, hidden, literal}) if (file != null) file.delete();
    }

    private static JSONObject at(String path) throws Exception { return new JSONObject().put("path", path); }

    private static final class Reply implements AgentClient.ResultCallback {
        private final CountDownLatch done = new CountDownLatch(1);
        boolean success;
        String text;

        @Override public void finish(boolean ok, String result) {
            success = ok;
            text = result;
            done.countDown();
        }
    }

    private JSONObject run(String action, JSONObject args, boolean expectSuccess) throws Exception {
        Reply reply = new Reply();
        WorkspaceCommands.run(app, action, args, reply);
        assertTrue("Aucune réponse pour " + action, reply.done.await(15, TimeUnit.SECONDS));
        assertEquals(action + (reply.success ? "" : " " + reply.text), expectSuccess, reply.success);
        if (reply.success) return new JSONObject(reply.text);
        assertNotNull(reply.text);
        assertFalse(reply.text.contains("jpeg_base64"));
        return null;
    }

    private static void assertOffscreen(JSONObject result, boolean rendered) throws Exception {
        assertTrue(result.getBoolean("opened"));
        assertTrue(result.getBoolean("offscreen"));
        assertFalse(result.getBoolean("visible"));
        assertTrue(result.getBoolean("content_verified"));
        assertEquals(rendered, result.getBoolean("render_verified"));
        assertTrue(result.has("interactive_at_start"));
        assertTrue(result.has("interactive_at_end"));
    }

    @Test public void sharingControlsPreviewButAllowsInspectionAndBackgroundOpen() throws Exception {
        AgentClient.get(app).setPreviewAllowed(false);
        run("files_preview", at(path), false);
        run("files_preview", at(path + "#chk-preview?width=80"), false);
        JSONObject inspect = run("files_inspect", at(path).put("mode", "preview"), true);
        assertOffscreen(inspect, false);
        assertFalse(inspect.has("jpeg_base64"));
        JSONObject opened = run("files_open", at(path).put("background", true), true);
        assertOffscreen(opened, false);
        assertFalse(opened.has("jpeg_base64"));
        AgentClient.get(app).setPreviewAllowed(true);
        JSONObject rendered = run("files_open", at(path).put("background", true), true);
        assertOffscreen(rendered, true);
        assertFalse("Ouverture sans transfert JPEG", rendered.has("jpeg_base64"));
        assertEquals("bitmap_factory", rendered.getString("source"));
    }

    @Test public void protectedPathsRemainBlockedEvenWithEncodedOptions() throws Exception {
        AgentClient.get(app).setPreviewAllowed(true);
        for (String invalid : new String[]{image.getAbsolutePath(), hidden.getName(), "../workspace/" + path}) {
            run("files_inspect", at(invalid), false);
            run("files_open", at(invalid).put("background", true), false);
            run("files_preview", at(invalid + "#chk-preview?width=80"), false);
        }
    }

    @Test public void distinguishesComputingFromVerifyingDigestAndRejectsMismatches() throws Exception {
        AgentClient.get(app).setPreviewAllowed(false);
        JSONObject computed = run("files_inspect", at(path), true);
        assertEquals(sha256, computed.getString("sha256"));
        assertEquals(image.length(), computed.getLong("size_bytes"));
        assertFalse(computed.getBoolean("integrity_verified"));
        JSONObject verified = run("files_inspect", at(path).put("expected_size", image.length())
                .put("expected_sha256", sha256.toUpperCase(Locale.ROOT)).put("compute_sha256", false), true);
        assertTrue(verified.getBoolean("integrity_verified"));
        assertEquals(sha256, verified.getString("sha256"));
        String wrong = (sha256.startsWith("0") ? "1" : "0") + sha256.substring(1);
        run("files_inspect", at(path).put("expected_sha256", wrong), false);
        run("files_inspect", at(path).put("expected_sha256", "invalid"), false);
        run("files_inspect", at(path).put("expected_size", image.length() + 1), false);
        assertFalse(run("files_inspect", at(path).put("compute_sha256", false), true).has("sha256"));
    }

    @Test public void pathOnlyRelayAppliesOptionsAndHonorsLiteralFileNames() throws Exception {
        AgentClient.get(app).setPreviewAllowed(true);
        JSONObject preview = run("files_preview", at(path + "#chk-preview?width=100&height=40"), true);
        assertOffscreen(preview, true);
        assertEquals(path, preview.getString("path"));
        assertEquals(80, preview.getInt("width"));
        assertEquals(40, preview.getInt("height"));
        byte[] bytes = Base64.decode(preview.getString("jpeg_base64"), Base64.NO_WRAP);
        Bitmap pixels = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
        assertNotNull(pixels);
        try {
            assertEquals(80, pixels.getWidth());
            assertEquals(40, pixels.getHeight());
            assertTrue(Color.blue(pixels.getPixel(40, 20)) > 220);
        } finally { pixels.recycle(); }
        JSONObject exact = run("files_preview", at(literal.getName()), true);
        assertEquals(literal.getName(), exact.getString("path"));
        assertEquals(320, exact.getInt("width"));
        for (String invalid : new String[]{"", "mode=inspect", "width=0", "width=4&width=5", "width=bad"})
            run("files_preview", at(path + "#chk-preview?" + invalid), false);
        run("files_preview", at(path + "#chk-preview?width=60").put("width", 120), false);
    }
}
