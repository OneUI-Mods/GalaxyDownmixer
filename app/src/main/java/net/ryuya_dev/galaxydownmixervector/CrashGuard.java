package net.ryuya_dev.galaxydownmixervector;

import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.util.Log;
import dev.ryuya.xposedkit.CrashGuardPolicy;
import dev.ryuya.xposedkit.CrashGuardState;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Apple Music 向けの軽量クラッシュ保護（CrashGuard）。
 * DE ストレージ専用サブディレクトリ（galaxydownmixer_guard/guard.properties）へ
 * FileChannel.lock() + fd.sync() + 原子リネームで同期保存し、
 * 起動後 15 秒の healthy() 未到達または ApplicationExitInfo により
 * 600 秒以内に 3 回連続クラッシュを検知した場合にフック登録を自動抑止する。
 */
final class CrashGuard {
    private static final String TAG = "GalaxyDownmixerVector";
    static final String GUARD_SUBDIR = "galaxydownmixer_guard";
    static final String GUARD_FILE_NAME = "guard.properties";
    static final long HEALTHY_DELAY_MS = 15_000L;
    static final long WINDOW_MS = CrashGuardPolicy.DEFAULT_STRIKE_WINDOW_MS;
    static final int MAX_CRASHES = CrashGuardPolicy.DEFAULT_MAX_STRIKES;

    private static final String PROP_MODULE_VERSION = "module_version";
    private static final String PROP_HOST_VERSION = "host_version";
    private static final String PROP_BUILD_FINGERPRINT = "build_fingerprint";
    private static final String PROP_RESET_EPOCH = "reset_epoch";
    private static final String PROP_BLOCKED = "blocked";
    private static final String PROP_BLOCK_REASON = "block_reason";
    private static final String PROP_IN_FLIGHT = "in_flight";
    private static final String PROP_IN_FLIGHT_PID = "in_flight_pid";
    private static final String PROP_IN_FLIGHT_AT_MS = "in_flight_at_ms";
    private static final String PROP_LAST_EXIT_TIMESTAMP = "last_exit_timestamp";
    private static final String PROP_CRASH_TIMESTAMPS = "crash_timestamps";

    /** 世代判定に使用するモジュール・Apple Music・OS のバージョン情報。 */
    record Generation(int moduleVersion, long hostVersion, String buildFingerprint) { }

    private static String scopeSignature(Generation generation) {
        return generation.hostVersion() + "|" + generation.buildFingerprint();
    }

    /** ApplicationExitInfo のテスト可能な軽量表現。 */
    record ExitRecord(int pid, int reason, int importance, long timestampMs) { }

    /** 永続化される保護状態。 */
    record GuardState(
            int moduleVersion,
            long hostVersion,
            String buildFingerprint,
            long resetEpoch,
            boolean blocked,
            String blockReason,
            boolean inFlight,
            int inFlightPid,
            long inFlightAtMs,
            long lastExitTimestamp,
            List<Long> crashTimestamps
    ) {
        static GuardState empty() {
            return new GuardState(0, -1L, "", 0L, false, "", false, 0, 0L, 0L, List.of());
        }

        boolean hasGeneration() {
            return moduleVersion > 0 || (buildFingerprint != null && !buildFingerprint.isEmpty());
        }
    }

    /** 起動時の評価＋arm 結果。 */
    record ArmResult(
            boolean allowed,
            boolean blocked,
            int crashCount,
            String reason,
            boolean resetByGeneration,
            boolean resetByEpoch
    ) { }

    private final File storeDir;
    private final File guardFile;
    private final File tempFile;
    private final File lockFile;
    private final long healthyDelayMs;
    private final long windowMs;
    private final int maxCrashes;

    private final AtomicBoolean timerCancelled = new AtomicBoolean(false);
    private volatile Handler mainHandler;
    private volatile Runnable healthyTask;

    CrashGuard(File storeDir) {
        this(storeDir, HEALTHY_DELAY_MS, WINDOW_MS, MAX_CRASHES);
    }

    CrashGuard(File storeDir, long healthyDelayMs, long windowMs, int maxCrashes) {
        this.storeDir = storeDir;
        this.guardFile = new File(storeDir, GUARD_FILE_NAME);
        this.tempFile = new File(storeDir, GUARD_FILE_NAME + ".tmp");
        this.lockFile = new File(storeDir, "guard.lock");
        this.healthyDelayMs = healthyDelayMs;
        this.windowMs = windowMs;
        this.maxCrashes = maxCrashes;
    }

    /** ホストの DE ストレージ専用サブディレクトリを使用して CrashGuard を生成する。 */
    static CrashGuard forHost(Context context) {
        Context deContext = context.isDeviceProtectedStorage()
                ? context
                : context.createDeviceProtectedStorageContext();
        return new CrashGuard(new File(deContext.getFilesDir(), GUARD_SUBDIR));
    }

    /** 現在のモジュール・Apple Music・OS フィンガープリントを取得する。 */
    static Generation currentGeneration(Context context) {
        long hostVersion = -1L;
        try {
            hostVersion = context.getPackageManager().getPackageInfo(context.getPackageName(), 0).getLongVersionCode();
        } catch (Exception ignored) { }
        return new Generation(
                BuildConfig.VERSION_CODE,
                hostVersion,
                Build.FINGERPRINT != null ? Build.FINGERPRINT : ""
        );
    }

    /** ApplicationExitInfo の履歴を収集する。 */
    static List<ExitRecord> collectExitRecords(Context context) {
        try {
            ActivityManager manager = context.getSystemService(ActivityManager.class);
            if (manager == null) return List.of();
            List<ApplicationExitInfo> infos = manager.getHistoricalProcessExitReasons(context.getPackageName(), 0, 16);
            List<ExitRecord> result = new ArrayList<>(infos.size());
            for (ApplicationExitInfo info : infos) {
                result.add(new ExitRecord(info.getPid(), info.getReason(), info.getImportance(), info.getTimestamp()));
            }
            return result;
        } catch (RuntimeException ignored) {
            return List.of();
        }
    }

    /**
     * 前回終了理由および healthy() 未到達状態を評価し、許容される場合のみ現在 PID を inFlight として同期保存する。
     */
    ArmResult evaluateAndArm(
            Generation generation,
            int currentPid,
            long nowMs,
            List<ExitRecord> exits,
            long remoteResetEpoch
    ) {
        return withFileLock(() -> evaluateAndArmUnlocked(generation, currentPid, nowMs, exits, remoteResetEpoch));
    }

    private static GuardState healthyState(
            Generation generation, long effectiveEpoch, int pid, long inFlightAtMs, long lastExitTimestamp
    ) {
        CrashGuardState healthy = CrashGuardPolicy.evaluateHealthy(
                generation.moduleVersion(), scopeSignature(generation), effectiveEpoch);
        return new GuardState(
                healthy.getModuleVersion(),
                generation.hostVersion(),
                generation.buildFingerprint(),
                healthy.getResetEpoch(),
                healthy.getDisabled(),
                "",
                false,
                pid,
                inFlightAtMs,
                lastExitTimestamp,
                List.of()
        );
    }

    private ArmResult evaluateAndArmUnlocked(
            Generation generation,
            int currentPid,
            long nowMs,
            List<ExitRecord> exits,
            long remoteResetEpoch
    ) {
        GuardState state = readStateUnlocked();
        boolean resetByGeneration = false;
        boolean resetByEpoch = false;

        // モジュール版・Apple Music 版・Build.FINGERPRINT のいずれかが更新されたら保護状態を自動解除する
        if (state.hasGeneration() && (
                state.moduleVersion() != generation.moduleVersion()
                        || state.hostVersion() != generation.hostVersion()
                        || !state.buildFingerprint().equals(generation.buildFingerprint())
        )) {
            state = healthyState(generation, Math.max(state.resetEpoch(), remoteResetEpoch),
                    0, 0L, maxExitTimestamp(exits, nowMs));
            resetByGeneration = true;
        } else if (!state.hasGeneration()) {
            state = new GuardState(
                    generation.moduleVersion(),
                    generation.hostVersion(),
                    generation.buildFingerprint(),
                    Math.max(state.resetEpoch(), remoteResetEpoch),
                    state.blocked(),
                    state.blockReason(),
                    state.inFlight(),
                    state.inFlightPid(),
                    state.inFlightAtMs(),
                    state.lastExitTimestamp(),
                    state.crashTimestamps()
            );
        }

        // RemotePreferences の resetEpoch 更新を検知した場合は世代情報を保持したまま解除する
        if (remoteResetEpoch > state.resetEpoch()) {
            state = healthyState(generation, remoteResetEpoch, 0, 0L,
                    Math.max(state.lastExitTimestamp(), maxExitTimestamp(exits, nowMs)));
            resetByEpoch = true;
        }

        if (state.blocked()) {
            writeStateUnlocked(state);
            return new ArmResult(false, true, state.crashTimestamps().size(), state.blockReason(),
                    resetByGeneration, resetByEpoch);
        }

        List<ExitRecord> newerExits = new ArrayList<>();
        long maxNewExitTs = state.lastExitTimestamp();
        for (ExitRecord record : exits) {
            if (record.timestampMs() > state.lastExitTimestamp()) {
                newerExits.add(record);
                if (record.timestampMs() > maxNewExitTs) {
                    maxNewExitTs = record.timestampMs();
                }
            }
        }

        String crashReason = null;
        long crashTimeMs = nowMs;
        if (state.inFlightPid() > 0 && state.inFlightPid() != currentPid) {
            ExitRecord prevExit = null;
            for (ExitRecord record : newerExits) {
                if (record.pid() == state.inFlightPid()) {
                    prevExit = record;
                    break;
                }
            }
            if (state.inFlight()) {
                if (prevExit != null) {
                    if (isCrashExit(prevExit)) {
                        crashReason = "exit_reason_" + prevExit.reason();
                        crashTimeMs = validTimestamp(prevExit.timestampMs(), nowMs);
                    } else if (!isBenignExit(prevExit)) {
                        crashReason = "unhealthy_exit_" + prevExit.reason();
                        crashTimeMs = validTimestamp(prevExit.timestampMs(), nowMs);
                    }
                } else {
                    crashReason = "unhealthy_previous_pid";
                }
            } else if (prevExit != null && isCrashExit(prevExit)) {
                crashReason = "runtime_crash_" + prevExit.reason();
                crashTimeMs = validTimestamp(prevExit.timestampMs(), nowMs);
            }
        }

        List<Long> activeWindow = new ArrayList<>();
        for (Long ts : state.crashTimestamps()) {
            if (ts != null && ts <= nowMs && (nowMs - ts) <= windowMs) {
                activeWindow.add(ts);
            }
        }
        boolean blocked;
        if (crashReason != null) {
            String signature = scopeSignature(generation);
            CrashGuardState currentKitState = new CrashGuardState(
                    state.moduleVersion(), signature, activeWindow.size(), state.blocked(), state.resetEpoch(),
                    activeWindow.isEmpty() ? 0L : activeWindow.get(activeWindow.size() - 1),
                    activeWindow.isEmpty() ? 0L : activeWindow.get(0)
            );
            // 前回の終了を評価するため、今回の試行可否ではなく加算後の抑止状態を使う。
            CrashGuardState next = CrashGuardPolicy.evaluateBegin(
                    currentKitState, state.moduleVersion(), signature, state.resetEpoch(), nowMs, maxCrashes, windowMs
            ).getSecond();
            blocked = next.getDisabled();
            activeWindow.add(crashTimeMs);
        } else {
            // 新しいクラッシュがない場合は保存済みの履歴だけで判定する。
            blocked = activeWindow.size() >= maxCrashes;
        }

        if (blocked) {
            String finalReason = crashReason != null && !crashReason.isEmpty()
                    ? crashReason
                    : (!state.blockReason().isEmpty() ? state.blockReason() : "consecutive_crashes");
            List<Long> trimmed = activeWindow.size() > maxCrashes
                    ? activeWindow.subList(activeWindow.size() - maxCrashes, activeWindow.size())
                    : activeWindow;
            GuardState blockedState = new GuardState(
                    state.moduleVersion(),
                    state.hostVersion(),
                    state.buildFingerprint(),
                    state.resetEpoch(),
                    true,
                    finalReason,
                    false,
                    currentPid,
                    nowMs,
                    maxNewExitTs,
                    List.copyOf(trimmed)
            );
            writeStateUnlocked(blockedState);
            return new ArmResult(false, true, blockedState.crashTimestamps().size(), finalReason,
                    resetByGeneration, resetByEpoch);
        }

        GuardState armedState = new GuardState(
                state.moduleVersion(),
                state.hostVersion(),
                state.buildFingerprint(),
                state.resetEpoch(),
                false,
                "",
                true,
                currentPid,
                nowMs,
                maxNewExitTs,
                List.copyOf(activeWindow)
        );
        writeStateUnlocked(armedState);
        return new ArmResult(true, false, armedState.crashTimestamps().size(),
                crashReason != null ? crashReason : "", resetByGeneration, resetByEpoch);
    }

    /** 起動後 15 秒の安定稼働確認時に inFlight 状態と連続クラッシュ履歴を解除する。 */
    boolean markHealthy(int currentPid) {
        return withFileLock(() -> {
            GuardState state = readStateUnlocked();
            if (state.blocked() || state.inFlightPid() != currentPid) return false;
            Generation generation = new Generation(state.moduleVersion(), state.hostVersion(), state.buildFingerprint());
            GuardState updated = healthyState(generation, state.resetEpoch(),
                    state.inFlightPid(), state.inFlightAtMs(), state.lastExitTimestamp());
            writeStateUnlocked(updated);
            return true;
        });
    }

    /** ホットリロード時など、旧世代の healthy() タイマーを確実に解除する。 */
    void cancelHealthyTimer() {
        timerCancelled.set(true);
        Runnable task = healthyTask;
        Handler handler = mainHandler;
        healthyTask = null;
        if (task != null && handler != null) {
            try {
                handler.removeCallbacks(task);
            } catch (RuntimeException ignored) { }
        }
    }

    /** 起動後 15 秒後にバックグラウンドスレッドで markHealthy() を実行するタイマーを登録する。 */
    void scheduleHealthyTimer(int currentPid) {
        cancelHealthyTimer();
        timerCancelled.set(false);
        Handler handler = mainHandler;
        if (handler == null) {
            handler = new Handler(Looper.getMainLooper());
            mainHandler = handler;
        }
        Runnable task = () -> {
            if (timerCancelled.get()) return;
            Thread worker = new Thread(() -> {
                if (timerCancelled.get()) return;
                try {
                    if (markHealthy(currentPid)) {
                        Log.i(TAG, "CrashGuard marked healthy (pid=" + currentPid + ")");
                    }
                } catch (RuntimeException error) {
                    Log.w(TAG, "CrashGuard markHealthy failed", error);
                }
            }, "DownmixerGuardHealthy");
            worker.start();
        };
        healthyTask = task;
        handler.postDelayed(task, healthyDelayMs);
    }

    /** テスト・診断用に現在の保存状態を読み取る。 */
    GuardState readState() {
        return withFileLock(this::readStateUnlocked);
    }

    static boolean isCrashExit(ExitRecord record) {
        int reason = record.reason();
        if (reason == ApplicationExitInfo.REASON_CRASH || reason == ApplicationExitInfo.REASON_CRASH_NATIVE) {
            return true;
        }
        return reason == ApplicationExitInfo.REASON_ANR
                && record.importance() <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE;
    }

    static boolean isBenignExit(ExitRecord record) {
        return switch (record.reason()) {
            case ApplicationExitInfo.REASON_EXIT_SELF,
                    ApplicationExitInfo.REASON_LOW_MEMORY,
                    ApplicationExitInfo.REASON_USER_REQUESTED,
                    ApplicationExitInfo.REASON_USER_STOPPED,
                    ApplicationExitInfo.REASON_DEPENDENCY_DIED,
                    ApplicationExitInfo.REASON_PERMISSION_CHANGE,
                    ApplicationExitInfo.REASON_PACKAGE_STATE_CHANGE,
                    ApplicationExitInfo.REASON_PACKAGE_UPDATED -> true;
            // 空プロセス回収・Freezer 停止・過剰リソース回収による通常終了をクラッシュに誤計上しない。
            case ApplicationExitInfo.REASON_OTHER,
                    ApplicationExitInfo.REASON_FREEZER,
                    ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> true;
            case ApplicationExitInfo.REASON_ANR ->
                    record.importance() > ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE;
            default -> false;
        };
    }

    private interface LockedAction<T> {
        T run();
    }

    private <T> T withFileLock(LockedAction<T> action) {
        if (!storeDir.exists()) {
            storeDir.mkdirs();
        }
        try (RandomAccessFile raf = new RandomAccessFile(lockFile, "rw");
             FileChannel channel = raf.getChannel();
             FileLock ignored = channel.lock()) {
            return action.run();
        } catch (IOException error) {
            throw new IllegalStateException("CrashGuard file lock failed", error);
        }
    }

    private GuardState readStateUnlocked() {
        if (!guardFile.isFile()) return GuardState.empty();
        Properties props = new Properties();
        try (FileInputStream input = new FileInputStream(guardFile)) {
            props.load(input);
        } catch (IOException | IllegalArgumentException ignored) {
            return GuardState.empty();
        }
        List<Long> timestamps = new ArrayList<>();
        String rawTs = props.getProperty(PROP_CRASH_TIMESTAMPS, "");
        if (!rawTs.isEmpty()) {
            for (String token : rawTs.split(",")) {
                String trimmed = token.trim();
                if (!trimmed.isEmpty()) {
                    try {
                        timestamps.add(Long.parseLong(trimmed));
                    } catch (NumberFormatException ignored) { }
                }
            }
        }
        return new GuardState(
                parseInt(props.getProperty(PROP_MODULE_VERSION), 0),
                parseLong(props.getProperty(PROP_HOST_VERSION), -1L),
                props.getProperty(PROP_BUILD_FINGERPRINT, ""),
                parseLong(props.getProperty(PROP_RESET_EPOCH), 0L),
                Boolean.parseBoolean(props.getProperty(PROP_BLOCKED, "false")),
                props.getProperty(PROP_BLOCK_REASON, ""),
                Boolean.parseBoolean(props.getProperty(PROP_IN_FLIGHT, "false")),
                parseInt(props.getProperty(PROP_IN_FLIGHT_PID), 0),
                parseLong(props.getProperty(PROP_IN_FLIGHT_AT_MS), 0L),
                parseLong(props.getProperty(PROP_LAST_EXIT_TIMESTAMP), 0L),
                List.copyOf(timestamps)
        );
    }

    private void writeStateUnlocked(GuardState state) {
        if (!storeDir.exists()) {
            storeDir.mkdirs();
        }
        Properties props = new Properties();
        props.setProperty(PROP_MODULE_VERSION, Integer.toString(state.moduleVersion()));
        props.setProperty(PROP_HOST_VERSION, Long.toString(state.hostVersion()));
        props.setProperty(PROP_BUILD_FINGERPRINT, state.buildFingerprint());
        props.setProperty(PROP_RESET_EPOCH, Long.toString(state.resetEpoch()));
        props.setProperty(PROP_BLOCKED, Boolean.toString(state.blocked()));
        props.setProperty(PROP_BLOCK_REASON, state.blockReason());
        props.setProperty(PROP_IN_FLIGHT, Boolean.toString(state.inFlight()));
        props.setProperty(PROP_IN_FLIGHT_PID, Integer.toString(state.inFlightPid()));
        props.setProperty(PROP_IN_FLIGHT_AT_MS, Long.toString(state.inFlightAtMs()));
        props.setProperty(PROP_LAST_EXIT_TIMESTAMP, Long.toString(state.lastExitTimestamp()));
        StringBuilder tsBuilder = new StringBuilder();
        for (int i = 0; i < state.crashTimestamps().size(); i++) {
            if (i > 0) tsBuilder.append(',');
            tsBuilder.append(state.crashTimestamps().get(i));
        }
        props.setProperty(PROP_CRASH_TIMESTAMPS, tsBuilder.toString());

        try {
            try (FileOutputStream output = new FileOutputStream(tempFile)) {
                props.store(output, null);
                output.flush();
                output.getFD().sync();
            }
            try {
                Files.move(
                        tempFile.toPath(),
                        guardFile.toPath(),
                        StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.ATOMIC_MOVE
                );
            } catch (Exception ignored) {
                if (!tempFile.renameTo(guardFile)) {
                    Files.move(tempFile.toPath(), guardFile.toPath(), StandardCopyOption.REPLACE_EXISTING);
                }
            }
        } catch (IOException error) {
            throw new IllegalStateException("CrashGuard state write failed", error);
        }
    }

    private static long maxExitTimestamp(List<ExitRecord> exits, long fallback) {
        long max = 0L;
        for (ExitRecord record : exits) {
            if (record.timestampMs() > max) max = record.timestampMs();
        }
        return max > 0L ? max : fallback;
    }

    private static long validTimestamp(long candidate, long nowMs) {
        return (candidate > 0L && candidate <= nowMs) ? candidate : nowMs;
    }

    private static int parseInt(String value, int fallback) {
        if (value == null || value.isEmpty()) return fallback;
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    private static long parseLong(String value, long fallback) {
        if (value == null || value.isEmpty()) return fallback;
        try {
            return Long.parseLong(value.trim());
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }
}
