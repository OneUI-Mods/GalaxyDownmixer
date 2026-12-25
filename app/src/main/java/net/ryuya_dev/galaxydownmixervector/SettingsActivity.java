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
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class SettingsActivity extends AppCompatActivity {
    static final String GROUP = "downmixer";
    static final String ENABLED = "enabled";
    static final String GUARD_RESET_EPOCH = "guard_reset_epoch";
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final VectorConnection.Observer connection = this::bind;
    private final SharedPreferences.OnSharedPreferenceChangeListener guardChanges = (prefs, key) -> {
        if (key == null || MeterProvider.KEY_GUARD_BLOCKED.equals(key)) updateGuardStatus();
    };
    private SharedPreferences guardPreferences;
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
    private Bundle presetState;
    private MaterialSwitch presetSwap;
    private androidx.appcompat.app.AlertDialog presetDialog;
    private boolean readingPreset;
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
        if (state != null) presetState = state.getBundle("preset");
        toggle = findViewById(R.id.enable);
        toggle.setSaveEnabled(false);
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
        guardPreferences = MeterProvider.guardPreferences(this);
        VectorConnection.INSTANCE.observe(connection);
    }

    @Override protected void onStart() {
        super.onStart();
        visible = true;
        guardPreferences.registerOnSharedPreferenceChangeListener(guardChanges);
        reader = MeterProvider.start(getApplicationContext());
        renewAt = 0;
        updateGuardStatus();
        updateMeter();
        restoreEditor();
    }

    @Override protected void onStop() {
        visible = false;
        guardPreferences.unregisterOnSharedPreferenceChangeListener(guardChanges);
        ui.removeCallbacks(meterUpdate);
        if (reader != null) { reader.close(); reader = null; }
        SharedPreferences remote = preferences;
        if (remote != null && renewAt != 0) VectorConnection.INSTANCE.notifyMeter(remote, 0);
        renewAt = 0;
        super.onStop();
    }

    private void updateMeter() {
        ui.removeCallbacks(meterUpdate);
        if (!visible) return;
        boolean active = reader != null && reader.sample(meters.peak, meters.rms);
        int message = reader == null ? R.string.meter_unavailable : active ? R.string.meter_active : R.string.meter_wait;
        if (message != lastMeterStatus) meterStatus.setText(message);
        if (active || lastMeterStatus == R.string.meter_active) meters.update(active);
        lastMeterStatus = message;
        SharedPreferences remote = preferences;
        if (reader == null || remote == null) return;
        long now = SystemClock.elapsedRealtime();
        if (now >= renewAt) {
            // 表示中の生存確認は共有メモリで行い、後から起動するプレーヤー用の期限だけ延長する。
            renewAt = now + DspRuntime.METER_LEASE * 3 / 4;
            VectorConnection.INSTANCE.notifyMeter(remote, now);
        }
        ui.postDelayed(meterUpdate, active ? 100 : 500);
    }

    private void bind(XposedService service) {
        if (isDestroyed()) return;
        activeService = service;
        preferences = null;
        renewAt = 0;
        reloading = false;
        reloadStatus.setText("");
        render(false, R.string.connect);
        updateMeter();
        if (service == null) return;
        worker.execute(() -> {
            try {
                SharedPreferences remote = service.getRemotePreferences(GROUP);
                boolean enabled = remote.getBoolean(ENABLED, false);
                runOnUiThread(() -> {
                    if (isDestroyed() || activeService != service) return;
                    preferences = remote;
                    render(enabled, R.string.connected);
                    updateMeter();
                    restoreEditor();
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
        var types = new java.util.HashMap<String, String>();
        for (int i = 0; i < ROUTE_LABELS.length; i++) profiles.put(DspRuntime.ROUTES[i], getString(ROUTE_LABELS[i]));
        for (var entry : remote.getAll().entrySet()) {
            if (entry.getKey().startsWith("label_device_") && entry.getValue() instanceof String name) {
                String key = entry.getKey().substring(6);
                profiles.put(key, name);
                types.put(key, remote.getString(DspRuntime.typeKey(key), DspRuntime.ROUTES[0]));
            }
        }
        var audio = getSystemService(android.media.AudioManager.class);
        if (audio != null) for (var device : audio.getDevices(android.media.AudioManager.GET_DEVICES_OUTPUTS)) {
            String route = DspRuntime.route(device);
            if (route.equals("wired") || route.equals("bluetooth") || route.equals("usb")) {
                String key = DspRuntime.deviceKey(device);
                profiles.putIfAbsent(key, device.getProductName().toString());
                types.put(key, route);
            }
        }
        var routes = new java.util.ArrayList<>(profiles.keySet());
        String[] labels = profiles.values().toArray(new String[0]);
        new MaterialAlertDialogBuilder(this).setTitle(R.string.eq)
                .setItems(labels, (dialog, index) -> {
                    String selected = routes.get(index);
                    editProfile(selected, types.getOrDefault(selected, selected), labels[index]);
                })
                .setNegativeButton(android.R.string.cancel, null).show();
    }

    private void editProfile(String selected, String route, String label) {
        SharedPreferences remote = preferences;
        if (remote == null) return;
        String profile = DspRuntime.profileKey(remote, selected, route);
        presetState = new Bundle();
        presetState.putString("selected", selected);
        presetState.putString("route", route);
        presetState.putString("label", label);
        presetState.putString("text", remote.getString(DspRuntime.eqKey(profile), ""));
        presetState.putBoolean("swap", remote.getBoolean(DspRuntime.swapKey(profile), false));
        restoreEditor();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        if (presetState != null) {
            if (presetEditor != null && presetEditor.getEditText() != null) {
                presetState.putString("text", presetEditor.getEditText().getText().toString());
                presetState.putBoolean("swap", presetSwap.isChecked());
            }
            state.putBundle("preset", new Bundle(presetState));
        }
        super.onSaveInstanceState(state);
    }

    /** 接続とファイル選択結果はどちらが先に届いても同じ編集対象へ戻す。 */
    private void restoreEditor() {
        if (!visible || preferences == null || presetState == null) return;
        if (presetEditor != null) {
            readPendingPreset();
            return;
        }
        String selected = presetState.getString("selected");
        String route = presetState.getString("route");
        String label = presetState.getString("label");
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
        preset.setText(presetState.getString("text", ""));
        editor.addView(preset);
        body.addView(editor);
        MaterialButton importFile = new MaterialButton(this, null,
                com.google.android.material.R.attr.materialButtonTonalStyle);
        importFile.setText(R.string.eq_import);
        importFile.setOnClickListener(view -> {
            if (readingPreset || presetState.getBoolean("waiting")) return;
            presetState.putBoolean("waiting", true);
            try {
                getPreset.launch(new String[]{"text/*", "application/octet-stream"});
            } catch (android.content.ActivityNotFoundException error) {
                presetState.putBoolean("waiting", false);
                toast(R.string.eq_file_failed);
            }
        });
        body.addView(importFile);
        MaterialSwitch swap = new MaterialSwitch(this);
        swap.setText(R.string.eq_swap);
        swap.setMinHeight(inset * 2);
        swap.setChecked(presetState.getBoolean("swap"));
        body.addView(swap);

        android.widget.ScrollView content = new android.widget.ScrollView(this);
        content.addView(body);
        var builder = new MaterialAlertDialogBuilder(this).setTitle(label).setView(content)
                .setNegativeButton(android.R.string.cancel, null).setPositiveButton(R.string.save, null);
        if (!selected.equals(DspRuntime.ROUTES[0])) builder.setNeutralButton(R.string.eq_inherit, (dialog, which) -> {
            if (preferences != null) commit(preferences.edit()
                    .remove(DspRuntime.eqKey(selected)).remove(DspRuntime.swapKey(selected))
                    .remove(DspRuntime.labelKey(selected)).remove(DspRuntime.typeKey(selected)));
        });
        var dialog = builder.create();
        presetEditor = editor;
        presetSwap = swap;
        presetDialog = dialog;
        dialog.setOnDismissListener(ignored -> {
            if (presetEditor != editor) return;
            presetEditor = null;
            presetSwap = null;
            presetDialog = null;
            presetState = null;
            readingPreset = false;
        });
        dialog.show();
        dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).setOnClickListener(view -> {
            String text = preset.getText().toString();
            if (!validPreset(editor, text) || readingPreset) return;
            SharedPreferences remote = preferences;
            if (remote == null) {
                toast(R.string.connect);
                return;
            }
            var edit = remote.edit().putString(DspRuntime.eqKey(selected), text)
                    .putBoolean(DspRuntime.swapKey(selected), swap.isChecked());
            if (selected.startsWith("device_")) {
                edit.putString(DspRuntime.labelKey(selected), label).putString(DspRuntime.typeKey(selected), route);
            }
            commit(edit);
            dialog.dismiss();
        });
        readPendingPreset();
    }

    private void importPreset(Uri uri) {
        if (presetState == null || !presetState.getBoolean("waiting")) return;
        presetState.putBoolean("waiting", false);
        if (uri != null) presetState.putString("uri", uri.toString());
        restoreEditor();
    }

    private void readPendingPreset() {
        var editor = presetEditor;
        String pendingUri = presetState.getString("uri");
        if (pendingUri == null || readingPreset) return;
        readingPreset = true;
        Uri uri = Uri.parse(pendingUri);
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
                        readingPreset = false;
                        presetState.remove("uri");
                        var field = editor.getEditText();
                        if (field == null) return;
                        field.setText(text);
                        validPreset(editor, text);
                    }
                });
            } catch (java.io.IOException | RuntimeException e) {
                runOnUiThread(() -> {
                    if (editor != presetEditor || isDestroyed()) return;
                    readingPreset = false;
                    presetState.remove("uri");
                    toast(R.string.eq_file_failed);
                });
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
        boolean blocked = guardPreferences.getBoolean(MeterProvider.KEY_GUARD_BLOCKED, false);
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
                    finishReload(service, R.string.reload_no_target);
                    return;
                }
                service.hotReloadModule(target, null, (process, result) -> {
                    int message = switch (result.status()) {
                        case SUCCEEDED -> R.string.reload_success;
                        case IN_PROGRESS -> R.string.reload_busy;
                        case PROCESS_DIED -> R.string.reload_no_target;
                        case UNSUPPORTED -> R.string.reload_unsupported;
                        case FAILED -> R.string.reload_retry;
                    };
                    finishReload(service, message);
                });
            } catch (RuntimeException e) {
                finishReload(service, R.string.reload_retry);
            }
        });
    }

    private void finishReload(XposedService service, int message) {
        // IN_PROGRESS もこの要求の最終応答なので、次の操作を受け付ける。
        runOnUiThread(() -> {
            if (activeService == service) reloadResult(message, true);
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
        VectorConnection.INSTANCE.remove(connection);
        if (presetDialog != null) presetDialog.dismiss();
        worker.shutdown();
        super.onDestroy();
    }
}
