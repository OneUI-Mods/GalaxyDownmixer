package net.ryuya_dev.galaxydownmixervector;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioDeviceInfo;
import android.media.AudioRouting;
import android.media.AudioTrack;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.lang.ref.WeakReference;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.function.Supplier;

/** 再生プロセス内の PCM 処理で設定を共有する。バッファ処理中に Binder は呼び出さない。 */
final class DspRuntime implements AutoCloseable {
    static final String MUTE = "mute_inputs", METER = "meter_since";
    static final String[] ROUTES = {"default", "speaker", "wired", "bluetooth", "usb"};
    static final long METER_LEASE = 60_000L;
    private static final int ROUTING = 1, SETTINGS = 2, DASHBOARD = 4;

    private final Supplier<SharedPreferences> preferences;
    private final GenerationWorkers workers;
    private final Runnable refresh = this::refresh;
    private final AudioRouting.OnRoutingChangedListener routingListener = routing -> requestRefresh(ROUTING);
    private final SharedPreferences.OnSharedPreferenceChangeListener changes = (prefs, key) -> {
        if (key == null) requestRefresh(SETTINGS | DASHBOARD);
        else if (METER.equals(key)) requestRefresh(DASHBOARD);
        else if (MUTE.equals(key) || key.startsWith("apo_") || key.startsWith("swap_")) requestRefresh(SETTINGS);
    };

    private volatile Context context;
    private volatile MeterProvider.Writer writer;
    private volatile Settings settings = Settings.FLAT;
    private Handler handler;
    private SharedPreferences observed;
    private WeakReference<AudioTrack> track = new WeakReference<>(null);
    private WeakReference<AudioTrack> listening = new WeakReference<>(null);
    private int deviceId = -1;
    private String route = ROUTES[0], selected = ROUTES[0];
    private int pending;
    private boolean connecting;
    private long meterRequest;
    private boolean closed;

    DspRuntime(Supplier<SharedPreferences> preferences, GenerationWorkers workers) {
        this.preferences = preferences;
        this.workers = workers;
    }

    Context context() { return context; }
    void context(Context context) { this.context = context; }

    /** フックが有効になる前に設定を読み、以降は変更の通知を受け取る。 */
    synchronized void prepare() {
        if (closed) return;
        if (handler == null) handler = new Handler(Looper.getMainLooper());
        prepareSettings();
        requestRefresh(DASHBOARD);
    }

    /** 構成時にもメモリ上の最新設定を参照し、更新通知の到着前でも最初の入力に適用する。 */
    synchronized void prepareSettings() {
        if (closed) return;
        try {
            SharedPreferences prefs = observed != null ? observed : preferences.get();
            if (observed == null && handler != null) {
                try {
                    prefs.registerOnSharedPreferenceChangeListener(changes);
                    observed = prefs;
                } catch (RuntimeException ignored) {
                    // 通知が使えない環境でも初期設定は読み込む。
                }
            }
            settings = snapshot(prefs, selected, route, settings);
        } catch (RuntimeException ignored) {
            // 設定を取得できない間は最後に読み込めた状態を維持する。
        }
    }

    static String profileKey(SharedPreferences prefs, String selected, String route) {
        if (prefs.contains(eqKey(selected))) return selected;
        if (!selected.equals(route) && prefs.contains(eqKey(route))) return route;
        return ROUTES[0];
    }

    static Settings snapshot(SharedPreferences prefs, String selected, String route, Settings old) {
        String profile = profileKey(prefs, selected, route);
        String apo = prefs.getString(eqKey(profile), "");
        boolean swap = prefs.getBoolean(swapKey(profile), false);
        int mask = prefs.getInt(MUTE, 0);
        if (old.apo.equals(apo) && old.swap == swap && old.muteMask == mask) return old;
        EqProfile parsed;
        try {
            parsed = old.apo.equals(apo) ? old.profile : EqProfile.parse(apo);
        } catch (IllegalArgumentException ignored) {
            parsed = EqProfile.FLAT;
        }
        return new Settings(apo, parsed, swap, mask);
    }

    synchronized void track(AudioTrack current) {
        if (closed) return;
        track = new WeakReference<>(current);
        requestRefresh(ROUTING | DASHBOARD);
    }

    /** 連続した変更通知を一件にまとめ、機器と設定を必要なときだけ更新する。 */
    private synchronized void requestRefresh(int flags) {
        if (closed || handler == null) return;
        boolean scheduled = pending != 0;
        pending |= flags;
        if (!scheduled && !handler.post(refresh)) pending = 0;
    }

    private synchronized void refresh() {
        int flags = pending;
        pending = 0;
        if (closed) return;
        if ((flags & ROUTING) != 0) {
            try {
                if (updateRoute()) flags |= SETTINGS;
            } catch (RuntimeException ignored) {
                // 経路切り替え中に機器情報を取得できなくても再生を継続する。
            }
        }
        if ((flags & SETTINGS) != 0) prepareSettings();
        if ((flags & DASHBOARD) != 0) refreshMeter();
    }

    private boolean updateRoute() {
        AudioTrack current = track.get();
        if (current != listening.get()) {
            stopListening();
            if (current != null) {
                try {
                    current.addOnRoutingChangedListener(routingListener, handler);
                    listening = track;
                } catch (RuntimeException ignored) { }
            }
        }
        AudioDeviceInfo device = null;
        try {
            if (current != null) device = current.getRoutedDevice();
        } catch (RuntimeException ignored) { }
        int id = device == null ? -1 : device.getId();
        if (id == deviceId) return false;
        String nextRoute = route(device);
        selected = device == null ? nextRoute : deviceKey(device);
        route = nextRoute;
        deviceId = id;
        return true;
    }

    private void stopListening() {
        AudioTrack previous = listening.get();
        listening = new WeakReference<>(null);
        if (previous != null) {
            try { previous.removeOnRoutingChangedListener(routingListener); }
            catch (RuntimeException ignored) { }
        }
    }

    Settings settings() { return settings; }

    MeterProvider.Writer meter() { return writer; }

    private void refreshMeter() {
        long now = SystemClock.elapsedRealtime();
        try {
            meterRequest = preferences.get().getLong(METER, 0);
        } catch (RuntimeException ignored) {
            meterRequest = 0;
        }
        if (meterRequest <= 0 || meterRequest > now || now - meterRequest >= METER_LEASE) {
            meterRequest = 0;
            replaceWriter(null);
        } else if (!connecting && context != null && (writer == null || !writer.visible(now))) {
            long request = meterRequest;
            Context owner = context;
            connecting = workers.start("DownmixerMeterConnect", () -> connectMeter(owner, request));
        }
    }

    /** プロバイダー起動中に画面が閉じたり再作成された場合、古い共有メモリは採用しない。 */
    private void connectMeter(Context owner, long request) {
        MeterProvider.Writer next = null;
        try {
            next = MeterProvider.Writer.connect(owner);
        } catch (android.system.ErrnoException | RuntimeException ignored) {
            // 接続を復旧できるのは次の表示通知またはトラック作成時。
        }
        synchronized (this) {
            connecting = false;
            if (!closed && meterRequest == request) {
                replaceWriter(next);
            } else {
                if (next != null) next.close();
                if (!closed && meterRequest > 0) requestRefresh(DASHBOARD);
            }
        }
    }

    private void replaceWriter(MeterProvider.Writer replacement) {
        MeterProvider.Writer old = writer;
        writer = replacement;
        if (old != null) old.close();
    }

    @Override public synchronized void close() {
        closed = true;
        if (handler != null) handler.removeCallbacks(refresh);
        stopListening();
        if (observed != null) {
            try { observed.unregisterOnSharedPreferenceChangeListener(changes); }
            catch (RuntimeException ignored) { }
            observed = null;
        }
        track.clear();
        context = null;
        replaceWriter(null);
    }

    static String eqKey(String route) { return "apo_" + route; }
    static String swapKey(String route) { return "swap_" + route; }
    static String typeKey(String device) { return "type_" + device; }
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
