package net.ryuya_dev.galaxydownmixervector;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.LinkedHashSet;
import java.io.IOException;
import java.util.zip.ZipFile;
import org.luckypray.dexkit.DexKitBridge;
import org.luckypray.dexkit.query.FindMethod;
import org.luckypray.dexkit.query.matchers.MethodMatcher;
import org.luckypray.dexkit.result.MethodData;

final class AppleDexResolver {
    private AppleDexResolver() { }

    static SinkBinding resolve(ClassLoader host, String[] apkPaths) throws ReflectiveOperationException {
        System.loadLibrary("dexkit");
        var candidates = new LinkedHashSet<Method>();
        for (String path : apkPaths) {
            if (!hasDex(path)) continue;
            try (var dex = DexKitBridge.create(path)) {
                var query = FindMethod.create().matcher(MethodMatcher.create().returnType(void.class)
                        .paramTypes(SinkBinding.CONFIGURE_PARAMETERS));
                for (MethodData candidate : dex.findMethod(query)) {
                    try {
                        Method method = candidate.getMethodInstance(host);
                        if (!Modifier.isStatic(method.getModifiers()) && SinkBinding.hasProcessorFields(method.getDeclaringClass())) {
                            candidates.add(method);
                        }
                    } catch (ReflectiveOperationException | LinkageError ignored) {
                        // Some APK entries need other optional splits; continue with the remaining candidates.
                    }
                }
            }
        }
        if (candidates.size() != 1) throw new NoSuchMethodException("Ambiguous Apple Music audio sink: " + candidates.size());
        return SinkBinding.fromCandidate(candidates.iterator().next());
    }

    private static boolean hasDex(String path) {
        try (var apk = new ZipFile(path)) { return apk.getEntry("classes.dex") != null; }
        catch (IOException ignored) { return false; }
    }
}
