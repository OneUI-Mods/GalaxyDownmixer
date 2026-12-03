package net.ryuya_dev.galaxydownmixervector;

import java.util.Arrays;

/** Aggregates levels only. Input samples are never retained or sent outside the player. */
final class MatrixMeter {
    static final int CHANNELS = 14;
    private final double[] sum = new double[CHANNELS];
    private final float[] peak = new float[CHANNELS];
    private final float[] rms = new float[CHANNELS];
    private int frames;

    void add(int channel, double value) {
        peak[channel] = Math.max(peak[channel], (float) Math.abs(value));
        sum[channel] += value * value;
    }

    void endFrame() { frames++; }

    void publish(Sink sink) {
        if (frames == 0) return;
        for (int index = 0; index < CHANNELS; index++) rms[index] = (float) Math.sqrt(sum[index] / frames);
        sink.publish(peak, rms);
        clear();
    }

    void clear() {
        Arrays.fill(sum, 0);
        Arrays.fill(peak, 0);
        frames = 0;
    }

    interface Sink { void publish(float[] peak, float[] rms); }
}
