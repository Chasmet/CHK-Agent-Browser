package com.chk.agentbrowser;

import android.app.Instrumentation;
import android.app.KeyguardManager;
import android.content.Context;
import android.graphics.*;
import android.graphics.pdf.PdfDocument;
import android.os.*;
import android.util.Base64;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.json.JSONObject;
import org.junit.Assume;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class FilePreviewEngineTest {
    private final Instrumentation instrument = InstrumentationRegistry.getInstrumentation();
    private final Context app = instrument.getTargetContext();

    private File fixture(String suffix) throws IOException {
        return new WorkspaceStore(app).file("preview-" + UUID.randomUUID() + suffix);
    }

    private JSONObject render(File file, JSONObject args) throws Exception {
        return FilePreviewEngine.render(app, file, args.put("path", file.getName()));
    }

    private Bitmap jpeg(JSONObject out) throws Exception {
        assertTrue(out.getBoolean("content_verified"));
        assertTrue(out.getBoolean("render_verified"));
        byte[] bytes = Base64.decode(out.getString("jpeg_base64"), Base64.NO_WRAP);
        assertTrue(bytes.length <= 125000);
        Bitmap decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
        assertNotNull(decoded);
        assertEquals(decoded.getWidth(), out.getInt("width"));
        assertEquals(decoded.getHeight(), out.getInt("height"));
        return decoded;
    }

    private void exerciseImageAndPdf() throws Exception {
        File image = fixture(".bin"), pdf = fixture(".pdf");
        try {
            Bitmap pattern = Bitmap.createBitmap(320, 160, Bitmap.Config.ARGB_8888);
            try (FileOutputStream stream = new FileOutputStream(image)) {
                pattern.eraseColor(Color.BLUE);
                Paint red = new Paint();
                red.setColor(Color.RED);
                new Canvas(pattern).drawRect(0, 0, 160, 160, red);
                assertTrue(pattern.compress(Bitmap.CompressFormat.PNG, 100, stream));
            } finally { pattern.recycle(); }
            JSONObject inspect = render(image, new JSONObject().put("mode", "inspect"));
            assertEquals("png", inspect.getString("format"));
            assertTrue(inspect.getBoolean("content_verified"));
            assertFalse(inspect.getBoolean("render_verified"));
            assertFalse(inspect.has("jpeg_base64"));
            Bitmap result = jpeg(render(image, new JSONObject().put("width", 160)));
            try {
                assertEquals(160, result.getWidth());
                assertEquals(80, result.getHeight());
                assertTrue(Color.red(result.getPixel(15, 20)) > 220);
                assertTrue(Color.blue(result.getPixel(130, 20)) > 220);
            } finally { result.recycle(); }

            PdfDocument document = new PdfDocument();
            try (FileOutputStream stream = new FileOutputStream(pdf)) {
                PdfDocument.Page page = document.startPage(new PdfDocument.PageInfo.Builder(480, 320, 1).create());
                Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
                paint.setTextSize(15);
                page.getCanvas().drawText("CONTROLE CHK LECTURE HORS ECRAN DE LA PAGE", 10, 48, paint);
                page.getCanvas().drawRect(100, 100, 320, 220, paint);
                document.finishPage(page);
                document.writeTo(stream);
            } finally { document.close(); }
            JSONObject decoded = render(pdf, new JSONObject().put("width", 480));
            assertEquals(1, decoded.getInt("total_pages"));
            assertTrue(decoded.optString("text").contains("CONTROLE"));
            Bitmap raster = jpeg(decoded);
            try {
                assertTrue(Color.red(raster.getPixel(150, 150)) < 30);
                assertTrue(Color.red(raster.getPixel(15, 150)) > 220);
            } finally { raster.recycle(); }
            try {
                render(pdf, new JSONObject().put("page", 2));
                fail("Hors limites");
            } catch (IOException expected) { assertTrue(expected.getMessage().contains("PDF")); }
        } finally { image.delete(); pdf.delete(); }
    }

    @Test public void decodesActualPixelsAndPdfTextWithoutActivity() throws Exception {
        exerciseImageAndPdf();
    }

    @Test public void docxReturnsTextAndBinaryDoesNotClaimRendering() throws Exception {
        File docx = fixture(".docx"), unknown = fixture(".bin");
        try {
            try (ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(docx))) {
                zip.putNextEntry(new ZipEntry("word/document.xml"));
                zip.write("<document><p><t>Échantillon CHK</t></p></document>".getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
            JSONObject extracted = render(docx, new JSONObject());
            assertTrue(extracted.getString("text").contains("Échantillon"));
            assertFalse(extracted.getBoolean("original_layout"));
            jpeg(extracted).recycle();
            try (FileOutputStream stream = new FileOutputStream(unknown)) { stream.write(new byte[]{0, 1, 2, 3}); }
            JSONObject out = render(unknown, new JSONObject());
            assertFalse(out.getBoolean("render_verified"));
            assertFalse(out.getBoolean("content_verified"));
            assertFalse(out.has("jpeg_base64"));
            assertEquals("binary_prefix", out.getString("source"));
        } finally { docx.delete(); unknown.delete(); }
    }

    @Test public void decodesWavSilentlyAndMeasuresSignal() throws Exception {
        File wav = fixture(".wav");
        try {
            int samples = 8000, rate = 16000, bytes = samples * 2;
            ByteBuffer pcm = ByteBuffer.allocate(44 + bytes).order(ByteOrder.LITTLE_ENDIAN);
            pcm.put("RIFF".getBytes(StandardCharsets.US_ASCII)).putInt(36 + bytes);
            pcm.put("WAVEfmt ".getBytes(StandardCharsets.US_ASCII)).putInt(16).putShort((short) 1).putShort((short) 1);
            pcm.putInt(rate).putInt(rate * 2).putShort((short) 2).putShort((short) 16);
            pcm.put("data".getBytes(StandardCharsets.US_ASCII)).putInt(bytes);
            for (int i = 0; i < samples; i++) pcm.putShort((short) (i % 2 == 0 ? 8192 : -8192));
            try (FileOutputStream stream = new FileOutputStream(wav)) { stream.write(pcm.array()); }
            JSONObject result = render(wav, new JSONObject());
            assertEquals("audio_waveform", result.getString("source"));
            assertTrue(result.getInt("decoded_frames") > 0);
            assertEquals(.25, result.getDouble("rms"), .001);
            jpeg(result).recycle();
            try {
                render(wav, new JSONObject().put("time_s", 2));
                fail("Instant hors limites");
            } catch (IOException expected) { assertNotNull(expected.getMessage()); }
        } finally { wav.delete(); }
    }

    private void sendKey(String key) throws IOException {
        try (InputStream response = new ParcelFileDescriptor.AutoCloseInputStream(
                instrument.getUiAutomation().executeShellCommand("input keyevent " + key))) {
            while (response.read() != -1) { /* wait for input */ }
        }
    }

    private void awaitDisplay(PowerManager power, boolean interactive) {
        for (int i = 0; i < 80 && power.isInteractive() != interactive; i++) SystemClock.sleep(50);
        assertEquals(interactive, power.isInteractive());
    }

    // Never switch off a physical phone or change keyguard settings.
    @Test public void emulatorDecodesImageAndPdfWhileDisplayIsOff() throws Exception {
        Assume.assumeTrue("ranchu".equals(Build.HARDWARE) || "goldfish".equals(Build.HARDWARE));
        KeyguardManager keyguard = (KeyguardManager) app.getSystemService(Context.KEYGUARD_SERVICE);
        PowerManager power = (PowerManager) app.getSystemService(Context.POWER_SERVICE);
        Assume.assumeTrue(!keyguard.isDeviceSecure() && power.isInteractive());
        try {
            sendKey("KEYCODE_SLEEP");
            awaitDisplay(power, false);
            exerciseImageAndPdf();
            assertFalse(power.isInteractive());
        } finally {
            sendKey("KEYCODE_WAKEUP");
            awaitDisplay(power, true);
        }
    }
}
