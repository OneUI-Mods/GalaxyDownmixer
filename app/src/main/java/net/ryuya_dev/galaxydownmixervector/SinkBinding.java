package net.ryuya_dev.galaxydownmixervector;

import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;

final class SinkBinding {
    private static final int PCM_24 = 0x20000000;
    private static final int PCM_32 = 0x30000000;
    private static final int JAVA_7_1_4_MASK = 0x2d63f << 2;
    static final Class<?>[] CONFIGURE_PARAMETERS = {int.class, int.class, int.class, int.class,
            int[].class, int.class, int.class};

    final Method configure;
    final Class<?> configurationClass;
    private final Field integerProcessors, floatProcessors, tunneling, availableProcessors;
    private final ExoProcessor.Shape shape;

    static boolean hasProcessorFields(Class<?> sink) throws NoSuchFieldException {
        var ints = sink.getDeclaredField("toIntPcmAvailableAudioProcessors").getType();
        var floats = sink.getDeclaredField("toFloatPcmAvailableAudioProcessors").getType();
        return ints.isArray() && ints == floats && ints.getComponentType().isInterface();
    }

    static SinkBinding fromCandidate(Method configure) throws ReflectiveOperationException {
        Class<?> sink = configure.getDeclaringClass();
        Class<?> processor = sink.getDeclaredField("toFloatPcmAvailableAudioProcessors").getType().getComponentType();
        if (processor == null || !processor.isInterface()) throw new NoSuchFieldException("PCM processor array");
        Class<?> format = null;
        for (Method method : processor.getMethods()) {
            Class<?> output = method.getReturnType();
            if (method.getParameterCount() == 1 && output == method.getParameterTypes()[0] && !output.isPrimitive()) {
                if (format != null) throw new NoSuchMethodException("Ambiguous AudioProcessor format");
                format = output;
            }
        }
        if (format == null) throw new NoSuchMethodException("AudioProcessor format");
        return new SinkBinding(configure, processor, format);
    }

    private SinkBinding(Method configure, Class<?> processor, Class<?> format) throws ReflectiveOperationException {
        Class<?> sink = configure.getDeclaringClass();
        shape = new ExoProcessor.Shape(processor, format);
        this.configure = configure;
        if (configure.getReturnType() != void.class || Modifier.isStatic(configure.getModifiers())
                || !Arrays.equals(configure.getParameterTypes(), CONFIGURE_PARAMETERS)) {
            throw new NoSuchMethodException("DefaultAudioSink.configure");
        }
        Method channelConfig = null;
        for (Method method : sink.getDeclaredMethods()) {
            if (!Modifier.isStatic(method.getModifiers()) || method.getReturnType() != int.class
                    || !Arrays.equals(method.getParameterTypes(), new Class<?>[]{int.class, boolean.class})) continue;
            if (channelConfig != null) throw new NoSuchMethodException("Ambiguous channel mask helper");
            channelConfig = method;
        }
        if (channelConfig == null) throw new NoSuchMethodException("Channel mask helper");
        channelConfig.setAccessible(true);
        if (!Integer.valueOf(JAVA_7_1_4_MASK).equals(channelConfig.invoke(null, 12, true))
                || !Integer.valueOf(12).equals(channelConfig.invoke(null, 2, true))) {
            throw new NoSuchMethodException("Unexpected channel layout");
        }
        integerProcessors = field(sink, "toIntPcmAvailableAudioProcessors", shape.arrayType);
        floatProcessors = field(sink, "toFloatPcmAvailableAudioProcessors", shape.arrayType);
        tunneling = field(sink, "tunneling", boolean.class);
        configurationClass = sink.getClassLoader().loadClass(sink.getName() + "$Configuration");
        availableProcessors = field(configurationClass, "availableAudioProcessors", shape.arrayType);
        field(configurationClass, "inputPcmFrameSize", int.class);
        field(configurationClass, "outputPcmFrameSize", int.class);
    }

    static boolean accepts(int encoding, int channels, int sampleRate, Object remap) {
        return channels == MatrixDownmixer.CHANNELS && sampleRate >= 32_000 && sampleRate <= 192_000
                && remap == null
                && (encoding == MatrixDownmixer.PCM_16 || encoding == PCM_24 || encoding == PCM_32);
    }

    boolean hasMatrix(Object configuration) {
        if (!configurationClass.isInstance(configuration)) return false;
        try {
            Object[] processors = (Object[]) availableProcessors.get(configuration);
            return processors != null && processors.length > 0
                    && ExoProcessor.isActiveMatrix(processors[processors.length - 1]);
        } catch (IllegalAccessException error) {
            return false;
        }
    }

    ScopedProcessors attach(Object sink) throws ReflectiveOperationException { return attach(sink, null, null); }

    ScopedProcessors attach(Object sink, ReloadGate gate, DspRuntime runtime) throws ReflectiveOperationException {
        if (tunneling.getBoolean(sink)) return null;
        Object intOriginal = integerProcessors.get(sink);
        Object floatOriginal = floatProcessors.get(sink);
        if (intOriginal == null || floatOriginal == null
                || Array.getLength(intOriginal) < 3 || Array.getLength(floatOriginal) != 1
                || !stage(intOriginal, 0, "ResamplingAudioProcessor")
                || !stage(intOriginal, 1, "ChannelMappingAudioProcessor")
                || !stage(intOriginal, 2, "TrimmingAudioProcessor")
                || !stage(floatOriginal, 0, "FloatResamplingAudioProcessor")) return null;
        Object intExtended = append(intOriginal, runtime);
        Object floatExtended = append(floatOriginal, runtime);
        integerProcessors.set(sink, intExtended);
        try {
            floatProcessors.set(sink, floatExtended);
        } catch (IllegalAccessException | RuntimeException e) {
            integerProcessors.set(sink, intOriginal);
            throw e;
        }
        if (gate != null) gate.track(Array.get(intExtended, Array.getLength(intOriginal)),
                Array.get(floatExtended, Array.getLength(floatOriginal)));
        return new ScopedProcessors(sink, intOriginal, floatOriginal);
    }

    private static boolean stage(Object array, int index, String name) {
        Object item = Array.get(array, index);
        return item != null && item.getClass().getSimpleName().equals(name);
    }

    private Object append(Object original, DspRuntime runtime) {
        int length = Array.getLength(original);
        Object result = Array.newInstance(shape.processor, length + 1);
        System.arraycopy(original, 0, result, 0, length);
        Array.set(result, length, new ExoProcessor(shape, runtime).asHostProcessor());
        return result;
    }

    private static Field field(Class<?> owner, String name, Class<?> type) throws ReflectiveOperationException {
        Field field = owner.getDeclaredField(name);
        if (field.getType() != type || Modifier.isStatic(field.getModifiers())) throw new NoSuchFieldException(name);
        field.setAccessible(true);
        return field;
    }

    final class ScopedProcessors implements AutoCloseable {
        private final Object sink, intOriginal, floatOriginal;

        ScopedProcessors(Object sink, Object intOriginal, Object floatOriginal) {
            this.sink = sink;
            this.intOriginal = intOriginal;
            this.floatOriginal = floatOriginal;
        }

        @Override public void close() throws IllegalAccessException {
            try {
                integerProcessors.set(sink, intOriginal);
            } finally {
                floatProcessors.set(sink, floatOriginal);
            }
        }
    }
}
