package net.ryuya_dev.galaxydownmixervector;

import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.os.Process;
import android.util.Log;
import dev.ryuya.xposedkit.AutoDeoptSession;
import dev.ryuya.xposedkit.HotReloadGate;
import dev.ryuya.xposedkit.InlineDeoptimizer;
import dev.ryuya.xposedkit.PendingOldHooks;
import dev.ryuya.xposedkit.ProcessGuards;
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
    private final HotReloadGate hotReloadGate = new HotReloadGate();
    private final GenerationWorkers workers = new GenerationWorkers();
    private final DspRuntime dsp = new DspRuntime(this::remotePreferences, workers);
    private volatile Method installed;
    private volatile SharedPreferences preferences;
    private volatile CrashGuard crashGuard;
    private volatile String processName;
    private Method bootstrapAttach;
    private boolean attempted;

    public HookEntry() {
        hotReloadGate.track();
        hotReloadGate.addRetireAction(() -> {
            dsp.close();
            preferences = null;
        });
        hotReloadGate.addRetireAction(() -> {
            CrashGuard guard = crashGuard;
            if (guard != null) guard.cancelHealthyTimer();
        });
    }

    @Override public void onModuleLoaded(ModuleLoadedParam param) {
        processName = param.getProcessName();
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
        if (attempted || !TARGET.equals(param.getPackageName())
                || !ProcessGuards.isEligibleAppProcess(param.getPackageName(), processName,
                        param.isFirstPackage(), true)) return;
        attempted = true;
        ClassLoader hostLoader = param.getClassLoader();
        AtomicBoolean bootstrapped = new AtomicBoolean(false);
        try {
            // 起動スレッドではホストの取得とワーカーの開始だけを行う。
            Method attach = Application.class.getDeclaredMethod("attach", Context.class);
            hook(attach).setId("apple-music-bootstrap").setExceptionMode(ExceptionMode.PROTECTIVE)
                    .intercept(HookInstaller.guard(hotReloadGate, chain -> {
                        Object result = chain.proceed();
                        if (!hotReloadGate.isRetired() && chain.getThisObject() instanceof Application app
                                && TARGET.equals(app.getPackageName())
                                && bootstrapped.compareAndSet(false, true)) {
                            workers.start("GalaxyDownmixerDexScan", () -> bootstrapInHost(app, hostLoader));
                        }
                        return result;
                    }));
            // セッション作成前に登録したフックも、後から呼び出し元の解析対象に含める。
            bootstrapAttach = attach;
        } catch (ReflectiveOperationException | RuntimeException error) {
            Log.w(TAG, "Could not hook Application.attach for Apple Music bootstrap", error);
        }
    }

    /** 起動と再接続で共通の保護判定を行う。判定を完了できない場合もフックは登録しない。 */
    private boolean armGuard(Context context, AppleDexResolver.HostGeneration host) {
        CrashGuard guard = CrashGuard.forHost(context);
        CrashGuard.ArmResult result = guard.evaluateAndArm(CrashGuard.currentGeneration(host),
                Process.myPid(), System.currentTimeMillis(), CrashGuard.collectExitRecords(context), readGuardResetEpoch());
        workers.start("DownmixerGuardReport", () -> MeterProvider.reportGuardStatus(
                context, result.blocked(), result.crashCount(), result.reason()));
        if (!result.allowed()) {
            Log.w(TAG, "CrashGuard suppressed Apple Music hooks (crashes="
                    + result.crashCount() + ", reason=" + result.reason() + ")");
            return false;
        }
        crashGuard = guard;
        dsp.context(context);
        return true;
    }

    /** ファイルロック・同期保存・終了履歴の取得はすべて起動スレッドの外で行う。 */
    private void bootstrapInHost(Application app, ClassLoader hostLoader) {
        try {
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND);
            AppleDexResolver.HostGeneration host = AppleDexResolver.captureHostGeneration(app);
            if (!armGuard(app, host)) return;
            String key = AppleDexResolver.buildCacheKey(host);
            File directory = AppleDexResolver.cacheDirectory(app);
            AppleDexResolver.CacheEntry cached = AppleDexResolver.readCache(directory, key);
            SinkBinding binding = null;
            if (cached != null) {
                if (cached.isMissing()) return;
                try {
                    binding = AppleDexResolver.resolveFromCache(hostLoader, cached);
                } catch (NoSuchMethodException | NoSuchFieldException | ClassNotFoundException error) {
                    Log.w(TAG, "Invalid cached Apple Music sink binding", error);
                }
            }
            if (binding == null) {
                String[] paths = host.apks().stream().map(AppleDexResolver.ApkEntry::path).toArray(String[]::new);
                var outcome = AppleDexResolver.scanAllApks(hostLoader, paths, bootstrapAttach);
                cached = outcome.cacheEntry();
                if (cached == null) {
                    Log.w(TAG, "Transient DexKit failure; will retry on next launch", outcome.error());
                    return;
                }
                try {
                    AppleDexResolver.writeCache(directory, key, cached);
                } catch (IOException | RuntimeException error) {
                    Log.w(TAG, "Could not persist Apple Music DexKit cache", error);
                }
                binding = outcome.binding();
                if (binding == null) {
                    Log.i(TAG, "Apple Music PCM layout unavailable; kept stock audio", outcome.error());
                    return;
                }
            }
            install(binding, List.of(), cached.callers());
        } catch (ReflectiveOperationException | RuntimeException | LinkageError | OutOfMemoryError error) {
            Log.w(TAG, "Apple Music PCM hook unavailable; kept stock audio", error);
        } finally {
            // 未登録ならタイマーがないため、このワーカーで保護状態を戻す。
            if (installed == null && crashGuard != null) crashGuard.markHealthySafely(Process.myPid());
        }
    }

    @Override public boolean onHotReloading(HotReloadingParam param) {
        if (hotReloadGate.isRetired()) return false;
        // 同時に別の退避が完了しても、この呼び出しで状態を保存した場合だけ成功とする。
        AtomicBoolean saved = new AtomicBoolean();
        try {
            return hotReloadGate.tryRetire(() -> {
                Method hostMethod = installed;
                if (hostMethod == null || !gate.retire()) throw new ReloadDeferredException();
                try {
                    if (!workers.tryRetire(() -> param.setSavedInstanceState(new Object[]{hostMethod, dsp.context()}))) {
                        throw new ReloadDeferredException();
                    }
                    saved.set(true);
                } catch (RuntimeException | Error error) {
                    gate.open();
                    throw error;
                }
            }) && saved.get();
        } catch (ReloadDeferredException ignored) {
            return false;
        }
    }

    private static final class ReloadDeferredException extends RuntimeException {
        ReloadDeferredException() {
            super(null, null, false, false);
        }
    }

    @Override public void onHotReloaded(HotReloadedParam param) {
        List<HookHandle> previous = param.getOldHookHandles();
        PendingOldHooks pendingOldHooks = new PendingOldHooks();
        pendingOldHooks.track(previous);
        boolean handedOff = false;
        try {
            processName = param.getProcessName();
            AppleDexResolver.configureModule(safeModuleInfo());
            if (!ProcessGuards.isEligibleAppProcess(TARGET, param.getProcessName(), true, true)
                    || !(param.getSavedInstanceState() instanceof Object[] state)
                    || state.length != 2 || !(state[0] instanceof Method method)
                    || !(state[1] instanceof Context context)) {
                throw new IllegalStateException("Missing Apple Music reload state");
            }
            try {
                // PID は継続するため前世代の終了を加算せず、新世代の監視開始を記録する。
                if (!armGuard(context, AppleDexResolver.captureHostGeneration(context))) {
                    throw new IllegalStateException("CrashGuard suppressed Apple Music hooks");
                }
                SinkBinding binding = SinkBinding.fromCandidate(method);
                handedOff = true;
                install(binding, previous, null);
                Log.i(TAG, "ONEUI_MODS_HOT_RELOAD package=" + BuildConfig.APPLICATION_ID
                        + " version=" + BuildConfig.VERSION_CODE + " pid=" + Process.myPid());
            } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
                if (installed == null && crashGuard != null) crashGuard.markHealthySafely(Process.myPid());
                throw new IllegalStateException("Could not reload Apple Music audio hooks", error);
            }
        } finally {
            if (!handedOff) pendingOldHooks.unhookAll();
        }
    }

    private synchronized void install(SinkBinding binding, List<HookHandle> previous, List<String> callers)
            throws ReflectiveOperationException {
        if (hotReloadGate.isRetired()) {
            HookInstaller.unhookOld(previous);
            return;
        }
        HookInstaller hooks = null;
        try {
            ClassLoader loader = binding.configure.getDeclaringClass().getClassLoader();
            if (loader == null) loader = HookEntry.class.getClassLoader();
            AutoDeoptSession session = new AutoDeoptSession(
                    this, loader, safeModuleInfo(), BuildConfig.VERSION_CODE, "apple_music_pcm", TAG);
            hooks = new HookInstaller(this, previous, session, hotReloadGate);
            hooks.addCleanup(session::requestRetire);
            if (bootstrapAttach != null) session.record(bootstrapAttach);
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
            dsp.prepare();
            hooks.addCleanup(dsp::close);
            workers.track(session);
            if (callers != null) {
                // 初回解析とキャッシュ復元では既に呼び出し元が確定している。
                session.deoptimizeSync(InlineDeoptimizer.resolveExecutables(loader, callers));
            } else {
                // 新世代の対象メソッドは変わり得るので再接続時だけキットに探索を依頼する。
                session.scheduleCallGraph(dsp.context());
            }
            // 退避可能になった後に旧世代のタイマーが再登録されないよう、確定前に開始する。
            CrashGuard guard = crashGuard;
            if (guard != null) {
                hooks.addCleanup(guard::cancelHealthyTimer);
                guard.scheduleHealthyTimer(Process.myPid(), workers);
            }
            hooks.finish();
        } catch (ReflectiveOperationException | RuntimeException | Error error) {
            if (hooks == null) HookInstaller.unhookOld(previous);
            else hooks.clear();
            throw error;
        }
        gate.open();
        installed = binding.configure;
        Log.i(TAG, "Apple Music PCM hook ready, version=" + BuildConfig.VERSION_NAME);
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

    private SharedPreferences remotePreferences() {
        SharedPreferences cached = preferences;
        if (cached != null) return cached;
        cached = getRemotePreferences(SettingsActivity.GROUP);
        preferences = cached;
        return cached;
    }
}
