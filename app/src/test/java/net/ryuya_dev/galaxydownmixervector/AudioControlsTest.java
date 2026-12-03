package net.ryuya_dev.galaxydownmixervector;

import org.junit.Test;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import static org.junit.Assert.*;

public class AudioControlsTest {
    @Test public void importsCommonAndIndividualApoPeakingFilters() {
        EqProfile profile = EqProfile.parse("\uFEFF# headset\nPreamp: -3 dB\nFilter: ON PK Fc 1000 Hz Gain 6 dB Q 1.0\n"
                + "Channel: L\nFilter 2: ON PK Fc 500 Hz Gain -2 dB Q 2\n"
                + "Channel: R\nFilter 3: OFF PK Fc 200 Hz Gain 3 dB Q 1\n"
                + "Filter 4: ON PK Fc 8000 Hz Gain -1 dB Q 0.7");
        assertEquals(-3, profile.commonGain(), 0);
        assertEquals(new EqProfile.Band(1000, 6, 1), profile.common().get(0));
        assertEquals(new EqProfile.Band(500, -2, 2), profile.left().get(0));
        assertEquals(new EqProfile.Band(8000, -1, 0.7), profile.right().get(0));
        assertEquals("2", assertThrows(IllegalArgumentException.class,
                () -> EqProfile.parse("Preamp: -3 dB\nInclude: ../other.txt")).getMessage());
    }

    @Test public void preservesPhysicalEarCorrectionWhenSwapping() {
        var correction = new StereoCorrection(EqProfile.parse("Channel: L\nPreamp: -6.0206 dB"), 48_000, true);
        correction.process(.8, .5);
        assertEquals(.25, correction.left, 1e-6);
        assertEquals(.8, correction.right, 1e-6);
    }

    @Test public void hasExpectedPeakingResponseAtCenterFrequency() {
        var correction = new StereoCorrection(EqProfile.parse("Filter: ON PK Fc 1000 Hz Gain 6 dB Q 1"), 48_000, false);
        double sum = 0;
        for (int i = 0; i < 48_000; i++) {
            correction.process(Math.sin(i * 2 * Math.PI / 48), 0);
            if (i >= 24_000) sum += correction.left * correction.left;
            assertEquals(0, correction.right, 1e-9);
        }
        assertEquals(Math.pow(10, .3) / Math.sqrt(2), Math.sqrt(sum / 24_000), 1e-7);
    }

    @Test public void inputMeterStillShowsTheSourceWhenTheChannelIsMuted() {
        var meter = new MatrixMeter();
        var matrix = new MatrixDownmixer(48_000, MatrixDownmixer.PCM_FLOAT);
        matrix.meter(meter);
        matrix.correction(EqProfile.FLAT, false, 1);
        ByteBuffer input = ByteBuffer.allocate(48 * 192).order(ByteOrder.LITTLE_ENDIAN);
        ByteBuffer output = ByteBuffer.allocate(8 * 192).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < 192; i++) input.putFloat(i * 48, .5f);
        matrix.process(input, output);
        meter.publish((peak, rms) -> {
            assertEquals(.5, peak[0], 1e-8);
            assertEquals(.5, rms[0], 1e-8);
            assertEquals(0, peak[12], 1e-8);
            assertEquals(0, rms[13], 1e-8);
        });
    }
}
