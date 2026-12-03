package net.ryuya_dev.galaxydownmixervector;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import dalvik.system.DexClassLoader;
import java.io.File;
import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assume.assumeTrue;

/** Runs actual host configure() from a locally supplied APK, without creating an AudioTrack. */
@RunWith(AndroidJUnit4.class)
public final class AppleSinkProbe {
    private static final String AUDIO = "com.google.android.exoplayer2.audio.";

    @Test public void handlesSixPcmFormatsAndReturnsToStock() throws Exception {
        var context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        var file = new File(context.getCacheDir(), "apple-music-fixture.apk");
        assumeTrue(file.isFile());
        ClassLoader loader = new DexClassLoader(file.getAbsolutePath(), null, null, context.getClassLoader());
        SinkBinding binding = AppleDexResolver.resolve(loader, new String[]{file.getAbsolutePath()});
        Class<?> sinkClass = binding.configure.getDeclaringClass();
        Class<?> processor = loader.loadClass(AUDIO + "AudioProcessor");
        Class<?> capabilities = loader.loadClass(AUDIO + "AudioCapabilities");
        var ctor = sinkClass.getConstructor(capabilities, Array.newInstance(processor, 0).getClass(), boolean.class, boolean.class);
        check(SinkBinding.fromCandidate(binding.configure).configure.equals(binding.configure), "reload must reuse the exact host method");
        Method flush = processor.getMethod("flush");
        Method queue = processor.getMethod("queueInput", ByteBuffer.class);
        Method output = processor.getMethod("getOutput");
        for (int encoding : new int[]{2, 0x20000000, 0x30000000}) {
            for (boolean highRes : new boolean[]{false, true}) {
                Object sink = ctor.newInstance(null, Array.newInstance(processor, 0), highRes, false);
                Field intField = field(sinkClass, "toIntPcmAvailableAudioProcessors");
                Field floatField = field(sinkClass, "toFloatPcmAvailableAudioProcessors");
                Object intStock = intField.get(sink);
                Object floatStock = floatField.get(sink);
                int inputFrame = 12 * (encoding == 2 ? 2 : encoding == 0x20000000 ? 3 : 4);

                binding.configure.invoke(sink, encoding, 12, 48_000, 16384, null, 0, 0);
                Object stock = expectConfig(sink, inputFrame, highRes && encoding != 2 ? 48 : 24, 743676);
                check(!binding.hasMatrix(stock), "stock configuration marked as downmixed");
                try (var processors = binding.attach(sink)) {
                    check(processors != null, "could not attach");
                    binding.configure.invoke(sink, encoding, 12, 48_000, 16384, null, 0, 0);
                }
                check(intField.get(sink) == intStock && floatField.get(sink) == floatStock, "stock arrays not restored");
                boolean floats = highRes && encoding != 2;
                Object config = expectConfig(sink, inputFrame, floats ? 8 : 4, 12);
                check(binding.hasMatrix(config), "stereo configuration not marked as downmixed");
                Object array = field(config.getClass(), "availableAudioProcessors").get(config);
                Object matrix = Array.get(array, Array.getLength(array) - 1);
                check(Boolean.TRUE.equals(processor.getMethod("isActive").invoke(matrix)), "matrix inactive");

                flush.invoke(matrix);
                ByteBuffer input = ByteBuffer.allocateDirect((floats ? 48 : 24) * 173).order(ByteOrder.LITTLE_ENDIAN);
                if (floats) input.putFloat(8, 0.5f); else input.putShort(4, (short) 16384);
                queue.invoke(matrix, input);
                ByteBuffer rendered = ((ByteBuffer) output.invoke(matrix)).order(ByteOrder.LITTLE_ENDIAN);
                check(rendered.remaining() == (floats ? 8 : 4) * 173, "invalid output byte count");
                if (floats) {
                    check(rendered.getFloat(172 * 8) > 0 && rendered.getFloat(172 * 8)
                            == rendered.getFloat(172 * 8 + 4), "float center routing");
                } else {
                    check(rendered.getShort(172 * 4) > 0 && rendered.getShort(172 * 4)
                            == rendered.getShort(172 * 4 + 2), "PCM16 center routing");
                }
                binding.configure.invoke(sink, encoding, 12, 48_000, 16384, null, 0, 0);
                expectConfig(sink, inputFrame, floats ? 48 : 24, 743676);
                System.out.println("encoding=" + encoding + " highRes=" + highRes
                        + " inputFrame=" + inputFrame + " outputFrame=" + (floats ? 8 : 4) + " OK");
            }
        }
    }

    private static Object expectConfig(Object sink, int inputFrame, int outputFrame, int mask) throws Exception {
        Object config = field(sink.getClass(), "configuration").get(sink);
        check(field(config.getClass(), "inputPcmFrameSize").getInt(config) == inputFrame, "input frame size");
        check(field(config.getClass(), "outputPcmFrameSize").getInt(config) == outputFrame, "output frame size");
        check(field(config.getClass(), "outputChannelConfig").getInt(config) == mask, "output mask");
        return config;
    }

    private static Field field(Class<?> owner, String name) throws Exception {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static void check(boolean condition, String failure) {
        if (!condition) throw new AssertionError(failure);
    }
}
