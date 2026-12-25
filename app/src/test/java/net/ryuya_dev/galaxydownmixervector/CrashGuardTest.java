package net.ryuya_dev.galaxydownmixervector;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/** Apple Music 向け CrashGuard の連続クラッシュ抑止・自動解除・手動リセットを検証する単体テスト。 */
public final class CrashGuardTest {
    @Rule public final TemporaryFolder tempFolder = new TemporaryFolder();

    private static final CrashGuard.Generation GEN_V1 = new CrashGuard.Generation(
            11,
            5000L,
            "samsung/e3q/e3q:17/BP3A/1:user/release-keys"
    );

    @Test public void blocksAfterThreeConsecutiveUnhealthyCrashesWithinWindow() {
        CrashGuard guard = new CrashGuard(tempFolder.getRoot());
        long t0 = 1_700_000_000_000L;

        assertTrue(guard.evaluateAndArm(GEN_V1, 101, t0, List.of(), 0L).allowed());
        assertEquals(1, guard.evaluateAndArm(GEN_V1, 102, t0 + 5_000L, List.of(), 0L).crashCount());
        assertEquals(2, guard.evaluateAndArm(GEN_V1, 103, t0 + 10_000L, List.of(), 0L).crashCount());

        CrashGuard.ArmResult blocked = guard.evaluateAndArm(GEN_V1, 104, t0 + 15_000L, List.of(), 0L);
        assertFalse(blocked.allowed());
        assertTrue(blocked.blocked());
        assertEquals(3, blocked.crashCount());

        assertFalse(guard.evaluateAndArm(GEN_V1, 105, t0 + 20_000L, List.of(), 0L).allowed());
    }

    @Test public void ignoresRepeatedSystemExitsBeforeMarkHealthy() {
        CrashGuard guard = new CrashGuard(tempFolder.getRoot());
        long startMs = 1_700_000_000_000L;
        int pid = 501;
        assertTrue(guard.evaluateAndArm(GEN_V1, pid, startMs, List.of(), 0L).allowed());

        // 各理由で起動から 4 秒後に終了し、markHealthy を呼ばずに次の起動を評価する。
        for (int reason : List.of(ApplicationExitInfo.REASON_OTHER,
                ApplicationExitInfo.REASON_FREEZER, ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE)) {
            for (int attempt = 1; attempt <= 4; attempt++) {
                CrashGuard.ExitRecord exit = new CrashGuard.ExitRecord(pid, reason,
                        ActivityManager.RunningAppProcessInfo.IMPORTANCE_CACHED, startMs + 4_000L);
                pid++;
                startMs += 5_000L;
                CrashGuard.ArmResult result = guard.evaluateAndArm(GEN_V1, pid, startMs, List.of(exit), 0L);

                String message = "終了理由 " + reason + " の " + attempt + " 回目";
                assertEquals(message, 0, result.crashCount());
                assertTrue(message, result.allowed());
                assertFalse(message, result.blocked());
            }
        }
    }

    @Test public void countsCrashAndForegroundAnrButIgnoresBenignAndBackgroundAnr() {
        CrashGuard guard = new CrashGuard(tempFolder.getRoot());
        long t0 = 1_700_000_000_000L;

        assertTrue(guard.evaluateAndArm(GEN_V1, 201, t0, List.of(), 0L).allowed());
        assertTrue(guard.markHealthySafely(201));

        // healthy 到達後の REASON_CRASH → 1 件目
        CrashGuard.ArmResult r2 = guard.evaluateAndArm(GEN_V1, 202, t0 + 20_000L, List.of(
                new CrashGuard.ExitRecord(201, ApplicationExitInfo.REASON_CRASH,
                        ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND, t0 + 18_000L)
        ), 0L);
        assertTrue(r2.allowed());
        assertEquals(1, r2.crashCount());

        // ユーザー停止（REASON_USER_REQUESTED）→ 誤計上しない
        CrashGuard.ArmResult r3 = guard.evaluateAndArm(GEN_V1, 203, t0 + 30_000L, List.of(
                new CrashGuard.ExitRecord(202, ApplicationExitInfo.REASON_USER_REQUESTED,
                        ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND, t0 + 25_000L)
        ), 0L);
        assertEquals(1, r3.crashCount());

        // バックグラウンド ANR → 誤計上しない
        CrashGuard.ArmResult r4 = guard.evaluateAndArm(GEN_V1, 204, t0 + 40_000L, List.of(
                new CrashGuard.ExitRecord(203, ApplicationExitInfo.REASON_ANR,
                        ActivityManager.RunningAppProcessInfo.IMPORTANCE_CACHED, t0 + 35_000L)
        ), 0L);
        assertEquals(1, r4.crashCount());

        // REASON_CRASH_NATIVE → 2 件目
        CrashGuard.ArmResult r5 = guard.evaluateAndArm(GEN_V1, 205, t0 + 50_000L, List.of(
                new CrashGuard.ExitRecord(204, ApplicationExitInfo.REASON_CRASH_NATIVE,
                        ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND, t0 + 45_000L)
        ), 0L);
        assertEquals(2, r5.crashCount());

        // フォアグラウンド ANR → 3 件目で抑止
        CrashGuard.ArmResult r6 = guard.evaluateAndArm(GEN_V1, 206, t0 + 60_000L, List.of(
                new CrashGuard.ExitRecord(205, ApplicationExitInfo.REASON_ANR,
                        ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND, t0 + 55_000L)
        ), 0L);
        assertFalse(r6.allowed());
        assertTrue(r6.blocked());
    }

    @Test public void expiresCrashesOlderThanSixHundredSeconds() {
        CrashGuard guard = new CrashGuard(tempFolder.getRoot());
        long t0 = 1_700_000_000_000L;

        guard.evaluateAndArm(GEN_V1, 301, t0, List.of(), 0L);
        assertEquals(1, guard.evaluateAndArm(GEN_V1, 302, t0 + 5_000L, List.of(), 0L).crashCount());
        assertEquals(2, guard.evaluateAndArm(GEN_V1, 303, t0 + 10_000L, List.of(), 0L).crashCount());

        CrashGuard.ArmResult afterWindow = guard.evaluateAndArm(GEN_V1, 304, t0 + 650_000L, List.of(), 0L);
        assertTrue(afterWindow.allowed());
        assertEquals(1, afterWindow.crashCount());
    }

    @Test public void resetsOnVersionFingerprintOrEpochAndRetainsGeneration() throws Exception {
        CrashGuard guard = new CrashGuard(tempFolder.getRoot());
        long t0 = 1_700_000_000_000L;

        guard.evaluateAndArm(GEN_V1, 401, t0, List.of(), 0L);
        guard.evaluateAndArm(GEN_V1, 402, t0 + 1_000L, List.of(), 0L);
        guard.evaluateAndArm(GEN_V1, 403, t0 + 2_000L, List.of(), 0L);
        assertFalse(guard.evaluateAndArm(GEN_V1, 404, t0 + 3_000L, List.of(), 0L).allowed());

        // RemotePreferences の resetEpoch 更新で手動解除し、直後のクラッシュが確実に計上されること
        CrashGuard.ArmResult manual = guard.evaluateAndArm(GEN_V1, 405, t0 + 4_000L, List.of(), 1L);
        assertTrue(manual.allowed());
        assertTrue(manual.resetByEpoch());
        assertEquals(0, manual.crashCount());
        assertEquals(1, guard.evaluateAndArm(GEN_V1, 406, t0 + 5_000L, List.of(), 1L).crashCount());

        // モジュール更新・Apple Music 更新・Build.FINGERPRINT 更新で自動解除されること
        var genV2 = new CrashGuard.Generation(12, 5000L, GEN_V1.buildFingerprint());
        assertTrue(guard.evaluateAndArm(genV2, 407, t0 + 6_000L, List.of(), 1L).resetByGeneration());
        var genHost2 = new CrashGuard.Generation(12, 5001L, GEN_V1.buildFingerprint());
        assertTrue(guard.evaluateAndArm(genHost2, 408, t0 + 7_000L, List.of(), 1L).resetByGeneration());
        var genFp2 = new CrashGuard.Generation(12, 5001L, "samsung/e3q/e3q:17/BP3A/2:user/release-keys");
        assertTrue(guard.evaluateAndArm(genFp2, 409, t0 + 8_000L, List.of(), 1L).resetByGeneration());

        // 破損ファイルがあっても例外にならず安全に再初期化されること
        File corrupt = new File(tempFolder.getRoot(), CrashGuard.GUARD_FILE_NAME);
        try (FileOutputStream out = new FileOutputStream(corrupt)) {
            out.write("blocked=invalid\nmodule_version=NaN\n".getBytes(StandardCharsets.UTF_8));
        }
        assertTrue(guard.evaluateAndArm(genFp2, 410, t0 + 9_000L, List.of(), 1L).allowed());
    }

    @Test public void healthyWriteAndLockFailuresStayInsideGuard() {
        File root = tempFolder.getRoot();
        CrashGuard guard = new CrashGuard(root);
        guard.evaluateAndArm(GEN_V1, 101, 1000, List.of(), 0);
        File temp = new File(root, CrashGuard.GUARD_FILE_NAME + ".tmp");
        assertTrue(temp.mkdir());
        assertFalse(guard.markHealthySafely(101));
        assertTrue(guard.readState().inFlight());
        assertTrue(temp.delete());
        assertTrue(guard.markHealthySafely(101));
        assertFalse(guard.markHealthySafely(101));
        assertFalse(new CrashGuard(new File(root, CrashGuard.GUARD_FILE_NAME)).markHealthySafely(101));
    }

    @Test public void blockedStateIsNotRewritten() throws Exception {
        var guard = new CrashGuard(tempFolder.getRoot());
        for (int pid = 1; pid <= 4; pid++) guard.evaluateAndArm(GEN_V1, pid, 1000L * pid, List.of(), 0);
        var before = guard.readState();
        assertTrue(before.blocked());
        // 再保存が走ると作業用ファイルが置き換えられる。
        File marker = tempFolder.newFile(CrashGuard.GUARD_FILE_NAME + ".tmp");
        var result = guard.evaluateAndArm(GEN_V1, 5, 5000, List.of(), 0);
        assertFalse(result.allowed());
        assertTrue(result.blocked());
        var unknownVersion = new CrashGuard.Generation(GEN_V1.moduleVersion(), -1L, GEN_V1.buildFingerprint());
        assertFalse(guard.evaluateAndArm(unknownVersion, 6, 6000, List.of(), 0).allowed());
        assertTrue(marker.isFile());
        assertEquals(before, guard.readState());
    }

    @Test public void thirdCrashStillSuppressesHooksWhenPersistenceFails() {
        var guard = new CrashGuard(tempFolder.getRoot());
        for (int pid = 1; pid <= 3; pid++) {
            assertTrue(guard.evaluateAndArm(GEN_V1, pid, 1000L * pid, List.of(), 0).allowed());
        }
        assertTrue(new File(tempFolder.getRoot(), CrashGuard.GUARD_FILE_NAME + ".tmp").mkdir());
        var result = guard.evaluateAndArm(GEN_V1, 4, 4000L, List.of(), 0);
        assertFalse(result.allowed());
        assertTrue(result.blocked());
        assertEquals(3, result.crashCount());
        assertEquals(2, guard.readState().crashTimestamps().size());
    }

    @Test public void reloadArmsSamePidWithoutCountingItAsACrash() {
        var guard = new CrashGuard(tempFolder.getRoot());
        guard.evaluateAndArm(GEN_V1, 10, 1000, List.of(), 0);
        assertEquals(0, guard.evaluateAndArm(GEN_V1, 10, 2000, List.of(), 0).crashCount());
        assertTrue(guard.markHealthySafely(10));
        var next = new CrashGuard.Generation(20, GEN_V1.hostVersion(), GEN_V1.buildFingerprint());
        var armed = guard.evaluateAndArm(next, 10, 3000, List.of(), 0);
        assertTrue(armed.allowed());
        assertTrue(armed.resetByGeneration());
        assertTrue(guard.readState().inFlight());
        assertEquals(3000, guard.readState().inFlightAtMs());
        assertEquals(20, guard.readState().moduleVersion());
        assertEquals(1, guard.evaluateAndArm(next, 11, 4000, List.of(), 0).crashCount());
    }
}
