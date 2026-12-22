package net.ryuya_dev.galaxydownmixervector;

import dev.ryuya.xposedkit.AutoDeoptSession;
import io.github.libxposed.api.XposedInterface.ExceptionMode;
import io.github.libxposed.api.XposedInterface.HookHandle;
import io.github.libxposed.api.XposedInterface.Hooker;
import io.github.libxposed.api.XposedModule;
import java.lang.reflect.Executable;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

final class HookInstaller {
    private final XposedModule module;
    private final AutoDeoptSession deoptSession;
    private final HashMap<String, HookHandle> old = new HashMap<>();
    private final ArrayList<HookHandle> installed = new ArrayList<>();

    HookInstaller(XposedModule module, List<HookHandle> previous) {
        this(module, previous, null);
    }

    HookInstaller(XposedModule module, List<HookHandle> previous, AutoDeoptSession deoptSession) {
        this.module = module;
        this.deoptSession = deoptSession;
        for (var handle : previous) old.put(handle.getId(), handle);
    }

    void add(Executable target, String id, Hooker hooker) {
        HookHandle previous = old.remove(id);
        if (previous != null && target.equals(previous.getExecutable())) {
            installed.add(previous.replaceHook(hooker));
        } else {
            if (previous != null) previous.unhook();
            installed.add(module.hook(target).setId(id).setExceptionMode(ExceptionMode.PROTECTIVE)
                    .intercept(hooker));
        }
        if (deoptSession != null && target instanceof Method method) {
            deoptSession.record(method);
        }
    }

    void finish() { old.values().forEach(HookHandle::unhook); }

    void clear() {
        for (var collection : List.of(installed, old.values())) for (HookHandle handle : collection) {
            try { handle.unhook(); }
            catch (RuntimeException ignored) { }
        }
    }
}
