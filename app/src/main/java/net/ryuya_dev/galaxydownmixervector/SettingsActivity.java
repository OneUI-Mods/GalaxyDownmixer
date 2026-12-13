package net.ryuya_dev.galaxydownmixervector;

import android.content.SharedPreferences;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import androidx.activity.result.contract.ActivityResultContracts;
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
    static final String GUARD_RESET_EPOCH = "guard_reset_epoch";
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private XposedService activeService;
    private SharedPreferences preferences;
    private MaterialSwitch toggle;
    private MaterialButton reload;
    private TextView status;
    private TextView reloadStatus;
    private TextView guardStatus;
    private MaterialButton guardReset;
    private boolean reloading;
    private MeterView meters;
    private TextView meterStatus;
    private MaterialButton eq, mute;
    private MeterProvider.Reader reader;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Runnable meterUpdate = this::updateMeter;
    private boolean visible;
    private long renewAt;
    private int lastMeterStatus;
    private com.google.android.material.textfield.TextInputLayout presetEditor;
    private final androidx.activity.result.ActivityResultLauncher<String[]> getPreset =
            registerForActivityResult(new ActivityResultContracts.OpenDocument(), this::importPreset);

    private static final int[] ROUTE_LABELS = {R.string.profile_default, R.string.profile_speaker,
            R.string.profile_wired, R.string.profile_bluetooth, R.string.profile_usb};

    @Override public void onCreate(Bundle state) {
        if (AppTheme.isMaterialYouEnabled(this)) DynamicColors.applyToActivityIfAvailable(this);
        super.onCreate(state);
        setContentView(R.layout.activity_settings);
        AppTheme.bind(this);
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
        guardStatus = findViewById(R.id.guard_status);
        guardReset = findViewById(R.id.guard_reset);
        eq = findViewById(R.id.eq);
        mute = findViewById(R.id.mute);
        meters = findViewById(R.id.meters);
        meterStatus = findViewById(R.id.meter_status);
        eq.setOnClickListener(view -> chooseProfile());
        mute.setOnClickListener(view -> chooseMutes());
        reload.setOnClickListener(view -> reload());
        guardReset.setOnClickListener(view -> resetCrashGuard());
        findViewById(R.id.about).setOnClickListener(view -> showAbout());
        render(false, R.string.connect);
        XposedServiceHelper.registerListener(new ConnectionListener(this));
    }

    @Override protected void onStart() {
        super.onStart();
        visible = true;
        reader = MeterProvider.start(getApplicationContext());
        renewAt = 0;
        updateGuardStatus();
        updateMeter();
    }

    @Override protected void onStop() {
        visible = false;
        ui.removeCallbacks(meterUpdate);
        if (reader != null) { reader.close(); reader = null; }
        SharedPreferences remote = preferences;
        if (remote != null) worker.execute(() -> {
            try { remote.edit().remove(DspRuntime.METER).commit(); }
            catch (RuntimeException ignored) { }
        });
        super.onStop();
    }

    private void updateMeter() {
        if (!visible) return;
        boolean active = reader != null && reader.sample(meters.peak, meters.rms);
        int message = reader == null ? R.string.meter_unavailable : active ? R.string.meter_active : R.string.meter_wait;
        if (message != lastMeterStatus) meterStatus.setText(message);
        if (active || lastMeterStatus == R.string.meter_active) meters.update(active);
        lastMeterStatus = message;
        long now = SystemClock.elapsedRealtime();
        SharedPreferences remote = preferences;
        if (reader != null && remote != null && now >= renewAt) {
            renewAt = now + 4_000;
            worker.execute(() -> {
                try { remote.edit().putLong(DspRuntime.METER, now).commit(); }
                catch (RuntimeException ignored) { }
            });
        }
        ui.postDelayed(meterUpdate, 100);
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
        eq.setEnabled(preferences != null);
        mute.setEnabled(preferences != null);
        reload.setEnabled(activeService != null && preferences != null && !reloading);
        guardReset.setEnabled(preferences != null);
        updateGuardStatus();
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

    private void chooseMutes() {
        SharedPreferences remote = preferences;
        if (remote == null) return;
        int mask = remote.getInt(DspRuntime.MUTE, 0);
        boolean[] muted = new boolean[MatrixDownmixer.CHANNELS];
        for (int i = 0; i < muted.length; i++) muted[i] = (mask & (1 << i)) != 0;
        String[] names = java.util.Arrays.copyOf(MeterView.LABELS, muted.length);
        new MaterialAlertDialogBuilder(this).setTitle(R.string.input_mute)
                .setMultiChoiceItems(names, muted, (dialog, which, checked) -> muted[which] = checked)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.save, (dialog, which) -> {
                    int value = 0;
                    for (int i = 0; i < muted.length; i++) if (muted[i]) value |= 1 << i;
                    commit(remote.edit().putInt(DspRuntime.MUTE, value));
                }).show();
    }

    private void chooseProfile() {
        SharedPreferences remote = preferences;
        if (remote == null) return;
        var profiles = new java.util.LinkedHashMap<String, String>();
        for (int i = 0; i < ROUTE_LABELS.length; i++) profiles.put(DspRuntime.ROUTES[i], getString(ROUTE_LABELS[i]));
        for (var entry : remote.getAll().entrySet()) {
            if (entry.getKey().startsWith("label_device_") && entry.getValue() instanceof String name) {
                profiles.put(entry.getKey().substring(6), name);
            }
        }
        var audio = getSystemService(android.media.AudioManager.class);
        if (audio != null) for (var device : audio.getDevices(android.media.AudioManager.GET_DEVICES_OUTPUTS)) {
            String route = DspRuntime.route(device);
            if (route.equals("wired") || route.equals("bluetooth") || route.equals("usb")) {
                profiles.putIfAbsent(DspRuntime.deviceKey(device), device.getProductName().toString());
            }
        }
        var routes = new java.util.ArrayList<>(profiles.keySet());
        String[] labels = profiles.values().toArray(new String[0]);
        new MaterialAlertDialogBuilder(this).setTitle(R.string.eq)
                .setItems(labels, (dialog, index) -> editProfile(routes.get(index), labels[index]))
                .setNegativeButton(android.R.string.cancel, null).show();
    }

    private void editProfile(String route, String label) {
        SharedPreferences remote = preferences;
        if (remote == null) return;
        String profile = remote.contains(DspRuntime.eqKey(route)) ? route : DspRuntime.ROUTES[0];
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        int inset = (int) (24 * getResources().getDisplayMetrics().density);
        body.setPadding(inset, 0, inset, 0);
        TextView help = new TextView(this);
        help.setText(R.string.eq_example);
        help.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyMedium);
        help.setPadding(0, 0, 0, inset / 2);
        body.addView(help);
        var editor = new com.google.android.material.textfield.TextInputLayout(this);
        editor.setBoxBackgroundMode(com.google.android.material.textfield.TextInputLayout.BOX_BACKGROUND_OUTLINE);
        editor.setHint(R.string.eq_hint);
        EditText preset = new com.google.android.material.textfield.TextInputEditText(editor.getContext());
        preset.setMinLines(3);
        preset.setMaxLines(7);
        preset.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE |
                android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        preset.setText(remote.getString(DspRuntime.eqKey(profile), ""));
        editor.addView(preset);
        body.addView(editor);
        MaterialButton importFile = new MaterialButton(this, null,
                com.google.android.material.R.attr.materialButtonTonalStyle);
        importFile.setText(R.string.eq_import);
        importFile.setOnClickListener(view -> getPreset.launch(new String[]{"text/*", "application/octet-stream"}));
        body.addView(importFile);
        MaterialSwitch swap = new MaterialSwitch(this);
        swap.setText(R.string.eq_swap);
        swap.setMinHeight(inset * 2);
        swap.setChecked(remote.getBoolean(DspRuntime.swapKey(profile), false));
        body.addView(swap);

        android.widget.ScrollView content = new android.widget.ScrollView(this);
        content.addView(body);
        var builder = new MaterialAlertDialogBuilder(this).setTitle(label).setView(content)
                .setNegativeButton(android.R.string.cancel, null).setPositiveButton(R.string.save, null);
        if (!route.equals(DspRuntime.ROUTES[0])) builder.setNeutralButton(R.string.eq_inherit, (dialog, which) ->
                commit(remote.edit().remove(DspRuntime.eqKey(route)).remove(DspRuntime.swapKey(route))
                        .remove(DspRuntime.labelKey(route))));
        var dialog = builder.create();
        presetEditor = editor;
        dialog.setOnDismissListener(ignored -> { if (presetEditor == editor) presetEditor = null; });
        dialog.show();
        dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).setOnClickListener(view -> {
            String text = preset.getText().toString();
            if (!validPreset(editor, text)) return;
            var edit = remote.edit().putString(DspRuntime.eqKey(route), text).putBoolean(DspRuntime.swapKey(route), swap.isChecked());
            if (route.startsWith("device_")) edit.putString(DspRuntime.labelKey(route), label);
            commit(edit);
            dialog.dismiss();
        });
    }

    private void importPreset(Uri uri) {
        var editor = presetEditor;
        if (uri == null || editor == null) return;
        worker.execute(() -> {
            try (var input = getContentResolver().openInputStream(uri)) {
                if (input == null) throw new java.io.IOException();
                var output = new java.io.ByteArrayOutputStream();
                byte[] bytes = new byte[4096];
                int count;
                while ((count = input.read(bytes)) >= 0) {
                    if (output.size() + count > 32768) throw new java.io.IOException();
                    output.write(bytes, 0, count);
                }
                String text = output.toString(java.nio.charset.StandardCharsets.UTF_8.name());
                runOnUiThread(() -> {
                    if (editor == presetEditor && !isDestroyed()) {
                        var field = editor.getEditText();
                        if (field == null) return;
                        field.setText(text);
                        validPreset(editor, text);
                    }
                });
            } catch (java.io.IOException | RuntimeException e) {
                runOnUiThread(() -> toast(R.string.eq_file_failed));
            }
        });
    }

    private boolean validPreset(com.google.android.material.textfield.TextInputLayout editor, String text) {
        try {
            EqProfile.parse(text);
            editor.setError(null);
            return true;
        }
        catch (IllegalArgumentException error) {
            editor.setError(getString(R.string.eq_invalid, Integer.parseInt(error.getMessage())));
            return false;
        }
    }

    private void commit(SharedPreferences.Editor edit) {
        worker.execute(() -> {
            try { if (edit.commit()) return; }
            catch (RuntimeException ignored) { }
            runOnUiThread(() -> toast(R.string.save_failed));
        });
    }

    private void updateGuardStatus() {
        if (guardStatus == null) return;
        boolean blocked = MeterProvider.isGuardBlocked(this);
        guardStatus.setText(blocked ? R.string.guard_blocked : R.string.guard_normal);
    }

    /** RemotePreferences の reset_epoch を更新し、ローカルの保護状態表示をクリアする。 */
    private void resetCrashGuard() {
        SharedPreferences remote = preferences;
        if (remote == null || isDestroyed()) return;
        guardReset.setEnabled(false);
        worker.execute(() -> {
            boolean saved;
            try {
                long nextEpoch = remote.getLong(GUARD_RESET_EPOCH, 0L) + 1L;
                saved = remote.edit().putLong(GUARD_RESET_EPOCH, nextEpoch).commit();
                if (saved) {
                    MeterProvider.clearGuardBlocked(getApplicationContext());
                }
            } catch (RuntimeException error) {
                saved = false;
            }
            boolean success = saved;
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                guardReset.setEnabled(preferences != null);
                guardStatus.setText(success ? R.string.guard_reset_done : R.string.save_failed);
            });
        });
    }

    private void toast(int id) {
        if (!isDestroyed()) Toast.makeText(this, id, Toast.LENGTH_LONG).show();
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
        startActivity(new Intent(this, NoticesActivity.class));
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
