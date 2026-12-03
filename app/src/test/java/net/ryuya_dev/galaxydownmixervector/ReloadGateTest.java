package net.ryuya_dev.galaxydownmixervector;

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
}
