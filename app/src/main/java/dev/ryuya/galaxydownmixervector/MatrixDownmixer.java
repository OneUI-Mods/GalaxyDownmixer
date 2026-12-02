package dev.ryuya.galaxydownmixervector;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

/** Android 7.1.4 positional PCM in, two interleaved stereo samples per frame out. */
final class MatrixDownmixer {
    static final int CHANNELS = 12;
    static final int PCM_16 = 2;
    static final int PCM_FLOAT = 4;
    private static final double CENTER = Math.sqrt(0.5);
    private static final double LFE_GAIN = 2.26464431;
    private static final double HEADROOM = Math.pow(10, -18.0 / 20.0);

    final int frameBytes;
    private final boolean floating;
    private final LowPass lfe1;
    private final LowPass lfe2;
    private final double[] delayLeft;
    private final double[] delayRight;
    private final ByteBuffer remainder;
    private int delayIndex;

    MatrixDownmixer(int sampleRate, int encoding) {
        if (sampleRate < 32_000 || sampleRate > 192_000
                || (encoding != PCM_16 && encoding != PCM_FLOAT)) {
            throw new IllegalArgumentException("Unsupported PCM format");
        }
        floating = encoding == PCM_FLOAT;
        frameBytes = (floating ? Float.BYTES : Short.BYTES) * CHANNELS;
        int delayFrames = (int) Math.round(172.0 * sampleRate / 48_000.0);
        delayLeft = new double[delayFrames];
        delayRight = new double[delayFrames];
        lfe1 = new LowPass(sampleRate, 0.541196100146197);
        lfe2 = new LowPass(sampleRate, 1.306562964876377);
        remainder = ByteBuffer.allocate(frameBytes).order(ByteOrder.LITTLE_ENDIAN);
    }

    int outputBytes(int inputBytes) {
        long frames = ((long) remainder.position() + inputBytes) / frameBytes;
        return Math.toIntExact(frames * (frameBytes / 6));
    }

    void process(ByteBuffer input, ByteBuffer output) {
        ByteOrder original = input.order();
        input.order(ByteOrder.LITTLE_ENDIAN);
        try {
            if (remainder.position() > 0) {
                while (remainder.hasRemaining() && input.hasRemaining()) remainder.put(input.get());
                if (!remainder.hasRemaining()) {
                    remainder.flip();
                    mixFrame(remainder, output);
                    remainder.clear();
                }
            }
            while (input.remaining() >= frameBytes) mixFrame(input, output);
            remainder.put(input);
        } finally {
            input.order(original);
        }
    }

    private void mixFrame(ByteBuffer in, ByteBuffer out) {
        // Android position mask 0x2d63f, ordered by ascending channel bit.
        double left = read(in);
        double right = read(in);
        double center = read(in) * CENTER;
        double bass = lfe2.process(lfe1.process(read(in))) * LFE_GAIN;
        left += center + read(in);   // BL
        right += center + read(in); // BR
        left += read(in);           // SL
        right += read(in);          // SR
        left += read(in);           // TFL
        right += read(in);          // TFR
        left += read(in);           // TBL
        right += read(in);          // TBR

        write(out, (delayLeft[delayIndex] + bass) * HEADROOM);
        write(out, (delayRight[delayIndex] + bass) * HEADROOM);
        delayLeft[delayIndex] = left;
        delayRight[delayIndex] = right;
        if (++delayIndex == delayLeft.length) delayIndex = 0;
    }

    private double read(ByteBuffer in) {
        if (!floating) return in.getShort() / 32768.0;
        float value = in.getFloat();
        return Float.isFinite(value) ? Math.max(-1.0f, Math.min(1.0f, value)) : 0.0;
    }

    private void write(ByteBuffer out, double value) {
        double limited = Math.max(-1.0, Math.min(1.0, value));
        if (floating) out.putFloat((float) limited);
        else out.putShort((short) Math.min(32767, Math.round(32768 * limited)));
    }

    void flush() {
        Arrays.fill(delayLeft, 0);
        Arrays.fill(delayRight, 0);
        delayIndex = 0;
        lfe1.flush();
        lfe2.flush();
        remainder.clear();
    }

    private static final class LowPass {
        private final double b0, b1, b2, a1, a2;
        private double z1, z2;

        LowPass(int sampleRate, double q) {
            double w = 2 * Math.PI * 125.0 / sampleRate;
            double cos = Math.cos(w);
            double alpha = Math.sin(w) / (2 * q);
            double a0 = 1 + alpha;
            b0 = (1 - cos) / (2 * a0);
            b1 = 2 * b0;
            b2 = b0;
            a1 = -2 * cos / a0;
            a2 = (1 - alpha) / a0;
        }

        double process(double value) {
            double result = b0 * value + z1;
            z1 = b1 * value - a1 * result + z2;
            z2 = b2 * value - a2 * result;
            return result;
        }

        void flush() { z1 = z2 = 0; }
    }
}
