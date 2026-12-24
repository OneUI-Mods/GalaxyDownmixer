package net.ryuya_dev.galaxydownmixervector;

import static org.junit.Assert.*;

import dev.ryuya.xposedkit.HotReloadGate;
import dev.ryuya.xposedkit.ProcessGuards;
import io.github.libxposed.api.XposedInterface.Chain;
import io.github.libxposed.api.XposedInterface.HookHandle;
import io.github.libxposed.api.XposedInterface.Hooker;
import java.io.IOException;
import java.lang.reflect.Executable;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.Before;
import org.junit.Test;

public class HookInstallerTest {
    private final HotReloadGate gate = new HotReloadGate();
    private final List<String> events = new ArrayList<>();
    private final Map<String, Hooker> registered = new HashMap<>();
    private final Chain chain = (Chain) Proxy.newProxyInstance(Chain.class.getClassLoader(),
            new Class<?>[]{Chain.class}, (proxy, method, args) -> {
                if (!method.getName().equals("proceed") || method.getParameterCount() != 0) {
                    throw new AssertionError(method);
                }
                events.add("proceed");
                return "host";
            });
    private Method target;

    @Before public void setUp() throws NoSuchMethodException {
        gate.track();
        target = String.class.getMethod("length");
    }

    @Test public void guardRefusesRetirementDuringHookAndBypassesAfterRetirement() throws Throwable {
        Hooker guarded = HookInstaller.guard(gate, current -> {
            assertSame(chain, current);
            events.add("active");
            assertFalse(gate.tryRetire(() -> fail("フック実行中に状態が保存された")));
            return "hook";
        });

        assertEquals("hook", guarded.intercept(chain));
        assertFalse(gate.isRetired());
        assertTrue(gate.tryRetire(() -> events.add("save")));
        assertEquals("host", guarded.intercept(chain));
        assertEquals(List.of("active", "save", "proceed"), events);
    }

    @Test public void guardRethrowsSameCheckedExceptionAndReleasesReadLock() {
        IOException failure = new IOException();
        Hooker guarded = HookInstaller.guard(gate, current -> { throw failure; });

        assertSame(failure, assertThrows(IOException.class, () -> guarded.intercept(chain)));
        assertTrue(gate.tryRetire(() -> {}));
    }

    @Test public void finishKeepsAtomicReplacementAndReleasesOnlyUnusedHandles() throws Throwable {
        FakeHandle broken = new FakeHandle("unused1", target, "old");
        broken.failUnhook = true;
        HookInstaller hooks = installer(new FakeHandle("same", target, "old"), broken,
                new FakeHandle("unused2", target, "old"));
        hooks.addCleanup(() -> events.add("cleanup"));
        hooks.add(String.class.getMethod("length"), "same", current -> "replacement");
        hooks.finish();
        List<String> expected = List.of("replace same", "unhook old unused1", "unhook old unused2");
        assertEquals(expected, events);
        hooks.clear();
        assertEquals(expected, events);

        Hooker replacement = registered.get("same");
        assertEquals("replacement", replacement.intercept(chain));
        assertTrue(gate.tryRetire(() -> {}));
        assertEquals("host", replacement.intercept(chain));
    }

    @Test public void changedTargetRegistersGuardedHookEvenIfOldUnhookFails() throws Throwable {
        FakeHandle previous = new FakeHandle("changed", String.class.getMethod("isEmpty"), "old");
        previous.failUnhook = true;
        HookInstaller hooks = installer(previous);
        hooks.add(target, "changed", current -> "new");
        hooks.finish();

        assertEquals(List.of("unhook old changed", "register changed"), events);
        Hooker added = registered.get("changed");
        assertEquals("new", added.intercept(chain));
        assertTrue(gate.tryRetire(() -> {}));
        assertEquals("host", added.intercept(chain));
    }

    @Test public void clearRollsBackInReverseOrderThenReleasesAllRemainingHandlesOnce() {
        FakeHandle broken = new FakeHandle("unused1", target, "old");
        broken.failUnhook = true;
        HookInstaller hooks = installer(new FakeHandle("same", target, "old"), broken,
                new FakeHandle("unused2", target, "old"));
        hooks.addCleanup(() -> events.add("retire"));
        hooks.add(target, "same", current -> null);
        hooks.addCleanup(() -> {
            events.add("cancel");
            throw new IllegalStateException();
        });
        hooks.add(target, "fresh", current -> null);

        hooks.clear();
        List<String> expected = List.of("replace same", "register fresh", "unhook new fresh", "cancel",
                "unhook replacement same", "retire", "unhook old unused1", "unhook old unused2");
        assertEquals(expected, events);
        hooks.clear();
        assertEquals(expected, events);
    }

    @Test public void failedReplacementLeavesOldHandleForRollback() {
        FakeHandle previous = new FakeHandle("same", target, "old");
        previous.failReplace = true;
        HookInstaller hooks = installer(previous);
        assertThrows(IllegalStateException.class, () -> hooks.add(target, "same", current -> null));
        hooks.clear();
        assertEquals(List.of("replace same", "unhook old same"), events);
    }

    @Test public void onlyFirstNonIsolatedAppleMusicMainProcessIsEligible() {
        String app = HookEntry.TARGET;
        assertTrue(ProcessGuards.isEligibleAppProcess(app, app, true, true, Set.of(), false));
        assertFalse(ProcessGuards.isEligibleAppProcess(app, app + ":worker", true, true, Set.of(), false));
        assertFalse(ProcessGuards.isEligibleAppProcess(app, app, false, true, Set.of(), false));
        assertFalse(ProcessGuards.isEligibleAppProcess(app, app, true, true, Set.of(), true));
    }

    private HookInstaller installer(HookHandle... previous) {
        return new HookInstaller((executable, id, hooker) -> {
            events.add("register " + id);
            registered.put(id, hooker);
            return new FakeHandle(id, executable, "new");
        }, List.of(previous), null, gate);
    }

    private final class FakeHandle implements HookHandle {
        private final String id;
        private final Executable executable;
        private final String generation;
        private boolean failUnhook;
        private boolean failReplace;

        FakeHandle(String id, Executable executable, String generation) {
            this.id = id;
            this.executable = executable;
            this.generation = generation;
        }

        @Override public String getId() { return id; }
        @Override public Executable getExecutable() { return executable; }

        @Override public HookHandle replaceHook(Hooker hooker) {
            events.add("replace " + id);
            if (failReplace) throw new IllegalStateException();
            registered.put(id, hooker);
            return new FakeHandle(id, executable, "replacement");
        }

        @Override public void unhook() {
            events.add("unhook " + generation + " " + id);
            if (failUnhook) throw new IllegalStateException();
        }
    }
}
