package net.ryuya_dev.galaxydownmixervector;

import static org.junit.Assert.*;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import org.junit.Test;

public class DownmixerTest {
    private static ByteBuffer pcm(int bytes) {
        return ByteBuffer.allocate(bytes).order(ByteOrder.LITTLE_ENDIAN);
    }

    @Test public void eachPositionalChannelMapsToTheCorrectEar() {
        double headroom = Math.pow(10, -18.0 / 20);
        for (int ch = 0; ch < 12; ch++) {
            if (ch == 3) continue;
            MatrixDownmixer engine = new MatrixDownmixer(48_000, 4);
            ByteBuffer input = pcm(173 * 48);
            input.putFloat(ch * 4, 1);
            ByteBuffer output = pcm(engine.outputBytes(input.remaining()));
            engine.process(input, output);
            assertEquals(173 * 8, output.position());
            assertEquals(0, output.getFloat(171 * 8), 0);
            boolean left = ch == 0 || ch == 4 || ch == 6 || ch == 8 || ch == 10;
            assertEquals(ch == 2 ? headroom / Math.sqrt(2) : left ? headroom : 0,
                    output.getFloat(172 * 8), 1e-7);
            assertEquals(ch == 2 ? headroom / Math.sqrt(2) : left ? 0 : headroom,
                    output.getFloat(172 * 8 + 4), 1e-7);
        }
    }

    @Test public void lfeIsLowPassedAndEqualInBothEars() {
        assertEquals(0.2851, lfeAmplitude(0), 0.0002);
        assertTrue(lfeAmplitude(1000) < lfeAmplitude(50) / 2000);
    }

    private double lfeAmplitude(int frequency) {
        MatrixDownmixer engine = new MatrixDownmixer(48_000, 4);
        ByteBuffer source = pcm(48_000 * 48);
        for (int i = 0; i < 48_000; i++) {
            source.putFloat(i * 48 + 12,
                    frequency == 0 ? 1 : (float) Math.sin(2 * Math.PI * frequency * i / 48_000));
        }
        ByteBuffer stereo = pcm(engine.outputBytes(source.remaining()));
        engine.process(source, stereo);
        double peak = 0;
        for (int i = 24_000; i < 48_000; i++) {
            float left = stereo.getFloat(i * 8);
            assertEquals(left, stereo.getFloat(i * 8 + 4), 0);
            peak = Math.max(peak, Math.abs(left));
        }
        return peak;
    }

    @Test public void outputIsStableAcrossChunkingAndSeek() {
        byte[] input = new byte[600 * 24];
        for (int i = 0; i < input.length; i++) input[i] = (byte) (i * 137);
        ByteBuffer expected = pcm(600 * 4);
        new MatrixDownmixer(44_100, 2).process(ByteBuffer.wrap(input), expected);
        ByteBuffer actual = pcm(expected.capacity());
        MatrixDownmixer chunked = new MatrixDownmixer(44_100, 2);
        for (int at = 0; at < input.length; at += 37) {
            int take = Math.min(37, input.length - at);
            int bytes = chunked.outputBytes(take);
            int before = actual.position();
            chunked.process(ByteBuffer.wrap(input, at, take), actual);
            assertEquals(bytes, actual.position() - before);
        }
        assertArrayEquals(expected.array(), actual.array());
        chunked.flush();
        actual.clear();
        byte[] zeros = new byte[input.length];
        chunked.process(ByteBuffer.wrap(zeros), actual);
        assertArrayEquals(new byte[actual.capacity()], actual.array());
    }

    @Test public void fixtureKeepsOriginalArraysAndConfigurationOwnsProcessor() throws Exception {
        Sink fake = new Sink();
        SinkBinding shape = SinkBinding.fromCandidate(Sink.class.getDeclaredMethod("configureRenamed",
                SinkBinding.CONFIGURE_PARAMETERS));
        Processor[] stock = fake.toIntPcmAvailableAudioProcessors;
        Processor[] floatStock = fake.toFloatPcmAvailableAudioProcessors;
        try (var attached = shape.attach(fake)) {
            assertNotNull(attached);
            fake.configureRenamed(2, 12, 48000, 0, null, 0, 0);
        }
        assertSame(stock, fake.toIntPcmAvailableAudioProcessors);
        assertSame(floatStock, fake.toFloatPcmAvailableAudioProcessors);
        assertEquals(24, fake.configuration.inputPcmFrameSize);
        assertEquals(4, fake.configuration.outputPcmFrameSize);
        Processor last = fake.configuration.availableAudioProcessors[stock.length];
        last.flush();
        last.queueInput(pcm(24 * 180));
        assertEquals(4 * 180, last.getOutput().remaining());
        last.queueEndOfStream();
        assertTrue(last.isEnded());
        last.reset();
        assertFalse(last.isActive());
        fake.tunneling = true;
        assertNull(shape.attach(fake));
        assertFalse(SinkBinding.accepts(18, 12, 48_000, null));
        assertFalse(SinkBinding.accepts(2, 2, 48_000, null));
        assertFalse(SinkBinding.accepts(2, 12, 48_000, new int[12]));
        assertTrue(SinkBinding.accepts(0x20000000, 12, 48_000, null));
    }

    public interface Processor {
        ByteBuffer EMPTY_BUFFER = ByteBuffer.allocateDirect(0);
        PcmFormat configure(PcmFormat format);
        void flush();
        ByteBuffer getOutput();
        boolean isActive();
        boolean isEnded();
        void queueEndOfStream();
        void queueInput(ByteBuffer buffer);
        void reset();
    }

    public static final class PcmFormat {
        public final int sampleRate, channelCount, encoding;
        public PcmFormat(int rate, int channels, int encoding) {
            sampleRate = rate;
            channelCount = channels;
            this.encoding = encoding;
        }
    }

    public static class PassThrough implements Processor {
        public PcmFormat configure(PcmFormat format) { return format; }
        public void flush() {}
        public ByteBuffer getOutput() { return EMPTY_BUFFER; }
        public boolean isActive() { return false; }
        public boolean isEnded() { return true; }
        public void queueEndOfStream() {}
        public void queueInput(ByteBuffer buffer) {}
        public void reset() {}
    }
    static final class ResamplingAudioProcessor extends PassThrough {}
    static final class ChannelMappingAudioProcessor extends PassThrough {}
    static final class TrimmingAudioProcessor extends PassThrough {}
    static final class FloatResamplingAudioProcessor extends PassThrough {}

    public static final class Sink {
        final Processor[] toIntPcmAvailableAudioProcessors = {
                new ResamplingAudioProcessor(), new ChannelMappingAudioProcessor(), new TrimmingAudioProcessor()
        };
        final Processor[] toFloatPcmAvailableAudioProcessors = {new FloatResamplingAudioProcessor()};
        boolean tunneling;
        Configuration configuration;
        static int channelMaskRenamed(int channels, boolean pcm) { return channels == 12 ? 743676 : 12; }

        public void configureRenamed(int format, int channels, int rate, int buffer,
                              int[] map, int delay, int padding) {
            var input = new PcmFormat(rate, channels, format);
            var output = input;
            for (Processor processor : toIntPcmAvailableAudioProcessors) {
                var next = processor.configure(output);
                if (processor.isActive()) output = next;
            }
            configuration = new Configuration(toIntPcmAvailableAudioProcessors,
                    input.channelCount * 2, output.channelCount * 2);
        }

        static final class Configuration {
            final Processor[] availableAudioProcessors;
            final int inputPcmFrameSize, outputPcmFrameSize;
            Configuration(Processor[] processors, int input, int output) {
                availableAudioProcessors = processors;
                inputPcmFrameSize = input;
                outputPcmFrameSize = output;
            }
        }
    }
}
