package net.ryuya_dev.galaxydownmixervector;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioDeviceInfo;
import android.media.AudioTrack;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.lang.ref.WeakReference;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.function.Supplier;

/** State shared by PCM processors in one player process. The playback thread never makes binder calls. */
final class DspRuntime implements AutoCloseable {
    static final String MUTE = "mute_inputs", METER = "meter_since";
    static final String[] ROUTES = {"default", "speaker", "wired", "bluetooth", "usb"};
    static final long METER_LEASE = 9_000;
    private final Supplier<SharedPreferences> preferences;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable refresh = this::refresh;
    private volatile Context context;
    private volatile WeakReference<AudioTrack> track = new WeakReference<>(null);
    private volatile MeterProvider.Writer writer;
    private volatile Settings settings = Settings.FLAT;
    private long nextPoll;
    private volatile boolean closed;

    DspRuntime(Supplier<SharedPreferences> preferences) { this.preferences = preferences; }

    Context context() { return context; }
    void context(Context context) { this.context = context; }
    void track(AudioTrack track) { this.track = new WeakReference<>(track); }

    synchronized void poll(long now) {
        if (closed || now < nextPoll) return;
        nextPoll = now + 500;
        handler.post(refresh);
    }

    Settings settings() { return settings; }

    MeterProvider.Writer meter(long now) {
        MeterProvider.Writer current = writer;
        return current != null && current.visible(now) ? current : null;
    }

    private void refresh() {
        if (closed) return;
        try {
            SharedPreferences prefs = preferences.get();
            AudioTrack currentTrack = track.get();
            AudioDeviceInfo device = currentTrack == null ? null : currentTrack.getRoutedDevice();
            String route = route(device);
            String deviceKey = device == null ? route : deviceKey(device);
            String profile = prefs.contains(eqKey(deviceKey)) ? deviceKey
                    : prefs.contains(eqKey(route)) ? route : ROUTES[0];
            String apo = prefs.getString(eqKey(profile), "");
            boolean swap = prefs.getBoolean(swapKey(profile), false);
            int mask = prefs.getInt(MUTE, 0);
            Settings old = settings;
            if (!old.apo.equals(apo) || old.swap != swap || old.muteMask != mask) {
                try {
                    EqProfile parsed = old.apo.equals(apo) ? old.profile : EqProfile.parse(apo);
                    settings = new Settings(apo, parsed, swap, mask);
                } catch (IllegalArgumentException ignored) { settings = Settings.FLAT; }
            }
            long now = SystemClock.elapsedRealtime();
            long requested = prefs.getLong(METER, 0);
            if (requested <= 0 || requested > now || now - requested >= METER_LEASE) {
                replaceWriter(null);
            } else if (meter(now) == null && context != null) {
                replaceWriter(MeterProvider.Writer.connect(context));
            }
        } catch (android.system.ErrnoException | RuntimeException ignored) {
            // Optional dashboard visibility cannot interfere with playback.
        }
    }

    private synchronized void replaceWriter(MeterProvider.Writer replacement) {
        if (closed) {
            if (replacement != null) replacement.close();
            return;
        }
        MeterProvider.Writer old = writer;
        writer = replacement;
        if (old != null) old.close();
    }

    @Override public synchronized void close() {
        replaceWriter(null);
        closed = true;
        handler.removeCallbacks(refresh);
    }

    static String eqKey(String route) { return "apo_" + route; }
    static String swapKey(String route) { return "swap_" + route; }
    static String labelKey(String route) { return "label_" + route; }

    static String deviceKey(AudioDeviceInfo device) {
        String address = device.getAddress();
        String identity = device.getType() + ":" + (address == null || address.isBlank() ? device.getProductName() : address);
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(identity.getBytes(StandardCharsets.UTF_8));
            var key = new StringBuilder("device_");
            for (int index = 0; index < 16; index++) {
                int value = hash[index] & 255;
                key.append(Character.forDigit(value >>> 4, 16)).append(Character.forDigit(value & 15, 16));
            }
            return key.toString();
        } catch (java.security.NoSuchAlgorithmException ignored) { return route(device); }
    }

    static String route(AudioDeviceInfo device) {
        if (device == null) return "default";
        return switch (device.getType()) {
            case AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> "speaker";
            case AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_LINE_ANALOG -> "wired";
            case AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_HEARING_AID,
                    AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER, AudioDeviceInfo.TYPE_BLE_BROADCAST -> "bluetooth";
            case AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_ACCESSORY, AudioDeviceInfo.TYPE_USB_HEADSET -> "usb";
            default -> "default";
        };
    }

    record Settings(String apo, EqProfile profile, boolean swap, int muteMask) {
        static final Settings FLAT = new Settings("", EqProfile.FLAT, false, 0);
    }
}
