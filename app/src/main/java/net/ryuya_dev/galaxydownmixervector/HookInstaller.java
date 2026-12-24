package net.ryuya_dev.galaxydownmixervector;

import dev.ryuya.xposedkit.AutoDeoptSession;
import dev.ryuya.xposedkit.CancelHandle;
import dev.ryuya.xposedkit.HookTransaction;
import dev.ryuya.xposedkit.HotReloadGate;
import dev.ryuya.xposedkit.PendingOldHooks;
import io.github.libxposed.api.XposedInterface.ExceptionMode;
import io.github.libxposed.api.XposedInterface.HookHandle;
import io.github.libxposed.api.XposedInterface.Hooker;
import io.github.libxposed.api.XposedModule;
import java.lang.reflect.Executable;
import java.lang.reflect.Method;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;

final class HookInstaller {
    @FunctionalInterface
    interface HookRegistrar {
        HookHandle register(Executable target, String id, Hooker hooker);
    }

    private final HookRegistrar registrar;
    private final AutoDeoptSession deoptSession;
    private final HotReloadGate hotReloadGate;
    private final LinkedHashMap<String, HookHandle> old = new LinkedHashMap<>();
    private final HookTransaction transaction = new HookTransaction();

    HookInstaller(XposedModule module, List<HookHandle> previous) {
        this(module, previous, null);
    }

    HookInstaller(XposedModule module, List<HookHandle> previous, AutoDeoptSession deoptSession) {
        this(module, previous, deoptSession, null);
    }

    HookInstaller(XposedModule module, List<HookHandle> previous, AutoDeoptSession deoptSession,
                  HotReloadGate hotReloadGate) {
        this((target, id, hooker) -> module.hook(target).setId(id)
                .setExceptionMode(ExceptionMode.PROTECTIVE).intercept(hooker),
                previous, deoptSession, hotReloadGate);
    }

    HookInstaller(HookRegistrar registrar, List<HookHandle> previous, AutoDeoptSession deoptSession,
                  HotReloadGate hotReloadGate) {
        this.registrar = registrar;
        this.deoptSession = deoptSession;
        this.hotReloadGate = hotReloadGate;
        for (var handle : previous) old.put(handle.getId(), handle);
    }

    void add(Executable target, String id, Hooker hooker) {
        Hooker guarded = hotReloadGate == null ? hooker : guard(hotReloadGate, hooker);
        transaction.addHook(registerOrReplace(target, id, guarded));
        if (deoptSession != null && target instanceof Method method) {
            deoptSession.record(method);
        }
    }

    private HookHandle registerOrReplace(Executable target, String id, Hooker guarded) {
        HookHandle previous = old.remove(id);
        if (previous != null) {
            try {
                // 差し替えに成功した旧ハンドルを解除すると新世代のフックも外れてしまう。
                if (target.equals(previous.getExecutable())) return previous.replaceHook(guarded);
            } catch (RuntimeException | Error error) {
                old.put(id, previous);
                throw error;
            }
            unhookOld(List.of(previous));
        }
        return registrar.register(target, id, guarded);
    }

    void addCleanup(CancelHandle action) {
        transaction.addCleanup(action);
    }

    void finish() {
        transaction.commit();
        releaseRemaining();
    }

    void clear() {
        transaction.rollback();
        releaseRemaining();
    }

    private void releaseRemaining() {
        unhookOld(old.values());
        old.clear();
    }

    static void unhookOld(Collection<? extends HookHandle> handles) {
        PendingOldHooks pending = new PendingOldHooks();
        pending.track(handles);
        pending.unhookAll();
    }

    static Hooker guard(HotReloadGate gate, Hooker hooker) {
        return chain -> {
            try {
                return gate.invoke(chain, () -> {
                    try {
                        return hooker.intercept(chain);
                    } catch (Throwable thrown) {
                        throw new UncheckedBridge(thrown);
                    }
                });
            } catch (UncheckedBridge bridge) {
                throw bridge.thrown;
            }
        };
    }

    /** 検査例外を宣言できない Kotlin のラムダ内だけで包み、ロック解放後に元の例外を返す。 */
    private static final class UncheckedBridge extends RuntimeException {
        private final Throwable thrown;

        UncheckedBridge(Throwable thrown) {
            super(null, null, false, false);
            this.thrown = thrown;
        }
    }
}
