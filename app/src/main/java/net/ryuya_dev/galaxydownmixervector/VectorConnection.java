package net.ryuya_dev.galaxydownmixervector;

import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import io.github.libxposed.service.XposedService;
import io.github.libxposed.service.XposedServiceHelper;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/** プロセスで一度だけ Vector に登録し、接続の変化と現在値をメインスレッドで配信する。 */
final class VectorConnection implements XposedServiceHelper.OnServiceListener {
    interface Observer {
        void onServiceChanged(XposedService service);
    }

    static final VectorConnection INSTANCE = new VectorConnection();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Set<Observer> observers = new LinkedHashSet<>();
    private final Executor meterWrites = Executors.newSingleThreadExecutor();
    private XposedService current;

    private VectorConnection() {
        XposedServiceHelper.registerListener(this);
    }

    void observe(Observer observer) {
        observers.add(observer);
        observer.onServiceChanged(current);
    }

    void remove(Observer observer) {
        observers.remove(observer);
    }

    @Override public void onServiceBind(XposedService service) {
        main.post(() -> dispatch(service));
    }

    @Override public void onServiceDied(XposedService service) {
        main.post(() -> {
            if (current == service) dispatch(null);
        });
    }

    private void dispatch(XposedService service) {
        if (current == service) return;
        current = service;
        for (Observer observer : List.copyOf(observers)) observer.onServiceChanged(service);
    }

    /** 再作成前の解除が再作成後の開始通知を上書きしないように書き込みを直列化する。 */
    void notifyMeter(SharedPreferences remote, long timestamp) {
        meterWrites.execute(() -> {
            try {
                var edit = remote.edit();
                if (timestamp == 0) edit.remove(DspRuntime.METER);
                else edit.putLong(DspRuntime.METER, timestamp);
                edit.commit();
            } catch (RuntimeException ignored) { }
        });
    }
}
