package net.ryuya_dev.galaxydownmixervector;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.os.Build;
import android.os.Process;
import dev.ryuya.xposedkit.DexKitDeoptScanner;
import dev.ryuya.xposedkit.InlineDeoptimizer;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Properties;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import org.luckypray.dexkit.DexKitBridge;
import org.luckypray.dexkit.query.FindMethod;
import org.luckypray.dexkit.query.matchers.MethodMatcher;
import org.luckypray.dexkit.result.MethodData;

/**
 * Apple Music 内の DefaultAudioSink.configure を DexKit で解決し、
 * ホスト DE ストレージ専用サブディレクトリへ永続キャッシュするリゾルバー。
 * libdexkit.so は 3 段フォールバックで安全にロードし、スレッド数を 2 に制限する。
 */
final class AppleDexResolver {
    static final int SCHEMA_VERSION = 2;
    static final String CACHE_SUBDIR = "galaxydownmixer_cache";
    static final String CACHE_FILE_NAME = "dex_cache.properties";
    static final String STATE_READY = "ready";
    static final String STATE_MISSING = "missing";
    private static final int DEXKIT_THREADS = 2;
    private static final int MAX_CALLERS = 512;
    private static final Pattern DEX_NAME = Pattern.compile("classes[0-9]*[.]dex");
    private static final String PROP_CALLERS = "callers";

    private static final String PROP_CACHE_KEY = "cache_key";
    private static final String PROP_STATE = "state";
    private static final String PROP_CLASS_NAME = "class_name";
    private static final String PROP_METHOD_NAME = "method_name";

    private static final Object NATIVE_LOCK = new Object();
    private static volatile ApplicationInfo moduleInfo;
    private static volatile boolean nativeLoaded;

    private AppleDexResolver() { }

    /** 個別 APK ファイルの世代識別情報。 */
    record ApkEntry(String path, long length, long lastModified) { }

    /** キャッシュ世代キーを構成するホスト・OS・モジュール情報。 */
    record HostGeneration(
            int schemaVersion,
            int moduleVersion,
            String buildFingerprint,
            int sdkInt,
            long hostVersionCode,
            long hostLastUpdateTime,
            List<ApkEntry> apks
    ) { }

    /** 永続キャッシュに保存される解決結果。 */
    record CacheEntry(String state, String className, String methodName, List<String> callers) {
        CacheEntry(String state, String className, String methodName) {
            this(state, className, methodName, List.of());
        }

        boolean isReady() {
            return STATE_READY.equals(state)
                    && className != null && !className.isEmpty()
                    && methodName != null && !methodName.isEmpty();
        }

        boolean isMissing() {
            return STATE_MISSING.equals(state);
        }
    }

    /** スキャン結果の分類（一時エラーでは負キャッシュを永続化しない）。 */
    enum OutcomeType { READY, MISSING, TRANSIENT_ERROR }

    /** DexKit 全 APK スキャンの結果。 */
    record ScanOutcome(OutcomeType type, SinkBinding binding, CacheEntry cacheEntry, Throwable error) {
        static ScanOutcome ready(SinkBinding binding, List<String> callers) {
            Method method = binding.configure;
            return new ScanOutcome(OutcomeType.READY, binding,
                    new CacheEntry(STATE_READY, method.getDeclaringClass().getName(), method.getName(), callers), null);
        }

        static ScanOutcome missing(Throwable error) {
            return new ScanOutcome(OutcomeType.MISSING, null, new CacheEntry(STATE_MISSING, "", ""), error);
        }

        static ScanOutcome transientError(Throwable error) {
            return new ScanOutcome(OutcomeType.TRANSIENT_ERROR, null, null, error);
        }
    }

    /** モジュール自身の ApplicationInfo を登録し、ホストプロセス内での 3 段ネイティブロードを有効化する。 */
    static void configureModule(ApplicationInfo info) {
        moduleInfo = info;
    }

    /**
     * 3 段フォールバックで libdexkit.so をロードする。
     * 1. nativeLibraryDir/libdexkit.so
     * 2. ZipFile(sourceDir) 内の STORED エントリ sourceDir!/lib/$abi/libdexkit.so
     * 3. System.loadLibrary("dexkit")
     */
    static void loadNative() {
        if (nativeLoaded) return;
        synchronized (NATIVE_LOCK) {
            if (nativeLoaded) return;
            ApplicationInfo info = moduleInfo;
            if (info == null) {
                System.loadLibrary("dexkit");
            } else {
                String[] abis = Process.is64Bit() ? Build.SUPPORTED_64_BIT_ABIS : Build.SUPPORTED_32_BIT_ABIS;
                String resolvedPath = resolveNativeLoadPath(info.nativeLibraryDir, info.sourceDir, abis);
                if (resolvedPath != null) {
                    System.load(resolvedPath);
                } else {
                    System.loadLibrary("dexkit");
                }
            }
            nativeLoaded = true;
        }
    }

    /**
     * 1 段目（展開済み .so）および 2 段目（APK 内 STORED エントリ）のロードパスを決定する。
     * 該当なしの場合は null を返し、呼び出し元が 3 段目 System.loadLibrary("dexkit") へフォールバックする。
     */
    static String resolveNativeLoadPath(String nativeLibraryDir, String sourceDir, String[] abis) {
        if (nativeLibraryDir != null && !nativeLibraryDir.isEmpty()) {
            File extracted = new File(nativeLibraryDir, "libdexkit.so");
            if (extracted.isFile()) {
                return extracted.getAbsolutePath();
            }
        }
        if (sourceDir != null && !sourceDir.isEmpty() && abis != null) {
            File apkFile = new File(sourceDir);
            if (apkFile.isFile()) {
                try (ZipFile zip = new ZipFile(apkFile)) {
                    for (String abi : abis) {
                        if (abi == null || abi.isEmpty()) continue;
                        String entryName = "lib/" + abi + "/libdexkit.so";
                        ZipEntry entry = zip.getEntry(entryName);
                        if (entry != null && entry.getMethod() == ZipEntry.STORED) {
                            return sourceDir + "!/" + entryName;
                        }
                    }
                } catch (IOException ignored) {
                    // APK 読み取り失敗時は 3 段目の System.loadLibrary へフォールバックする
                }
            }
        }
        return null;
    }

    /** ホスト世代情報からキャッシュキーを生成する。 */
    static String buildCacheKey(HostGeneration generation) {
        StringBuilder sb = new StringBuilder();
        sb.append("s").append(generation.schemaVersion())
                .append("|m").append(generation.moduleVersion())
                .append("|sdk").append(generation.sdkInt())
                .append("|fp=").append(generation.buildFingerprint())
                .append("|hv=").append(generation.hostVersionCode())
                .append("|ut=").append(generation.hostLastUpdateTime())
                .append("|apks=");
        List<ApkEntry> apks = generation.apks();
        for (int i = 0; i < apks.size(); i++) {
            if (i > 0) sb.append(';');
            ApkEntry entry = apks.get(i);
            sb.append(entry.path()).append(':').append(entry.length()).append(':').append(entry.lastModified());
        }
        return sb.toString();
    }

    /** ホストの DE ストレージ専用キャッシュディレクトリを返す。 */
    static File cacheDirectory(Context context) {
        Context deContext = context.isDeviceProtectedStorage()
                ? context
                : context.createDeviceProtectedStorageContext();
        return new File(deContext.getFilesDir(), CACHE_SUBDIR);
    }

    /** ホストの ApplicationInfo・PackageInfo から全 APK パスと世代情報を収集する。 */
    static HostGeneration captureHostGeneration(Context context) {
        ApplicationInfo appInfo = context.getApplicationInfo();
        LinkedHashSet<String> allPaths = new LinkedHashSet<>();
        allPaths.add(appInfo.sourceDir == null ? "" : appInfo.sourceDir);
        if (appInfo.splitSourceDirs != null) {
            String[] splits = Arrays.copyOf(appInfo.splitSourceDirs, appInfo.splitSourceDirs.length);
            Arrays.sort(splits, java.util.Comparator.nullsFirst(String::compareTo));
            for (String split : splits) allPaths.add(split == null ? "" : split);
        }
        List<ApkEntry> entries = new ArrayList<>(allPaths.size());
        for (String path : allPaths) {
            File file = new File(path);
            // 一時的に読めない分割 APK も残し、後続の完全性検査から漏らさない。
            entries.add(new ApkEntry(path, file.length(), file.lastModified()));
        }
        long hostVersionCode = -1L;
        long hostLastUpdateTime = 0L;
        try {
            PackageInfo pkgInfo = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
            hostVersionCode = pkgInfo.getLongVersionCode();
            hostLastUpdateTime = pkgInfo.lastUpdateTime;
        } catch (Exception ignored) {
            // PackageInfo が取得できない環境でも APK の長さ・更新時刻で世代判別を継続する
        }
        return new HostGeneration(
                SCHEMA_VERSION,
                BuildConfig.VERSION_CODE,
                Build.FINGERPRINT != null ? Build.FINGERPRINT : "",
                Build.VERSION.SDK_INT,
                hostVersionCode,
                hostLastUpdateTime,
                entries
        );
    }

    /** ホストのキャッシュファイルから世代キーに一致するエントリを読み出す。 */
    static CacheEntry readCache(File cacheDir, String expectedKey) {
        File file = new File(cacheDir, CACHE_FILE_NAME);
        if (!file.isFile()) return null;
        Properties props = new Properties();
        try (FileInputStream input = new FileInputStream(file)) {
            props.load(input);
        } catch (IOException | IllegalArgumentException ignored) {
            return null;
        }
        String storedKey = props.getProperty(PROP_CACHE_KEY);
        if (!expectedKey.equals(storedKey)) return null;
        String state = props.getProperty(PROP_STATE);
        if (!STATE_READY.equals(state) && !STATE_MISSING.equals(state)) return null;
        String className = props.getProperty(PROP_CLASS_NAME, "");
        String methodName = props.getProperty(PROP_METHOD_NAME, "");
        String raw = props.getProperty(PROP_CALLERS, "");
        List<String> callers = raw.isEmpty() ? List.of() : List.of(raw.split("\n"));
        if (callers.size() > MAX_CALLERS) return null;
        return new CacheEntry(state, className, methodName, callers);
    }

    /** キャッシュを一時ファイル + fd.sync() + 原子リネームで同期保存する。 */
    static void writeCache(File cacheDir, String cacheKey, CacheEntry entry) throws IOException {
        if (!cacheDir.exists() && !cacheDir.mkdirs() && !cacheDir.isDirectory()) {
            throw new IOException("Could not create cache directory: " + cacheDir);
        }
        Properties props = new Properties();
        props.setProperty(PROP_CACHE_KEY, cacheKey);
        props.setProperty(PROP_STATE, entry.state());
        props.setProperty(PROP_CALLERS, String.join("\n", entry.callers()));
        props.setProperty(PROP_CLASS_NAME, entry.className() != null ? entry.className() : "");
        props.setProperty(PROP_METHOD_NAME, entry.methodName() != null ? entry.methodName() : "");

        File tempFile = new File(cacheDir, CACHE_FILE_NAME + ".tmp");
        File targetFile = new File(cacheDir, CACHE_FILE_NAME);
        try (FileOutputStream output = new FileOutputStream(tempFile)) {
            props.store(output, null);
            output.flush();
            output.getFD().sync();
        }
        try {
            Files.move(
                    tempFile.toPath(),
                    targetFile.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE
            );
        } catch (Exception ignored) {
            if (!tempFile.renameTo(targetFile)) {
                Files.move(tempFile.toPath(), targetFile.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
        }
    }

    /** キャッシュ済みのクラス名・メソッド名から DexKit を起動せず SinkBinding を復元する。 */
    static SinkBinding resolveFromCache(ClassLoader host, CacheEntry entry) throws ReflectiveOperationException {
        if (!entry.isReady()) {
            throw new NoSuchMethodException("Cached entry is not ready");
        }
        Class<?> sinkClass = host.loadClass(entry.className());
        Method method = sinkClass.getDeclaredMethod(entry.methodName(), SinkBinding.CONFIGURE_PARAMETERS);
        return SinkBinding.fromCandidate(method);
    }

    enum DexStatus { PRESENT, ABSENT, READ_ERROR }

    record DexFile(String path, int count) {
        DexStatus status() {
            if (count < 0) return DexStatus.READ_ERROR;
            return count == 0 ? DexStatus.ABSENT : DexStatus.PRESENT;
        }
    }

    static DexFile hasDex(String path) {
        if (path == null || path.isEmpty()) return new DexFile(path, -1);
        try (ZipFile apk = new ZipFile(path)) {
            int count = 0;
            var entries = apk.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                if (DEX_NAME.matcher(entry.getName()).matches()) {
                    if (entry.getSize() <= 0) return new DexFile(path, -1);
                    count++;
                }
            }
            return new DexFile(path, count);
        } catch (IOException | RuntimeException ignored) {
            return new DexFile(path, -1);
        }
    }

    @FunctionalInterface
    interface Scanner {
        ScanOutcome scan(List<DexFile> files) throws ReflectiveOperationException, IOException;
    }

    static ScanOutcome scanAllApks(ClassLoader host, String[] apkPaths) {
        return scanAllApks(host, apkPaths, null);
    }

    static ScanOutcome scanAllApks(ClassLoader host, String[] apkPaths, Method attach) {
        return scanChecked(apkPaths, files -> scanDexFiles(host, files, attach));
    }

    /** 全 APK の読み取りと候補の照合が完了した場合だけ構造的不一致を記録する。 */
    static ScanOutcome scanChecked(String[] apkPaths, Scanner scanner) {
        try {
            var files = new ArrayList<DexFile>();
            for (String path : new LinkedHashSet<>(Arrays.asList(apkPaths))) {
                DexFile file = hasDex(path);
                switch (file.status()) {
                    case PRESENT -> files.add(file);
                    case ABSENT -> { }
                    case READ_ERROR -> throw new IOException("Unreadable APK: " + path);
                }
            }
            if (files.isEmpty()) throw new IOException("No readable DEX APK found");
            ScanOutcome outcome = scanner.scan(files);
            if (Thread.currentThread().isInterrupted()) throw new IOException("Interrupted scan");
            return outcome;
        } catch (ReflectiveOperationException | IOException | LinkageError | OutOfMemoryError | RuntimeException error) {
            return ScanOutcome.transientError(error);
        }
    }

    /** ベースと各分割 APK を一度ずつ開き、候補決定後も同じブリッジで呼び出し元を探索する。 */
    private static ScanOutcome scanDexFiles(ClassLoader host, List<DexFile> files, Method attach)
            throws ReflectiveOperationException, IOException {
        loadNative();
        var candidates = new LinkedHashSet<Method>();
        try (var session = new DexSession()) {
            for (DexFile file : files) {
                DexKitBridge dex = session.open(file);
                var query = FindMethod.create().matcher(MethodMatcher.create().returnType(void.class)
                        .paramTypes(SinkBinding.CONFIGURE_PARAMETERS));
                for (MethodData candidate : dex.findMethod(query)) {
                    if (!candidate.isMethod()) continue;
                    Method method = candidate.getMethodInstance(host);
                    try {
                        if (!Modifier.isStatic(method.getModifiers())
                                && SinkBinding.hasProcessorFields(method.getDeclaringClass())) {
                            candidates.add(method);
                        }
                    } catch (NoSuchFieldException ignored) {
                        // 同じ引数を持つ別クラスは候補から除く。クラスの解決失敗は上位に伝える。
                    }
                }
            }
            if (candidates.size() != 1) {
                return ScanOutcome.missing(new NoSuchMethodException("Ambiguous Apple Music audio sink: " + candidates.size()));
            }
            SinkBinding binding;
            try {
                binding = SinkBinding.fromCandidate(candidates.iterator().next());
            } catch (NoSuchFieldException | NoSuchMethodException mismatch) {
                return ScanOutcome.missing(mismatch);
            }
            var track = TrackRouting.trackMethods(binding, host);
            var targets = new ArrayList<>(List.of(binding.configure, track.create(), track.reuses()));
            if (attach != null) targets.add(attach);
            var descriptors = InlineDeoptimizer.expandTargetDescriptors(targets);
            var callers = new LinkedHashSet<String>();
            for (DexKitBridge dex : session.bridges) {
                for (String caller : DexKitDeoptScanner.scanCallers(dex, descriptors, MAX_CALLERS)) {
                    callers.add(caller);
                    if (callers.size() == MAX_CALLERS) break;
                }
                if (callers.size() == MAX_CALLERS) break;
            }
            return ScanOutcome.ready(binding, List.copyOf(callers));
        }
    }

    private static final class DexSession implements AutoCloseable {
        private final List<DexKitBridge> bridges = new ArrayList<>();

        DexKitBridge open(DexFile file) throws IOException {
            DexKitBridge dex = DexKitBridge.create(file.path());
            bridges.add(dex);
            dex.setThreadNum(DEXKIT_THREADS);
            if (dex.getDexNum() != file.count()) throw new IOException("Incomplete DEX scan: " + file.path());
            return dex;
        }

        @Override public void close() throws IOException {
            IOException failure = null;
            for (DexKitBridge bridge : bridges) {
                try {
                    bridge.close();
                } catch (RuntimeException | LinkageError error) {
                    if (failure == null) failure = new IOException("DexKit close failed", error);
                }
            }
            if (failure != null) throw failure;
        }
    }

    /** 既存の直接呼び出し互換用（テスト・補助用途）。 */
    static SinkBinding resolve(ClassLoader host, String[] apkPaths) throws ReflectiveOperationException {
        ScanOutcome outcome = scanAllApks(host, apkPaths);
        if (outcome.type() == OutcomeType.READY && outcome.binding() != null) {
            return outcome.binding();
        }
        if (outcome.error() instanceof ReflectiveOperationException refError) {
            throw refError;
        }
        if (outcome.error() instanceof RuntimeException runtimeError) {
            throw runtimeError;
        }
        if (outcome.error() instanceof Error err) {
            throw err;
        }
        throw new NoSuchMethodException("Apple Music audio sink unavailable");
    }
}
