package net.ryuya_dev.galaxydownmixervector;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

/** Android の 7.1.4ch PCM を左右交互のステレオ PCM に変換する。 */
final class MatrixDownmixer {
    static final int CHANNELS = 12;
    static final int PCM_16 = 2;
    static final int PCM_FLOAT = 4;
    private static final double CENTER = Math.sqrt(0.5);
    private static final double LFE_GAIN = 2.26464431;
    private static final double HEADROOM = Math.pow(10, -18.0 / 20.0);

    final int frameBytes;
    final int sampleRate;
    private final boolean floating;
    private final LowPass lfe1;
    private final LowPass lfe2;
    private final double[] delayLeft;
    private final double[] delayRight;
    private final ByteBuffer remainder;
    private int delayIndex;
    private boolean hasDelayedFrames;
    private int muteMask;
    private EqProfile currentProfile = EqProfile.FLAT;
    private boolean currentSwap;
    private StereoCorrection correction;
    private MatrixMeter meter;

    MatrixDownmixer(int sampleRate, int encoding) {
        if (sampleRate < 32_000 || sampleRate > 192_000
                || (encoding != PCM_16 && encoding != PCM_FLOAT)) {
            throw new IllegalArgumentException("Unsupported PCM format");
        }
        floating = encoding == PCM_FLOAT;
        this.sampleRate = sampleRate;
        frameBytes = (floating ? Float.BYTES : Short.BYTES) * CHANNELS;
        int delayFrames = (int) Math.round(172.0 * sampleRate / 48_000.0);
        delayLeft = new double[delayFrames];
        delayRight = new double[delayFrames];
        lfe1 = new LowPass(sampleRate, 0.541196100146197);
        lfe2 = new LowPass(sampleRate, 1.306562964876377);
        remainder = ByteBuffer.allocate(frameBytes).order(ByteOrder.LITTLE_ENDIAN);
    }

    void correction(EqProfile profile, boolean swap, int mask) {
        muteMask = mask;
        // 入力ミュートだけの変更では、全バイクアッドの遅延状態を維持する。
        if (currentSwap == swap && currentProfile.equals(profile)) return;
        currentProfile = profile;
        currentSwap = swap;
        correction = !swap && profile.equals(EqProfile.FLAT) ? null : new StereoCorrection(profile, sampleRate, swap);
    }

    void meter(MatrixMeter meter) { this.meter = meter; }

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
        // Android の位置マスク 0x2d63f を下位ビットから順に読む。
        double left = channel(in, 0);
        double right = channel(in, 1);
        double center = channel(in, 2) * CENTER;
        double bass = lfe2.process(lfe1.process(channel(in, 3))) * LFE_GAIN;
        left += center + channel(in, 4);
        right += center + channel(in, 5);
        left += channel(in, 6);
        right += channel(in, 7);
        left += channel(in, 8);
        right += channel(in, 9);
        left += channel(in, 10);
        right += channel(in, 11);

        emit(out, left, right, bass);
        hasDelayedFrames = true;
    }

    int tailBytes() {
        return hasDelayedFrames ? delayLeft.length * (frameBytes / 6) : 0;
    }

    /** 完全な入力フレームがある場合だけ、無音を遅延長だけ流して末尾を取り出す。 */
    void drain(ByteBuffer out) {
        remainder.clear();
        if (!hasDelayedFrames) return;
        for (int i = 0; i < delayLeft.length; i++) {
            emit(out, 0, 0, lfe2.process(lfe1.process(0)) * LFE_GAIN);
        }
        hasDelayedFrames = false;
    }

    private void emit(ByteBuffer out, double left, double right, double bass) {
        double outLeft = (delayLeft[delayIndex] + bass) * HEADROOM;
        double outRight = (delayRight[delayIndex] + bass) * HEADROOM;
        if (correction != null) {
            correction.process(outLeft, outRight);
            outLeft = correction.left;
            outRight = correction.right;
        }
        if (meter != null) {
            meter.add(12, limit(outLeft));
            meter.add(13, limit(outRight));
            meter.endFrame();
        }
        write(out, outLeft);
        write(out, outRight);
        delayLeft[delayIndex] = left;
        delayRight[delayIndex] = right;
        if (++delayIndex == delayLeft.length) delayIndex = 0;
    }

    private double channel(ByteBuffer in, int index) {
        double value = read(in);
        if (meter != null) meter.add(index, value);
        return (muteMask & (1 << index)) == 0 ? value : 0;
    }

    private double read(ByteBuffer in) {
        if (!floating) return in.getShort() / 32768.0;
        float value = in.getFloat();
        return Float.isFinite(value) ? Math.max(-1.0f, Math.min(1.0f, value)) : 0.0;
    }

    private void write(ByteBuffer out, double value) {
        double limited = limit(value);
        if (floating) out.putFloat((float) limited);
        else out.putShort((short) Math.min(32767, Math.round(32768 * limited)));
    }

    private static double limit(double value) { return Math.max(-1.0, Math.min(1.0, value)); }

    void flush() {
        Arrays.fill(delayLeft, 0);
        Arrays.fill(delayRight, 0);
        delayIndex = 0;
        hasDelayedFrames = false;
        lfe1.flush();
        lfe2.flush();
        remainder.clear();
        if (correction != null) correction.reset();
        if (meter != null) meter.clear();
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
