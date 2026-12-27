package local.glowsync;

import android.media.*;
import android.view.Surface;
import java.io.IOException;
import java.nio.ByteBuffer;

/**
 * Whatever is drawn on `surface` comes out as small RGB pictures, in memory only.
 *
 * It goes through the video encoder and back because some TCL TVs give a black picture to apps
 * that read the screen directly, while recording through the encoder is known to work on this one.
 */
final class Eyes {
    private static final int W = 640, H = 360, FPS = 30;
    private final MediaCodec encoder, decoder;
    final Surface surface;
    volatile byte[] latest;
    volatile int frames, delay = -1;  // delay: ms from drawn to decoded
    volatile boolean slow;  // the TV can't keep up, and the video suffers too
    volatile String error;
    private final Slowness slowness = new Slowness();
    private volatile boolean closed;
    private final Thread thread = new Thread(this::loop, "eyes");

    Eyes() throws IOException {
        encoder = MediaCodec.createEncoderByType("video/avc");
        MediaFormat format = MediaFormat.createVideoFormat("video/avc", W, H);
        format.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
        format.setInteger(MediaFormat.KEY_BIT_RATE, 1000000);
        format.setInteger(MediaFormat.KEY_FRAME_RATE, FPS);
        format.setFloat(MediaFormat.KEY_MAX_FPS_TO_ENCODER, FPS);
        format.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2);
        format.setLong(MediaFormat.KEY_REPEAT_PREVIOUS_FRAME_AFTER, 500000);
        encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
        surface = encoder.createInputSurface();
        MediaCodec d;
        try {
            d = MediaCodec.createByCodecName("c2.android.avc.decoder");  // software: leaves the TV's decoder to Plex
        } catch (IOException | IllegalArgumentException e) {
            d = MediaCodec.createDecoderByType("video/avc");
        }
        decoder = d;
        MediaFormat back = MediaFormat.createVideoFormat("video/avc", W, H);
        back.setInteger(MediaFormat.KEY_LOW_LATENCY, 1);
        back.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible);
        decoder.configure(back, null, null, 0);
        encoder.start();
        decoder.start();
        thread.start();
    }

    String names() { return encoder.getName() + " + " + decoder.getName(); }

    void close() {
        closed = true;
        try { thread.join(2000); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        for (MediaCodec codec : new MediaCodec[] {encoder, decoder}) {
            try { codec.stop(); } catch (IllegalStateException e) { /* already failed */ }
            codec.release();
        }
        surface.release();
    }

    private void loop() {
        try {
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            while (!closed) {
                int from = encoder.dequeueOutputBuffer(info, 20000);
                if (from >= 0) {
                    int to;
                    while ((to = decoder.dequeueInputBuffer(10000)) < 0 && !closed) drain();
                    if (to >= 0) {
                        ByteBuffer data = encoder.getOutputBuffer(from);
                        data.position(info.offset).limit(info.offset + info.size);
                        decoder.getInputBuffer(to).put(data);
                        decoder.queueInputBuffer(to, 0, info.size, info.presentationTimeUs,
                                info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG);
                    }
                    encoder.releaseOutputBuffer(from, false);
                }
                drain();
            }
        } catch (RuntimeException e) {
            if (!closed) error = "screen reading failed: " + e;
        }
    }

    private void drain() {
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        while (true) {
            int index = decoder.dequeueOutputBuffer(info, 0);
            if (index == MediaCodec.INFO_TRY_AGAIN_LATER) return;
            if (index < 0) continue;
            if (info.size > 0) {
                Image image = decoder.getOutputImage(index);
                if (image != null) {
                    latest = shrink(image);
                    image.close();
                    frames++;
                    slow = slowness.add(System.nanoTime() / 1000000, latest);
                    long ms = System.nanoTime() / 1000000 - info.presentationTimeUs / 1000;
                    delay = ms >= 0 && ms < 10000 ? (int) ms : -1;
                }
            }
            decoder.releaseOutputBuffer(index, false);
        }
    }

    /** 640x360 YUV to 64x36 RGB, averaging 25 points per cell. */
    private static byte[] shrink(Image image) {
        Image.Plane[] planes = image.getPlanes();
        int left = image.getCropRect().left, top = image.getCropRect().top, cell = W / Picture.WIDTH;
        byte[] out = new byte[Picture.SIZE];
        int[] yuv = new int[3];
        for (int cy = 0; cy < Picture.HEIGHT; cy++) for (int cx = 0; cx < Picture.WIDTH; cx++) {
            for (int p = 0; p < 3; p++) {
                ByteBuffer data = planes[p].getBuffer();
                int row = planes[p].getRowStride(), pixel = planes[p].getPixelStride(), half = p == 0 ? 1 : 2, sum = 0;
                for (int y = 0; y < cell; y += 2) for (int x = 0; x < cell; x += 2)
                    sum += data.get((top + cy * cell + y) / half * row + (left + cx * cell + x) / half * pixel) & 255;
                yuv[p] = sum / 25;
            }
            double l = 1.164 * (yuv[0] - 16), u = yuv[1] - 128, v = yuv[2] - 128;
            int at = (cy * Picture.WIDTH + cx) * 3;
            out[at] = clamp(l + 1.596 * v);
            out[at + 1] = clamp(l - .392 * u - .813 * v);
            out[at + 2] = clamp(l + 2.017 * u);
        }
        return out;
    }
    private static byte clamp(double v) { return (byte) Math.max(0, Math.min(255, Math.round(v))); }
}
