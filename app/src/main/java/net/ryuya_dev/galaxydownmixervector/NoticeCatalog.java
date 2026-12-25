package net.ryuya_dev.galaxydownmixervector;

import java.util.List;
import java.util.Locale;

final class NoticeCatalog {
    static final String NOTICES = "THIRD_PARTY_NOTICES.txt";
    private static final String APACHE = "licenses/Apache-2.0.txt";
    private static final String LGPL = "licenses/DexKit-Core-LGPL-3.0.txt";
    private static final String GPL = "licenses/GPL-3.0.txt";

    record Entry(String id, String title, String version, String license, String asset, String notice) {
        boolean matches(String query) {
            String needle = query.trim().toLowerCase(Locale.ROOT);
            return List.of(title, id, version, license).stream()
                    .anyMatch(value -> value.toLowerCase(Locale.ROOT).contains(needle));
        }
    }

    private NoticeCatalog() {}

    // 見出しが変更された場合や段落が追加された場合にも、原文全体を閲覧できるようにする。
    private static String paragraph(String text, String heading) {
        for (String part : text.split("\\r?\\n\\s*\\r?\\n")) {
            if (part.startsWith(heading)) return part;
        }
        return text;
    }

    static List<Entry> parse(String original, String app, String version, String noticesTitle) {
        String dex = paragraph(original, "DexKit ");
        String xposed = paragraph(original, "libxposed ");
        String components = paragraph(original, "Material Components ");
        return List.of(
                new Entry("project", app, version, "Apache-2.0", APACHE, original),
                new Entry("reference", "Galaxy-Downmixer · nanbeimerco", "", "Notice", "",
                        paragraph(original, "Reference project:")),
                new Entry("org.luckypray:dexkit", "DexKit Android", "2.3.1", "Apache-2.0", APACHE, dex),
                new Entry("dexkit-core", "DexKit Core", "2.3.1", "LGPL-3.0", LGPL, dex),
                new Entry("dexkit-gpl", "DexKit Core · GNU GPL", "2.3.1", "GPL-3.0", GPL, dex),
                new Entry("dev.ryuya.xposedkit:xposed-runtime-kit", "xposed-runtime-kit", "0.2.2", "MIT",
                        "licenses/xposed-runtime-kit-MIT.txt", paragraph(original, "xposed-runtime-kit ")),
                new Entry("io.github.libxposed:api", "libxposed API", "102.0.0", "Apache-2.0", APACHE, xposed),
                new Entry("io.github.libxposed:service", "libxposed Service", "102.0.0", "Apache-2.0", APACHE, xposed),
                new Entry("com.google.android.material:material", "Material Components", "", "Apache-2.0", APACHE, components),
                new Entry("androidx", "AndroidX", "", "Apache-2.0", APACHE, components),
                new Entry("org.jetbrains.kotlin", "Kotlin", "", "Apache-2.0", APACHE, components),
                new Entry("notices", noticesTitle, "", "Notice", NOTICES, ""));
    }
}
