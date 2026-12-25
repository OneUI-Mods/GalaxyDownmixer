package net.ryuya_dev.galaxydownmixervector;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/** AppleDexResolver の 3 段ネイティブロード・キャッシュキー・永続キャッシュを検証する単体テスト。 */
public final class AppleDexResolverTest {
    @Rule public final TemporaryFolder tempFolder = new TemporaryFolder();

    @Test public void resolvesThreeTierNativeLoadPath() throws Exception {
        // 1 段目: nativeLibraryDir/libdexkit.so が存在すれば最優先で選ばれる
        File libDir = tempFolder.newFolder("lib");
        File extracted = new File(libDir, "libdexkit.so");
        assertTrue(extracted.createNewFile());
        String tier1 = AppleDexResolver.resolveNativeLoadPath(
                libDir.getAbsolutePath(),
                null,
                new String[]{"arm64-v8a"}
        );
        assertEquals(extracted.getAbsolutePath(), tier1);

        // 2 段目: 展開済みが無く、APK に STORED な lib/arm64-v8a/libdexkit.so がある場合
        File storedApk = tempFolder.newFile("module_stored.apk");
        writeApkWithLib(storedApk, "lib/arm64-v8a/libdexkit.so", ZipEntry.STORED);
        String tier2 = AppleDexResolver.resolveNativeLoadPath(
                tempFolder.newFolder("empty_lib").getAbsolutePath(),
                storedApk.getAbsolutePath(),
                new String[]{"arm64-v8a"}
        );
        assertEquals(storedApk.getAbsolutePath() + "!/lib/arm64-v8a/libdexkit.so", tier2);

        // 3 段目フォールバック: APK 内エントリが DEFLATED 圧縮の場合は null を返し System.loadLibrary へ委ねる
        File deflatedApk = tempFolder.newFile("module_deflated.apk");
        writeApkWithLib(deflatedApk, "lib/arm64-v8a/libdexkit.so", ZipEntry.DEFLATED);
        String tier3 = AppleDexResolver.resolveNativeLoadPath(
                tempFolder.newFolder("empty_lib2").getAbsolutePath(),
                deflatedApk.getAbsolutePath(),
                new String[]{"arm64-v8a"}
        );
        assertNull(tier3);
    }

    @Test public void buildsDistinctCacheKeysForAllGenerationFields() {
        var baseApks = List.of(
                new AppleDexResolver.ApkEntry("/data/app/base.apk", 10_000L, 1000L),
                new AppleDexResolver.ApkEntry("/data/app/split_config.arm64_v8a.apk", 4_000L, 1000L)
        );
        var base = new AppleDexResolver.HostGeneration(
                AppleDexResolver.SCHEMA_VERSION,
                11,
                "samsung/e3q/e3q:17/BP3A/1:user/release-keys",
                37,
                5000L,
                1_700_000_000_000L,
                baseApks
        );
        String keyBase = AppleDexResolver.buildCacheKey(base);

        assertNotEquals(keyBase, AppleDexResolver.buildCacheKey(new AppleDexResolver.HostGeneration(
                99, 11, base.buildFingerprint(), 37, 5000L, 1_700_000_000_000L, baseApks)));
        assertNotEquals(keyBase, AppleDexResolver.buildCacheKey(new AppleDexResolver.HostGeneration(
                1, 12, base.buildFingerprint(), 37, 5000L, 1_700_000_000_000L, baseApks)));
        assertNotEquals(keyBase, AppleDexResolver.buildCacheKey(new AppleDexResolver.HostGeneration(
                1, 11, "other/fp", 37, 5000L, 1_700_000_000_000L, baseApks)));
        assertNotEquals(keyBase, AppleDexResolver.buildCacheKey(new AppleDexResolver.HostGeneration(
                1, 11, base.buildFingerprint(), 36, 5000L, 1_700_000_000_000L, baseApks)));
        assertNotEquals(keyBase, AppleDexResolver.buildCacheKey(new AppleDexResolver.HostGeneration(
                1, 11, base.buildFingerprint(), 37, 5001L, 1_700_000_000_000L, baseApks)));
        assertNotEquals(keyBase, AppleDexResolver.buildCacheKey(new AppleDexResolver.HostGeneration(
                1, 11, base.buildFingerprint(), 37, 5000L, 1_700_000_009_000L, baseApks)));
        assertNotEquals(keyBase, AppleDexResolver.buildCacheKey(new AppleDexResolver.HostGeneration(
                1, 11, base.buildFingerprint(), 37, 5000L, 1_700_000_000_000L,
                List.of(baseApks.get(0), new AppleDexResolver.ApkEntry("/data/app/split_config.arm64_v8a.apk", 9_999L, 1000L)))));
    }

    @Test public void persistsAndValidatesDexCacheAtomically() throws Exception {
        File cacheDir = new File(tempFolder.getRoot(), AppleDexResolver.CACHE_SUBDIR);
        String key = "s1|m11|sdk37|fp=test|hv=5000|ut=100|apks=/base.apk:100:10";

        AppleDexResolver.writeCache(cacheDir, key, new AppleDexResolver.CacheEntry(
                AppleDexResolver.STATE_READY, "com.example.DefaultAudioSink", "configure"));

        AppleDexResolver.CacheEntry loaded = AppleDexResolver.readCache(cacheDir, key);
        assertNotNull(loaded);
        assertTrue(loaded.isReady());
        assertEquals("com.example.DefaultAudioSink", loaded.className());
        assertEquals("configure", loaded.methodName());

        // 世代キーが一致しない場合はキャッシュミス扱いになること
        assertNull(AppleDexResolver.readCache(cacheDir, key + "|changed"));

        // missing 状態も正しく永続化・復元できること
        AppleDexResolver.writeCache(cacheDir, key, new AppleDexResolver.CacheEntry(
                AppleDexResolver.STATE_MISSING, "", ""));
        AppleDexResolver.CacheEntry missing = AppleDexResolver.readCache(cacheDir, key);
        assertNotNull(missing);
        assertTrue(missing.isMissing());

        // 破損キャッシュファイルでは例外にならず null を返すこと
        File raw = new File(cacheDir, AppleDexResolver.CACHE_FILE_NAME);
        try (FileOutputStream out = new FileOutputStream(raw)) {
            out.write("state=corrupted\n".getBytes(StandardCharsets.UTF_8));
        }
        assertNull(AppleDexResolver.readCache(cacheDir, key));
    }

    private static void writeApkWithLib(File target, String entryName, int method) throws Exception {
        byte[] payload = "ELF_DUMMY_LIBDEXKIT".getBytes(StandardCharsets.UTF_8);
        try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(target))) {
            ZipEntry entry = new ZipEntry(entryName);
            entry.setMethod(method);
            if (method == ZipEntry.STORED) {
                entry.setSize(payload.length);
                entry.setCompressedSize(payload.length);
                CRC32 crc = new CRC32();
                crc.update(payload);
                entry.setCrc(crc.getValue());
            }
            zos.putNextEntry(entry);
            zos.write(payload);
            zos.closeEntry();
        }
    }

    @Test public void unreadableSplitNeverBecomesNegativeCache() throws Exception {
        File base = tempFolder.newFile("base.apk");
        writeApkWithLib(base, "classes.dex", ZipEntry.STORED);
        File resources = tempFolder.newFile("resources.apk");
        writeApkWithLib(resources, "resources.arsc", ZipEntry.STORED);
        File damaged = tempFolder.newFile("damaged.apk");
        assertEquals(AppleDexResolver.DexStatus.PRESENT, AppleDexResolver.hasDex(base.getPath()).status());
        assertEquals(AppleDexResolver.DexStatus.ABSENT, AppleDexResolver.hasDex(resources.getPath()).status());
        assertEquals(AppleDexResolver.DexStatus.READ_ERROR, AppleDexResolver.hasDex(damaged.getPath()).status());
        var result = AppleDexResolver.scanChecked(new String[]{base.getPath(), resources.getPath(), damaged.getPath()},
                files -> { throw new AssertionError("読込失敗を無視して探索した"); });
        assertEquals(AppleDexResolver.OutcomeType.TRANSIENT_ERROR, result.type());
        assertNull(result.cacheEntry());
        var complete = AppleDexResolver.scanChecked(new String[]{base.getPath(), resources.getPath(), base.getPath()},
                files -> {
                    assertEquals(List.of(new AppleDexResolver.DexFile(base.getPath(), 1)), files);
                    return AppleDexResolver.ScanOutcome.missing(new NoSuchMethodException());
                });
        assertTrue(complete.cacheEntry().isMissing());
    }

    @Test public void incompleteScansAndLinkageFailuresAreRetried() throws Exception {
        File base = tempFolder.newFile("base.apk");
        writeApkWithLib(base, "classes.dex", ZipEntry.DEFLATED);
        for (AppleDexResolver.Scanner scanner : List.<AppleDexResolver.Scanner>of(
                files -> { throw new NoClassDefFoundError(); },
                files -> { throw new ClassNotFoundException(); },
                files -> { throw new java.io.IOException(); },
                files -> { throw new ReflectiveOperationException(new LinkageError()); })) {
            var outcome = AppleDexResolver.scanChecked(new String[]{base.getPath()}, scanner);
            assertEquals(AppleDexResolver.OutcomeType.TRANSIENT_ERROR, outcome.type());
            assertNull(outcome.cacheEntry());
        }
    }

    @Test public void methodAndCallerDescriptorsRoundTripInOneCache() throws Exception {
        File dir = tempFolder.newFolder("cache");
        var entry = new AppleDexResolver.CacheEntry(AppleDexResolver.STATE_READY, "AudioSink", "configure",
                List.of("Ltest/Audio;->play()V", "Ltest/Audio;->submit([I)V"));
        AppleDexResolver.writeCache(dir, "key", entry);
        assertEquals(entry, AppleDexResolver.readCache(dir, "key"));
    }
}
