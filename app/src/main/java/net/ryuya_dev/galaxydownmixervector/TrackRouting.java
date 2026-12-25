package net.ryuya_dev.galaxydownmixervector;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.os.Build;
import androidx.annotation.RequiresApi;
import dev.ryuya.xposedkit.AutoDeoptSession;
import dev.ryuya.xposedkit.InlineDeoptimizer;
import io.github.libxposed.api.XposedModule;
import java.lang.reflect.Method;
import java.util.List;

/** 変換後のステレオトラックだけに Android の空間オーディオ設定を適用する。 */
final class TrackRouting {
    private final ThreadLocal<Boolean> creatingMatrixTrack = new ThreadLocal<>();
    private final SinkBinding binding;
    private final DspRuntime runtime;

    TrackRouting(SinkBinding binding, DspRuntime runtime) { this.binding = binding; this.runtime = runtime; }

    /** 解析と登録で同じメソッドを対象にする。 */
    record TrackMethods(Method create, Method reuses) { }

    static TrackMethods trackMethods(SinkBinding binding, ClassLoader loader) throws ReflectiveOperationException {
        Class<?> config = binding.configurationClass;
        Class<?> attributes = loader.loadClass(binding.configure.getDeclaringClass().getPackage().getName()
                + ".AudioAttributes");
        Method create = config.getMethod("buildAudioTrack", boolean.class, attributes, int.class);
        Method reuses = config.getMethod("canReuseAudioTrack", config);
        return new TrackMethods(create, reuses);
    }

    void install(XposedModule module, ClassLoader loader, HookInstaller hooks, AutoDeoptSession deoptSession)
            throws ReflectiveOperationException {
        Class<?> config = binding.configurationClass;
        TrackMethods methods = trackMethods(binding, loader);
        Method create = methods.create();
        Method reuses = methods.reuses();
        Class<?> attributes = create.getParameterTypes()[1];
        Method createV21 = config.getDeclaredMethod("createAudioTrackV21", boolean.class, attributes, int.class);
        Class<?> sink = binding.configure.getDeclaringClass();
        Method initialize = sink.getDeclaredMethod("initialize", long.class);
        Method handleBuffer = sink.getMethod("handleBuffer", java.nio.ByteBuffer.class, long.class);
        if (create.getReturnType() != AudioTrack.class || reuses.getReturnType() != boolean.class
                || createV21.getReturnType() != AudioTrack.class || initialize.getReturnType() != void.class
                || handleBuffer.getReturnType() != boolean.class) {
            throw new NoSuchMethodException("Apple Music track routing");
        }
        if (Build.VERSION.SDK_INT >= 32) installSpatialization(hooks);
        hooks.add(create, "apple-music-matrix-track", chain -> {
            if (!binding.hasMatrix(chain.getThisObject())) return chain.proceed();
            Boolean previous = creatingMatrixTrack.get();
            creatingMatrixTrack.set(true);
            try {
                Object result = chain.proceed();
                if (result instanceof AudioTrack track) runtime.track(track);
                return result;
            } finally {
                if (previous == null) creatingMatrixTrack.remove();
                else creatingMatrixTrack.set(previous);
            }
        });
        hooks.add(reuses, "apple-music-matrix-track-reuse", chain ->
                binding.hasMatrix(chain.getThisObject()) != binding.hasMatrix(chain.getArg(0))
                        ? false : chain.proceed());
        List<Method> targets = List.of(createV21, initialize, handleBuffer);
        if (deoptSession != null) {
            deoptSession.deoptimizeSync(targets);
            deoptSession.deoptimizeClassesSync(sink, config);
        } else {
            InlineDeoptimizer.deoptimizeExecutables(module, targets);
        }
    }

    @RequiresApi(32)
    private void installSpatialization(HookInstaller hooks) throws NoSuchMethodException {
        var constructor = AudioTrack.class.getConstructor(AudioAttributes.class, AudioFormat.class,
                int.class, int.class, int.class);
        hooks.add(constructor, "apple-music-matrix-attributes", chain -> {
                    if (!Boolean.TRUE.equals(creatingMatrixTrack.get())
                            || !(chain.getArg(0) instanceof AudioAttributes original)
                            || !(chain.getArg(1) instanceof AudioFormat format)
                            || format.getChannelMask() != AudioFormat.CHANNEL_OUT_STEREO) {
                        return chain.proceed();
                    }
                    AudioAttributes stereo = new AudioAttributes.Builder(original)
                            .setSpatializationBehavior(AudioAttributes.SPATIALIZATION_BEHAVIOR_NEVER)
                            .build();
                    Object[] args = chain.getArgs().toArray();
                    args[0] = stereo;
                    return chain.proceed(args);
                });
    }
}
