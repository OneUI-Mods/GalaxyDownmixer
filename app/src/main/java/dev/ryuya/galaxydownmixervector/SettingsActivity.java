package dev.ryuya.galaxydownmixervector;

import android.content.SharedPreferences;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.color.DynamicColors;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;
import io.github.libxposed.service.XposedService;
import io.github.libxposed.service.XposedServiceHelper;
import java.lang.ref.WeakReference;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class SettingsActivity extends AppCompatActivity {
    static final String GROUP = "downmixer";
    static final String ENABLED = "enabled";
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private XposedService activeService;
    private SharedPreferences preferences;
    private MaterialSwitch toggle;
    private MaterialButton reload;
    private TextView status;
    private TextView reloadStatus;
    private boolean reloading;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        DynamicColors.applyToActivityIfAvailable(this);
        setContentView(R.layout.activity_settings);
        var root = findViewById(R.id.settings_root);
        ViewCompat.setOnApplyWindowInsetsListener(root, (view, insets) -> {
            var bars = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.displayCutout());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });
        toggle = findViewById(R.id.enable);
        status = findViewById(R.id.service_status);
        reload = findViewById(R.id.reload);
        reloadStatus = findViewById(R.id.reload_status);
        reload.setOnClickListener(view -> reload());
        findViewById(R.id.about).setOnClickListener(view -> showAbout());
        render(false, R.string.connect);
        XposedServiceHelper.registerListener(new ConnectionListener(this));
    }

    private static final class ConnectionListener implements XposedServiceHelper.OnServiceListener {
        private final WeakReference<SettingsActivity> activity;

        ConnectionListener(SettingsActivity owner) { activity = new WeakReference<>(owner); }

        @Override public void onServiceBind(XposedService service) {
            SettingsActivity owner = activity.get();
            if (owner != null) owner.runOnUiThread(() -> owner.bind(service));
        }

        @Override public void onServiceDied(XposedService service) {
            SettingsActivity owner = activity.get();
            if (owner == null) return;
            owner.runOnUiThread(() -> {
                if (!owner.isDestroyed() && owner.activeService == service) {
                    owner.activeService = null;
                    owner.preferences = null;
                    owner.reloadResult(R.string.connect, true);
                    owner.render(false, R.string.connect);
                }
            });
        }
    }

    private void bind(XposedService service) {
        if (isDestroyed()) return;
        activeService = service;
        preferences = null;
        render(false, R.string.connect);
        worker.execute(() -> {
            try {
                SharedPreferences remote = service.getRemotePreferences(GROUP);
                boolean enabled = remote.getBoolean(ENABLED, false);
                runOnUiThread(() -> {
                    if (isDestroyed() || activeService != service) return;
                    preferences = remote;
                    render(enabled, R.string.connected);
                });
            } catch (RuntimeException e) {
                runOnUiThread(() -> {
                    if (!isDestroyed() && activeService == service) render(false, R.string.save_failed);
                });
            }
        });
    }

    private void render(boolean enabled, int message) {
        toggle.setOnCheckedChangeListener(null);
        toggle.setChecked(enabled);
        toggle.setEnabled(preferences != null);
        status.setText(message);
        reload.setEnabled(activeService != null && preferences != null && !reloading);
        toggle.setOnCheckedChangeListener((button, checked) -> {
            SharedPreferences remote = preferences;
            if (remote == null || isDestroyed()) return;
            toggle.setEnabled(false);
            worker.execute(() -> {
                boolean saved;
                try { saved = remote.edit().putBoolean(ENABLED, checked).commit(); }
                catch (RuntimeException e) { saved = false; }
                boolean success = saved;
                runOnUiThread(() -> {
                    if (!isDestroyed() && preferences == remote) {
                        render(success ? checked : !checked, success ? R.string.connected : R.string.save_failed);
                    }
                });
            });
        });
    }

    private void reload() {
        var service = activeService;
        if (service == null || reloading) return;
        reloadResult(R.string.reload_loading, false);
        worker.execute(() -> {
            try {
                var target = service.getRunningTargets().stream()
                        .filter(process -> HookEntry.TARGET.equals(process.getProcessName()))
                        .findFirst().orElse(null);
                if (target == null) {
                    runOnUiThread(() -> reloadResult(R.string.reload_no_target, true));
                    return;
                }
                service.hotReloadModule(target, null, (process, result) -> {
                    int message = switch (result.status()) {
                        case SUCCEEDED -> R.string.reload_success;
                        case IN_PROGRESS -> R.string.reload_loading;
                        case PROCESS_DIED -> R.string.reload_no_target;
                        case UNSUPPORTED -> R.string.reload_unsupported;
                        case FAILED -> R.string.reload_retry;
                    };
                    runOnUiThread(() -> reloadResult(message, message != R.string.reload_loading));
                });
            } catch (RuntimeException e) {
                runOnUiThread(() -> reloadResult(R.string.reload_retry, true));
            }
        });
    }

    private void reloadResult(int message, boolean finished) {
        if (isDestroyed()) return;
        reloading = !finished;
        reloadStatus.setText(message);
        reload.setEnabled(finished && activeService != null && preferences != null);
    }

    private void showAbout() {
        new MaterialAlertDialogBuilder(this).setTitle(R.string.about)
                .setMessage(getString(R.string.about_text, BuildConfig.VERSION_NAME))
                .setNeutralButton(R.string.upstream, (dialog, which) -> openLink("https://github.com/nanbeimerco/Galaxy-Downmixer"))
                .setNegativeButton(R.string.licenses, (dialog, which) -> showLicenses())
                .setPositiveButton(android.R.string.ok, null).show();
    }

    private void showLicenses() {
        try (var reader = new java.io.BufferedReader(new java.io.InputStreamReader(
                getAssets().open("THIRD_PARTY_NOTICES.txt"), java.nio.charset.StandardCharsets.UTF_8))) {
            String notices = reader.lines().collect(java.util.stream.Collectors.joining("\n"));
            new MaterialAlertDialogBuilder(this).setTitle(R.string.licenses).setMessage(notices)
                    .setPositiveButton(android.R.string.ok, null).show();
        } catch (java.io.IOException error) {
            openLink("https://github.com/OneUI-Mods/GalaxyDownmixer/blob/main/NOTICE");
        }
    }

    private void openLink(String url) {
        try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); }
        catch (android.content.ActivityNotFoundException error) {
            Toast.makeText(this, R.string.link_unavailable, Toast.LENGTH_LONG).show();
        }
    }

    @Override protected void onDestroy() {
        worker.shutdown();
        super.onDestroy();
    }
}
