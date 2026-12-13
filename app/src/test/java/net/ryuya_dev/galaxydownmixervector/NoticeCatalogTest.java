package net.ryuya_dev.galaxydownmixervector;

import static org.junit.Assert.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import org.junit.Test;

public class NoticeCatalogTest {
    @Test public void coversEveryBundledDocumentAndPreservesOriginal() throws Exception {
        Path assets = Path.of("src/main/assets");
        if (!Files.isDirectory(assets)) assets = Path.of("app/src/main/assets");
        String text = Files.readString(assets.resolve(NoticeCatalog.NOTICES));
        var entries = NoticeCatalog.parse(text, "App", "1", "Notices");
        Set<String> ids = new HashSet<>();
        Set<Path> files = new HashSet<>();
        for (var entry : entries) {
            assertTrue(ids.add(entry.id()));
            if (!entry.asset().isEmpty()) {
                Path file = assets.resolve(entry.asset());
                assertFalse(Files.readString(file).isBlank());
                files.add(file);
            }
            assertTrue(text.contains(entry.notice()));
        }
        try (var licenses = Files.list(assets.resolve("licenses"))) {
            licenses.forEach(file -> assertTrue(file.toString(), files.contains(file)));
        }
        assertEquals(text, entries.get(0).notice());
        assertTrue(files.contains(assets.resolve(NoticeCatalog.NOTICES)));
        assertTrue(entries.stream().anyMatch(e -> e.matches("LuckyPray:DEXKIT") && e.notice().startsWith("DexKit ")));
        assertTrue(entries.stream().anyMatch(e -> e.matches("lgpl-3.0") && e.asset().contains("LGPL")));
        assertTrue(entries.stream().anyMatch(e -> e.matches("AndroidX") && e.notice().contains("JetBrains")));
        assertTrue(entries.stream().noneMatch(e -> e.matches("missing-library")));
    }

    @Test public void handlesWindowsNewlinesAndUnrecognizedHeadings() {
        String text = "DexKit details\r\nsource\r\n\r\nFuture notice\r\n";
        var entries = NoticeCatalog.parse(text, "App", "1", "Notices");
        assertEquals("DexKit details\r\nsource", entries.stream().filter(e -> e.id().equals("dexkit-core"))
                .findFirst().orElseThrow().notice());
        assertEquals(text, entries.stream().filter(e -> e.id().equals("androidx"))
                .findFirst().orElseThrow().notice());
    }
}
