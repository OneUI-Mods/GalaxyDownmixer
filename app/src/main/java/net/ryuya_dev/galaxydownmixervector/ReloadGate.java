package net.ryuya_dev.galaxydownmixervector;

import java.lang.ref.WeakReference;
import java.util.ArrayList;

/** A host audio configuration can retain a proxy after the configure() callback returns. */
final class ReloadGate {
    private final ArrayList<WeakReference<Object>> proxies = new ArrayList<>();
    private int configuring;
    private boolean accepting;

    synchronized void open() { accepting = true; }

    synchronized boolean enter() {
        if (!accepting) return false;
        configuring++;
        return true;
    }

    synchronized void leave() { configuring--; }

    synchronized void track(Object... instances) {
        proxies.removeIf(reference -> reference.get() == null);
        for (Object instance : instances) proxies.add(new WeakReference<>(instance));
    }

    synchronized boolean retire() {
        proxies.removeIf(reference -> reference.get() == null);
        if (!accepting || configuring != 0 || !proxies.isEmpty()) return false;
        accepting = false;
        return true;
    }
}
