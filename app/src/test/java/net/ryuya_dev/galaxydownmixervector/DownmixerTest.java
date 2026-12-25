package net.ryuya_dev.galaxydownmixervector;

import static org.junit.Assert.*;

import android.content.SharedPreferences;
import java.lang.reflect.Proxy;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.HashMap;
import java.util.Map;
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
        assertFalse(last.isEnded());
        assertEquals(172 * 4, last.getOutput().remaining());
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

    private static Processor processor(DspRuntime runtime, int rate, int encoding) throws Exception {
        var shape = new ExoProcessor.Shape(Processor.class, PcmFormat.class);
        var processor = (Processor) new ExoProcessor(shape, runtime).asHostProcessor();
        processor.configure(new PcmFormat(rate, 12, encoding));
        processor.flush();
        return processor;
    }

    @Test public void endOfStreamDrainsLastImpulseExactlyOnceAfterPendingOutput() throws Exception {
        var processor = processor(null, 48_000, MatrixDownmixer.PCM_FLOAT);
        var input = pcm(48 * 201);
        input.putFloat(48 * 200, 1);
        processor.queueInput(input);
        processor.queueEndOfStream();
        processor.queueEndOfStream();
        assertFalse(processor.isEnded());
        assertEquals(201 * 8, processor.getOutput().remaining());
        assertFalse(processor.isEnded());
        var tail = processor.getOutput();
        assertEquals(172 * 8, tail.remaining());
        assertEquals(0, tail.getFloat(170 * 8), 0);
        assertEquals(Math.pow(10, -18.0 / 20), tail.getFloat(171 * 8), 1e-7);
        assertEquals(0, tail.getFloat(171 * 8 + 4), 0);
        assertTrue(processor.isEnded());
        processor.queueEndOfStream();
        assertEquals(0, processor.getOutput().remaining());
    }

    @Test public void shortStreamsScaleDelayAndFlushDiscardsOldTail() throws Exception {
        var processor = processor(null, 96_000, MatrixDownmixer.PCM_16);
        processor.queueInput(pcm(24).putShort(0, (short) 16384));
        var first = processor.getOutput();
        processor.queueEndOfStream();
        assertEquals(0, first.getShort(0));
        var tail = processor.getOutput();
        assertEquals(344 * 4, tail.remaining());
        assertTrue(tail.getShort(343 * 4) > 0);
        processor.flush();
        processor.queueInput(pcm(24));
        processor.queueEndOfStream();
        processor.flush();
        processor.queueInput(pcm(23));
        processor.queueEndOfStream();
        assertTrue(processor.isEnded());
        assertFalse(processor.getOutput().hasRemaining());
    }

    @Test public void unrelatedMutePreservesBiquadHistory() {
        var reference = new MatrixDownmixer(48_000, MatrixDownmixer.PCM_FLOAT);
        var changed = new MatrixDownmixer(48_000, MatrixDownmixer.PCM_FLOAT);
        String apo = "Filter: ON PK Fc 700 Hz Gain 9 dB Q 4";
        for (var matrix : new MatrixDownmixer[]{reference, changed}) {
            matrix.correction(EqProfile.parse(apo), false, 0);
            matrix.process(pcm(173 * 48).putFloat(0, 1), pcm(173 * 8));
        }
        changed.correction(EqProfile.parse(apo), false, 1 << 11);
        var expected = pcm(64 * 8);
        var actual = pcm(64 * 8);
        reference.process(pcm(64 * 48), expected);
        changed.process(pcm(64 * 48), actual);
        assertNotEquals(0, expected.getFloat(0), 0);
        assertArrayEquals(expected.array(), actual.array());
    }

    private static SharedPreferences preferences(Map<String, Object> values) {
        return (SharedPreferences) Proxy.newProxyInstance(SharedPreferences.class.getClassLoader(),
                new Class<?>[]{SharedPreferences.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "contains" -> values.containsKey(args[0]);
                    case "getString", "getBoolean", "getInt" -> values.getOrDefault(args[0], args[1]);
                    default -> throw new AssertionError(method);
                });
    }

    @Test public void initialBufferUsesSavedMuteSwapAndEqualizer() throws Exception {
        var prefs = preferences(Map.of(DspRuntime.MUTE, 1 << 1, DspRuntime.swapKey("default"), true,
                DspRuntime.eqKey("default"), "Preamp: -6.0206 dB"));
        var processor = processor(new DspRuntime(() -> prefs, new GenerationWorkers()), 48_000, MatrixDownmixer.PCM_FLOAT);
        processor.queueInput(pcm(173 * 48).putFloat(0, 1).putFloat(4, 1));
        var stereo = processor.getOutput();
        assertEquals(0, stereo.getFloat(172 * 8), 0);
        assertEquals(0.5 * Math.pow(10, -18.0 / 20), stereo.getFloat(172 * 8 + 4), 1e-7);
    }

    @Test public void editorAndPlaybackShareDeviceRouteAndDefaultFallback() {
        Map<String, Object> values = new HashMap<>();
        var prefs = preferences(values);
        var old = DspRuntime.Settings.FLAT;
        for (String key : new String[]{"default", "bluetooth", "device_1"}) {
            String text = "Preamp: -" + key.length() + " dB";
            boolean swap = key.equals("bluetooth");
            values.put(DspRuntime.eqKey(key), text);
            values.put(DspRuntime.swapKey(key), swap);
            assertEquals(key, DspRuntime.profileKey(prefs, "device_1", "bluetooth"));
            var settings = DspRuntime.snapshot(prefs, "device_1", "bluetooth", old);
            assertEquals(text, settings.apo());
            assertEquals(swap, settings.swap());
            assertSame(settings, DspRuntime.snapshot(prefs, "device_1", "bluetooth", settings));
            old = settings;
        }
        values.put(DspRuntime.eqKey("device_1"), "");
        assertEquals("device_1", DspRuntime.profileKey(prefs, "device_1", "bluetooth"));
        values.remove(DspRuntime.eqKey("device_1"));
        assertEquals("bluetooth", DspRuntime.profileKey(prefs, "device_1", "bluetooth"));
        values.remove(DspRuntime.eqKey("bluetooth"));
        assertEquals("default", DspRuntime.profileKey(prefs, "device_1", "bluetooth"));
    }
}
