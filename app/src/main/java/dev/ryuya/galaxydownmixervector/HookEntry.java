package dev.ryuya.galaxydownmixervector;

import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.util.Log;
import io.github.libxposed.api.XposedInterface.HookHandle;
import io.github.libxposed.api.XposedModule;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

public final class HookEntry extends XposedModule {
    static final String TARGET = "com.apple.android.music";
    private static final String TAG = "GalaxyDownmixerVector";
    private final ReloadGate gate = new ReloadGate();
    private volatile Method installed;
    private volatile SharedPreferences preferences;
    private boolean targetProcess;
    private boolean attempted;

    @Override public void onModuleLoaded(ModuleLoadedParam param) {
        targetProcess = TARGET.equals(param.getProcessName());
    }

    @Override public synchronized void onPackageReady(PackageReadyParam param) {
        if (attempted || !targetProcess || !param.isFirstPackage() || !TARGET.equals(param.getPackageName())) return;
        attempted = true;
        try {
            ApplicationInfo info = param.getApplicationInfo();
            var apkPaths = new ArrayList<String>();
            apkPaths.add(info.sourceDir);
            if (info.splitSourceDirs != null) apkPaths.addAll(List.of(info.splitSourceDirs));
            install(AppleDexResolver.resolve(param.getClassLoader(), apkPaths.toArray(new String[0])), List.of());
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            Log.i(TAG, "Apple Music PCM layout unavailable; kept stock audio", error);
        }
    }

    @Override public boolean onHotReloading(HotReloadingParam param) {
        Method hostMethod = installed;
        if (hostMethod == null || !gate.retire()) return false;
        param.setSavedInstanceState(new Object[]{hostMethod});
        preferences = null;
        return true;
    }

    @Override public void onHotReloaded(HotReloadedParam param) {
        if (!TARGET.equals(param.getProcessName()) || !(param.getSavedInstanceState() instanceof Object[] state)
                || state.length != 1 || !(state[0] instanceof Method method)) {
            param.getOldHookHandles().forEach(HookHandle::unhook);
            throw new IllegalStateException("Missing Apple Music reload state");
        }
        try {
            install(SinkBinding.fromCandidate(method), param.getOldHookHandles());
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            throw new IllegalStateException("Could not reload Apple Music audio hooks", error);
        }
    }

    private void install(SinkBinding binding, List<HookHandle> previous) throws ReflectiveOperationException {
        var hooks = new HookInstaller(this, previous);
        try {
            new TrackRouting(binding).install(this, binding.configure.getDeclaringClass().getClassLoader(), hooks);
            hooks.add(binding.configure, "apple-music-stereo-matrix", chain -> {
                if (!SinkBinding.accepts((Integer) chain.getArg(0), (Integer) chain.getArg(1),
                        (Integer) chain.getArg(2), chain.getArg(4)) || !gate.enter()) {
                    return chain.proceed();
                }
                try {
                    if (!enabled()) return chain.proceed();
                    SinkBinding.ScopedProcessors processors;
                    try {
                        processors = binding.attach(chain.getThisObject(), gate);
                    } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
                        Log.w(TAG, "Could not attach PCM matrix", error);
                        return chain.proceed();
                    }
                    if (processors == null) return chain.proceed();
                    try {
                        return chain.proceed();
                    } finally {
                        try { processors.close(); }
                        catch (ReflectiveOperationException | RuntimeException error) {
                            Log.e(TAG, "Could not restore host processor arrays", error);
                        }
                    }
                } finally {
                    gate.leave();
                }
            });
            hooks.finish();
            gate.open();
            installed = binding.configure;
            Log.i(TAG, "Apple Music PCM hook ready, version=" + BuildConfig.VERSION_NAME);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            hooks.clear();
            throw error;
        }
    }

    private boolean enabled() {
        try {
            SharedPreferences cached = preferences;
            if (cached == null) {
                cached = getRemotePreferences(SettingsActivity.GROUP);
                preferences = cached;
            }
            return cached.getBoolean(SettingsActivity.ENABLED, false);
        } catch (RuntimeException error) {
            return false;
        }
    }
}
