package com.chk.agentbrowser;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.media.AudioFormat;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.os.SystemClock;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import org.json.JSONObject;

/** Analyze at most one second of decoded samples. Never instantiate an audio output. */
final class AudioSignalPreview {
    private final float[] envelope = new float[1024];
    private final long requestedUs;
    private long startUs;
    private int frames, channels, rate;
    private double sumSquares, peak;

    private AudioSignalPreview(long timeUs) { requestedUs = timeUs; }

    static AudioSignalPreview decode(File file, int track, long timeUs) throws Exception {
        AudioSignalPreview signal = new AudioSignalPreview(timeUs);
        MediaExtractor extractor = new MediaExtractor();
        try {
            extractor.setDataSource(file.getPath());
            extractor.selectTrack(track);
            MediaFormat format = extractor.getTrackFormat(track);
            if (timeUs > 0) extractor.seekTo(timeUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
            long deadline = SystemClock.elapsedRealtime() + 4500;
            if ("audio/raw".equals(format.getString(MediaFormat.KEY_MIME))) {
                ByteBuffer raw = ByteBuffer.allocateDirect(256 * 1024);
                do {
                    raw.clear();
                    int size = extractor.readSampleData(raw, 0);
                    if (size < 0) break;
                    raw.position(0);
                    raw.limit(size);
                    signal.accept(raw, format, extractor.getSampleTime());
                } while (!signal.full() && extractor.advance() && SystemClock.elapsedRealtime() < deadline);
            } else {
                signal.decodeCompressed(extractor, format, deadline);
            }
            if (signal.frames == 0) throw new IOException("Aucun échantillon PCM décodable à cet instant");
            return signal;
        } finally { extractor.release(); }
    }

    private boolean full() { return rate > 0 && frames >= rate; }

    private void decodeCompressed(MediaExtractor extractor, MediaFormat format, long deadline) throws Exception {
        MediaCodec codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME));
        try {
            codec.configure(format, null, null, 0);
            codec.start();
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            boolean sentEnd = false;
            while (!full() && SystemClock.elapsedRealtime() < deadline) {
                if (Thread.currentThread().isInterrupted()) throw new IOException("Décodage audio interrompu");
                if (!sentEnd) {
                    int in = codec.dequeueInputBuffer(5000);
                    if (in >= 0) {
                        ByteBuffer data = codec.getInputBuffer(in);
                        if (data == null) throw new IOException("Tampon audio manquant");
                        int n = extractor.readSampleData(data, 0);
                        sentEnd = n < 0;
                        if (sentEnd) codec.queueInputBuffer(in, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                        else {
                            codec.queueInputBuffer(in, 0, n, extractor.getSampleTime(), 0);
                            extractor.advance();
                        }
                    }
                }
                int index = codec.dequeueOutputBuffer(info, 5000);
                if (index < 0) continue;
                try {
                    if (info.size > 0 && (info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                        ByteBuffer pcm = codec.getOutputBuffer(index);
                        if (pcm == null) throw new IOException("Sortie PCM indisponible");
                        pcm.position(info.offset);
                        pcm.limit(info.offset + info.size);
                        accept(pcm, codec.getOutputFormat(index), info.presentationTimeUs);
                    }
                } finally { codec.releaseOutputBuffer(index, false); }
                if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break;
            }
        } finally { codec.release(); }
    }

    private void accept(ByteBuffer pcm, MediaFormat format, long timestampUs) throws IOException {
        int hz = format.getInteger(MediaFormat.KEY_SAMPLE_RATE);
        int count = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
        if (hz <= 0 || hz > 384000 || count <= 0 || count > 32 ||
                (frames > 0 && (hz != rate || count != channels))) throw new IOException("Format PCM incompatible");
        rate = hz;
        channels = count;
        int encoding = format.containsKey("pcm-encoding") ? format.getInteger("pcm-encoding") : AudioFormat.ENCODING_PCM_16BIT;
        int bytes;
        switch (encoding) {
            case AudioFormat.ENCODING_PCM_8BIT: bytes = 1; break;
            case AudioFormat.ENCODING_PCM_16BIT: bytes = 2; break;
            case AudioFormat.ENCODING_PCM_FLOAT: bytes = 4; break;
            default: throw new IOException("Encodage PCM non pris en charge : " + encoding);
        }
        int stride = channels * bytes;
        int skip = (int) Math.min(pcm.remaining() / stride,
                Math.ceil(Math.max(0, requestedUs - timestampUs) * (rate / 1_000_000.0)));
        pcm.order(ByteOrder.LITTLE_ENDIAN);
        pcm.position(pcm.position() + skip * stride);
        if (frames == 0) startUs = timestampUs + skip * 1_000_000L / rate;
        while (!full() && pcm.remaining() >= stride) {
            float amplitude = 0;
            for (int i = 0; i < channels; i++) {
                float value = bytes == 1 ? ((pcm.get() & 255) - 128) / 128f
                        : bytes == 2 ? pcm.getShort() / 32768f : pcm.getFloat();
                if (Float.isNaN(value) || Float.isInfinite(value)) throw new IOException("Échantillon PCM invalide");
                value = Math.max(-1f, Math.min(1f, value));
                amplitude = Math.max(amplitude, Math.abs(value));
                sumSquares += value * value;
            }
            int bin = frames * envelope.length / rate;
            envelope[bin] = Math.max(envelope[bin], amplitude);
            peak = Math.max(peak, amplitude);
            frames++;
        }
    }

    void describe(JSONObject out) throws Exception {
        out.put("sample_rate_hz", rate).put("channels", channels).put("decoded_frames", frames)
                .put("sample_start_s", startUs / 1_000_000.0).put("sample_duration_s", (double) frames / rate)
                .put("peak", peak).put("rms", Math.sqrt(sumSquares / ((double) channels * frames)))
                .put("silent_sample", peak == 0.0);
    }

    Bitmap draw(int width, int height) {
        Bitmap wave = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        wave.eraseColor(0xff102433);
        Canvas canvas = new Canvas(wave);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(0xff577484);
        float mid = height * .5f;
        canvas.drawLine(0, mid, width, mid, paint);
        paint.setColor(0xff68deca);
        int used = (frames * envelope.length + rate - 1) / rate;
        for (int x = 0; x < width; x++) {
            int from = x * used / width, to = Math.max(from + 1, (x + 1) * used / width);
            float amplitude = 0;
            for (int j = from; j < to; j++) amplitude = Math.max(amplitude, envelope[j]);
            float h = amplitude * mid * .95f;
            canvas.drawLine(x + .5f, mid - h, x + .5f, mid + h, paint);
        }
        return wave;
    }
}
