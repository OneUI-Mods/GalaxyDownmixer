package net.ryuya_dev.galaxydownmixervector;

import dev.ryuya.xposedkit.AutoDeoptSession;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Proxy;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;
import static org.junit.Assert.*;

public class ReloadGateTest {
    @Test public void blocksReloadWhileHostIsConfiguring() {
        ReloadGate gate = new ReloadGate();
        assertFalse(gate.enter());
        gate.open();
        assertTrue(gate.enter());
        assertFalse(gate.retire());
        gate.leave();
        assertTrue(gate.retire());
        assertFalse(gate.enter());
    }

    @Test public void keepsPlaybackRunningWhileTheHostOwnsAProcessor() {
        ReloadGate gate = new ReloadGate();
        gate.open();
        var hostProxy = new Object();
        gate.track(hostProxy);
        assertFalse(gate.retire());
        assertTrue(gate.enter());
        gate.leave();
        java.lang.ref.Reference.reachabilityFence(hostProxy);
    }

    @Test public void activeWorkersDeferReloadAndCannotRestartAfterRetirement() throws Exception {
        var workers = new GenerationWorkers();
        var saved = new AtomicInteger();
        for (String name : new String[]{"DownmixerGuardReport", "DownmixerGuardHealthy", "DownmixerMeterConnect"}) {
            var running = new CountDownLatch(1);
            var release = new CountDownLatch(1);
            var thread = new AtomicReference<Thread>();
            assertTrue(workers.start(name, () -> {
                thread.set(Thread.currentThread());
                running.countDown();
                try { release.await(5, TimeUnit.SECONDS); }
                catch (InterruptedException error) { Thread.currentThread().interrupt(); }
            }));
            try {
                assertTrue(running.await(5, TimeUnit.SECONDS));
                assertFalse(workers.tryRetire(saved::incrementAndGet));
                assertEquals(0, saved.get());
            } finally {
                release.countDown();
            }
            thread.get().join(5000);
            assertFalse(thread.get().isAlive());
        }
        assertTrue(workers.tryRetire(saved::incrementAndGet));
        assertFalse(workers.start("DownmixerGuardHealthy", () -> fail("退避済み")));
        assertFalse(workers.tryRetire(saved::incrementAndGet));
        assertEquals(1, saved.get());
    }

    @Test public void saveFailureAllowsRetry() {
        var workers = new GenerationWorkers();
        assertThrows(IllegalStateException.class, () -> workers.tryRetire(() -> {
            throw new IllegalStateException();
        }));
        assertTrue(workers.tryRetire(() -> {}));
    }

    @Test public void retirementClosesTheTrackedDeoptSessionBeforeSaving() throws Exception {
        ClassLoader loader = getClass().getClassLoader();
        var module = (XposedInterface) Proxy.newProxyInstance(loader, new Class<?>[]{XposedInterface.class},
                (proxy, method, args) -> { throw new AssertionError(method); });
        var session = new AutoDeoptSession(module, loader);
        var workers = new GenerationWorkers();
        workers.track(session);
        session.record(String.class.getMethod("length"));
        var other = String.class.getMethod("isEmpty");
        assertTrue(workers.tryRetire(() -> {
            assertFalse(session.isWorkerRunning());
            session.record(other);
            assertEquals(1, session.getRecordedMethodCount());
        }));
    }
}
