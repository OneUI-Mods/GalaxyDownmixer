package net.ryuya_dev.galaxydownmixervector;

import java.lang.reflect.Constructor;
import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

final class ExoProcessor implements InvocationHandler {
    private final Shape shape;
    private MatrixDownmixer pending;
    private MatrixDownmixer running;
    private ByteBuffer output;
    private ByteBuffer storage;
    private ByteBuffer tail;
    private boolean ended;
    private final DspRuntime runtime;
    private final MatrixMeter meter = new MatrixMeter();
    private DspRuntime.Settings applied = DspRuntime.Settings.FLAT;
    private MeterProvider.Writer meterWriter;
    private long publishAt;

    ExoProcessor(Shape shape, DspRuntime runtime) {
        this.shape = shape;
        this.runtime = runtime;
        output = storage = tail = shape.empty;
    }

    Object asHostProcessor() {
        return Proxy.newProxyInstance(shape.processor.getClassLoader(),
                new Class<?>[]{shape.processor}, this);
    }

    static boolean isActiveMatrix(Object instance) {
        return instance != null && Proxy.isProxyClass(instance.getClass())
                && Proxy.getInvocationHandler(instance) instanceof ExoProcessor matrix
                && matrix.pending != null;
    }

    @Override public Object invoke(Object proxy, Method method, Object[] args) throws ReflectiveOperationException {
        return switch (method.getName()) {
            case "configure" -> configure(args[0]);
            case "isActive" -> pending != null;
            case "queueInput" -> {
                queueInput((ByteBuffer) args[0]);
                yield null;
            }
            case "getOutput" -> {
                if (output.hasRemaining()) {
                    ByteBuffer result = output;
                    output = shape.empty;
                    yield result;
                }
                ByteBuffer result = tail;
                tail = shape.empty;
                yield result;
            }
            case "queueEndOfStream" -> {
                if (!ended && running != null && running.tailBytes() > 0) {
                    // 未取得の通常出力と、ホストへ渡した直後のバッファを上書きしない。
                    tail = ByteBuffer.allocateDirect(running.tailBytes()).order(ByteOrder.LITTLE_ENDIAN);
                    running.drain(tail);
                    tail.flip();
                    if (meterWriter != null) meter.publish(meterWriter);
                }
                ended = true;
                yield null;
            }
            case "isEnded" -> ended && !output.hasRemaining() && !tail.hasRemaining();
            case "flush" -> {
                flush();
                yield null;
            }
            case "reset" -> {
                pending = null;
                storage = shape.empty;
                flush();
                yield null;
            }
            case "hashCode" -> System.identityHashCode(proxy);
            case "equals" -> proxy == args[0];
            case "toString" -> "Galaxy Downmixer PCM";
            default -> throw new UnsupportedOperationException(method.toString());
        };
    }

    private Object configure(Object inputFormat) throws ReflectiveOperationException {
        int channels = shape.channels.getInt(inputFormat);
        int rate = shape.sampleRate.getInt(inputFormat);
        int encoding = shape.encoding.getInt(inputFormat);
        pending = null;
        if (channels != MatrixDownmixer.CHANNELS || rate < 32_000 || rate > 192_000
                || (encoding != MatrixDownmixer.PCM_16 && encoding != MatrixDownmixer.PCM_FLOAT)) {
            // Apple Music は最後の configure() の戻り値も直接参照する。
            return inputFormat;
        }
        if (runtime != null) runtime.prepareSettings();
        pending = new MatrixDownmixer(rate, encoding);
        return shape.formatConstructor.newInstance(rate, 2, encoding);
    }

    private void queueInput(ByteBuffer input) {
        if (running == null) throw new IllegalStateException("PCM processor is inactive");
        long now = 0;
        if (runtime != null) {
            DspRuntime.Settings current = runtime.settings();
            if (current != applied) apply(current);
            MeterProvider.Writer writer = runtime.meter();
            if (writer != null) {
                now = android.os.SystemClock.elapsedRealtime();
                if (!writer.visible(now)) writer = null;
            }
            if (writer != meterWriter) {
                meter.clear();
                meterWriter = writer;
                publishAt = now + 100;
                running.meter(writer == null ? null : meter);
            }
        }
        int size = running.outputBytes(input.remaining());
        if (storage.capacity() < size) {
            storage = ByteBuffer.allocateDirect(size).order(ByteOrder.LITTLE_ENDIAN);
        }
        if (size == 0) {
            running.process(input, shape.empty);
            output = shape.empty;
            return;
        }
        storage.clear();
        running.process(input, storage);
        if (meterWriter != null && now >= publishAt) {
            meter.publish(meterWriter);
            publishAt = now + 100;
        }
        storage.flip();
        output = storage;
    }

    private void apply(DspRuntime.Settings current) {
        running.correction(current.profile(), current.swap(), current.muteMask());
        applied = current;
    }

    private void flush() {
        output = tail = shape.empty;
        ended = false;
        running = pending;
        applied = DspRuntime.Settings.FLAT;
        meterWriter = null;
        meter.clear();
        if (running != null) {
            running.flush();
            apply(runtime == null ? DspRuntime.Settings.FLAT : runtime.settings());
            running.meter(null);
        }
    }

    static final class Shape {
        final Class<?> processor, arrayType;
        final Constructor<?> formatConstructor;
        final Field channels, sampleRate, encoding;
        final ByteBuffer empty;

        Shape(Class<?> processor, Class<?> format) throws ReflectiveOperationException {
            this.processor = processor;
            if (!processor.isInterface()) throw new NoSuchMethodException("AudioProcessor interface");
            arrayType = Array.newInstance(processor, 0).getClass();
            method("configure", format, format);
            method("queueInput", void.class, ByteBuffer.class);
            method("getOutput", ByteBuffer.class);
            method("isActive", boolean.class);
            method("isEnded", boolean.class);
            method("queueEndOfStream", void.class);
            method("flush", void.class);
            method("reset", void.class);
            if (processor.getMethods().length != 8) throw new NoSuchMethodException("AudioProcessor ABI");
            formatConstructor = format.getConstructor(int.class, int.class, int.class);
            channels = intField(format, "channelCount");
            sampleRate = intField(format, "sampleRate");
            encoding = intField(format, "encoding");
            Field emptyBuffer = processor.getField("EMPTY_BUFFER");
            if (emptyBuffer.getType() != ByteBuffer.class
                    || !(emptyBuffer.get(null) instanceof ByteBuffer buffer) || buffer.hasRemaining()) {
                throw new NoSuchFieldException("EMPTY_BUFFER");
            }
            empty = buffer;
        }

        private void method(String name, Class<?> returns, Class<?>... args) throws ReflectiveOperationException {
            if (processor.getMethod(name, args).getReturnType() != returns) throw new NoSuchMethodException(name);
        }

        private static Field intField(Class<?> owner, String name) throws ReflectiveOperationException {
            Field field = owner.getField(name);
            if (field.getType() != int.class || java.lang.reflect.Modifier.isStatic(field.getModifiers())) {
                throw new NoSuchFieldException(name);
            }
            return field;
        }
    }
}
