package net.ryuya_dev.galaxydownmixervector;

import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.os.Process;
import android.util.Log;
import dev.ryuya.xposedkit.AutoDeoptSession;
import io.github.libxposed.api.XposedInterface.ExceptionMode;
import io.github.libxposed.api.XposedInterface.HookHandle;
import io.github.libxposed.api.XposedModule;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.Method;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Apple Music 向けの Xposed フックエントリポイント。
 * 永続キャッシュ・バックグラウンド DexKit 解析・CrashGuard 保護を統合し、
 * メインスレッドでの全 APK 同期スキャンと連続クラッシュを抑止する。
 */
public final class HookEntry extends XposedModule {
    static final String TARGET = "com.apple.android.music";
    private static final String TAG = "GalaxyDownmixerVector";
    private final ReloadGate gate = new ReloadGate();
    private final DspRuntime dsp = new DspRuntime(this::remotePreferences);
    private volatile Method installed;
    private volatile SharedPreferences preferences;
    private volatile CrashGuard crashGuard;
    private volatile AutoDeoptSession deoptSession;
    private volatile boolean retired;
    private Method bootstrapAttach;
    private boolean targetProcess;
    private boolean attempted;

    @Override public void onModuleLoaded(ModuleLoadedParam param) {
        targetProcess = TARGET.equals(param.getProcessName());
        AppleDexResolver.configureModule(safeModuleInfo());
    }

    private ApplicationInfo safeModuleInfo() {
        try {
            return getModuleApplicationInfo();
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    @Override public synchronized void onPackageReady(PackageReadyParam param) {
        if (attempted || !targetProcess || !param.isFirstPackage() || !TARGET.equals(param.getPackageName())) return;
        attempted = true;
        ClassLoader hostLoader = param.getClassLoader();
        AtomicBoolean bootstrapped = new AtomicBoolean(false);
        try {
            // Application.attach 時に DE ストレージ Context を取得し、CrashGuard とキャッシュ判定を行う
            Method attach = Application.class.getDeclaredMethod("attach", Context.class);
            hook(attach).setId("apple-music-bootstrap").setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                Object result = chain.proceed();
                if (!retired && chain.getThisObject() instanceof Application app
                        && TARGET.equals(app.getPackageName())
                        && bootstrapped.compareAndSet(false, true)) {
                    bootstrapInHost(app, hostLoader);
                }
                return result;
            });
            // セッション作成前に登録したフックも、後から呼び出し元の解析対象に含める。
            bootstrapAttach = attach;
        } catch (ReflectiveOperationException | RuntimeException error) {
            Log.w(TAG, "Could not hook Application.attach for Apple Music bootstrap", error);
        }
    }

    /**
     * ホスト起動後に CrashGuard 評価と永続キャッシュ照合を実行する。
     * キャッシュヒット時は DexKit を起動せず即フック登録し、キャッシュミス時はバックグラウンドスレッドで解析する。
     */
    private void bootstrapInHost(Application app, ClassLoader hostLoader) {
        dsp.context(app);
        int pid = Process.myPid();
        CrashGuard guard = null;
        try {
            guard = CrashGuard.forHost(app);
            crashGuard = guard;
            CrashGuard.Generation generation = CrashGuard.currentGeneration(app);
            List<CrashGuard.ExitRecord> exits = CrashGuard.collectExitRecords(app);
            long remoteResetEpoch = readGuardResetEpoch();
            CrashGuard.ArmResult result = guard.evaluateAndArm(
                    generation,
                    pid,
                    System.currentTimeMillis(),
                    exits,
                    remoteResetEpoch
            );
            reportGuardStatusAsync(app, result.blocked(), result.crashCount(), result.reason());
            if (!result.allowed()) {
                Log.w(TAG, "CrashGuard suppressed Apple Music hooks (crashes="
                        + result.crashCount() + ", reason=" + result.reason() + ")");
                return;
            }
        } catch (RuntimeException error) {
            Log.w(TAG, "CrashGuard evaluation failed; continuing safely", error);
        }

        final CrashGuard activeGuard = guard;
        AppleDexResolver.HostGeneration hostGen = AppleDexResolver.captureHostGeneration(app);
        String cacheKey = AppleDexResolver.buildCacheKey(hostGen);
        File cacheDir = AppleDexResolver.cacheDirectory(app);
        AppleDexResolver.CacheEntry cached = AppleDexResolver.readCache(cacheDir, cacheKey);

        if (cached != null) {
            if (cached.isMissing()) {
                Log.i(TAG, "Cached Apple Music PCM layout unavailable; skipping DexKit scan");
                markGuardHealthyAsync(activeGuard, pid);
                return;
            }
            if (cached.isReady()) {
                try {
                    install(AppleDexResolver.resolveFromCache(hostLoader, cached), List.of());
                    if (activeGuard != null) activeGuard.scheduleHealthyTimer(pid);
                    return;
                } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
                    Log.w(TAG, "Cached Apple Music sink binding became invalid; rescanning in background", error);
                }
            }
        }

        // キャッシュミス時はメインスレッドをブロックせず、バックグラウンド専用スレッドで全 APK を解析する
        String[] apkPaths = new String[hostGen.apks().size()];
        for (int i = 0; i < hostGen.apks().size(); i++) {
            apkPaths[i] = hostGen.apks().get(i).path();
        }
        Thread scanner = new Thread(() -> {
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND);
            if (retired) return;
            AppleDexResolver.ScanOutcome outcome = AppleDexResolver.scanAllApks(hostLoader, apkPaths);
            if (retired) return;

            if (outcome.type() == AppleDexResolver.OutcomeType.READY && outcome.binding() != null) {
                try {
                    AppleDexResolver.writeCache(
                            cacheDir,
                            cacheKey,
                            new AppleDexResolver.CacheEntry(
                                    AppleDexResolver.STATE_READY,
                                    outcome.className(),
                                    outcome.methodName()
                            )
                    );
                } catch (IOException error) {
                    Log.w(TAG, "Could not persist Apple Music DexKit cache", error);
                }
                if (retired) return;
                try {
                    install(outcome.binding(), List.of());
                    if (activeGuard != null) activeGuard.scheduleHealthyTimer(pid);
                } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
                    Log.i(TAG, "Apple Music PCM hook install failed after scan; kept stock audio", error);
                    if (activeGuard != null) activeGuard.markHealthy(pid);
                }
            } else if (outcome.type() == AppleDexResolver.OutcomeType.MISSING) {
                // 構造的不一致が確定した場合のみ missing をキャッシュする
                try {
                    AppleDexResolver.writeCache(
                            cacheDir,
                            cacheKey,
                            new AppleDexResolver.CacheEntry(AppleDexResolver.STATE_MISSING, "", "")
                    );
                } catch (IOException ignored) { }
                Log.i(TAG, "Apple Music PCM layout unavailable; kept stock audio", outcome.error());
                if (activeGuard != null) activeGuard.markHealthy(pid);
            } else {
                // LinkageError / OOM 等の一時エラーは負キャッシュとして永続化しない
                Log.w(TAG, "Transient DexKit failure; will retry on next launch", outcome.error());
                if (activeGuard != null) activeGuard.markHealthy(pid);
            }
        }, "GalaxyDownmixerDexScan");
        scanner.start();
    }

    private void retireDeoptSession() {
        AutoDeoptSession session = deoptSession;
        if (session != null) {
            session.retire();
            deoptSession = null;
        }
    }

    @Override public boolean onHotReloading(HotReloadingParam param) {
        Method hostMethod = installed;
        if (hostMethod == null || !gate.retire()) return false;
        retired = true;
        retireDeoptSession();
        CrashGuard guard = crashGuard;
        if (guard != null) guard.cancelHealthyTimer();
        param.setSavedInstanceState(new Object[]{hostMethod, dsp.context()});
        dsp.close();
        preferences = null;
        return true;
    }

    @Override public void onHotReloaded(HotReloadedParam param) {
        AppleDexResolver.configureModule(safeModuleInfo());
        if (!TARGET.equals(param.getProcessName()) || !(param.getSavedInstanceState() instanceof Object[] state)
                || state.length < 1 || state.length > 2 || !(state[0] instanceof Method method)) {
            param.getOldHookHandles().forEach(HookHandle::unhook);
            throw new IllegalStateException("Missing Apple Music reload state");
        }
        Context restoredContext = null;
        if (state.length == 2 && state[1] instanceof Context context) {
            restoredContext = context;
            dsp.context(context);
        }
        try {
            install(SinkBinding.fromCandidate(method), param.getOldHookHandles());
            if (restoredContext != null) {
                CrashGuard guard = CrashGuard.forHost(restoredContext);
                crashGuard = guard;
                guard.scheduleHealthyTimer(Process.myPid());
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            throw new IllegalStateException("Could not reload Apple Music audio hooks", error);
        }
    }

    private synchronized void install(SinkBinding binding, List<HookHandle> previous) throws ReflectiveOperationException {
        if (retired) return;
        retireDeoptSession();
        ClassLoader loader = binding.configure.getDeclaringClass().getClassLoader();
        if (loader == null) loader = HookEntry.class.getClassLoader();
        AutoDeoptSession session = new AutoDeoptSession(
                this, loader, safeModuleInfo(), BuildConfig.VERSION_CODE, "apple_music_pcm", TAG);
        var hooks = new HookInstaller(this, previous, session);
        try {
            if (bootstrapAttach != null) session.record(bootstrapAttach);
            if (dsp.context() == null) {
                hooks.add(Application.class.getDeclaredMethod("attach", Context.class), "apple-music-meter-context", chain -> {
                    Object result = chain.proceed();
                    if (chain.getThisObject() instanceof Application app && TARGET.equals(app.getPackageName())) {
                        dsp.context(app);
                        if (deoptSession == session) session.scheduleCallGraph(app);
                    }
                    return result;
                });
            }
            new TrackRouting(binding, dsp).install(this, loader, hooks, session);
            hooks.add(binding.configure, "apple-music-stereo-matrix", chain -> {
                if (!SinkBinding.accepts((Integer) chain.getArg(0), (Integer) chain.getArg(1),
                        (Integer) chain.getArg(2), chain.getArg(4)) || !gate.enter()) {
                    return chain.proceed();
                }
                try {
                    if (!enabled()) return chain.proceed();
                    SinkBinding.ScopedProcessors processors;
                    try {
                        processors = binding.attach(chain.getThisObject(), gate, dsp);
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
            deoptSession = session;
            Context ctx = dsp.context();
            if (ctx != null) session.scheduleCallGraph(ctx);
            gate.open();
            installed = binding.configure;
            Log.i(TAG, "Apple Music PCM hook ready, version=" + BuildConfig.VERSION_NAME);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            session.retire();
            deoptSession = null;
            hooks.clear();
            throw error;
        }
    }

    private boolean enabled() {
        try {
            return remotePreferences().getBoolean(SettingsActivity.ENABLED, false);
        } catch (RuntimeException error) {
            return false;
        }
    }

    private long readGuardResetEpoch() {
        try {
            return remotePreferences().getLong(SettingsActivity.GUARD_RESET_EPOCH, 0L);
        } catch (RuntimeException error) {
            return 0L;
        }
    }

    private static void reportGuardStatusAsync(Context context, boolean blocked, int crashCount, String reason) {
        new Thread(() -> MeterProvider.reportGuardStatus(context, blocked, crashCount, reason),
                "DownmixerGuardReport").start();
    }

    private static void markGuardHealthyAsync(CrashGuard guard, int pid) {
        if (guard == null) return;
        new Thread(() -> {
            try { guard.markHealthy(pid); }
            catch (RuntimeException ignored) { }
        }, "DownmixerGuardHealthy").start();
    }

    private SharedPreferences remotePreferences() {
        SharedPreferences cached = preferences;
        if (cached != null) return cached;
        cached = getRemotePreferences(SettingsActivity.GROUP);
        preferences = cached;
        return cached;
    }
}
