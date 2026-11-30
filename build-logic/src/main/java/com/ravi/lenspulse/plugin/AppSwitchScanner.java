package com.ravi.lenspulse.plugin;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds the app's switch in source, e.g.
 * <pre>
 * object AppSwitch { const val ENABLE_CODE_LENSPULSE = false }
 * </pre>
 * so the plugin follows the same constant that is passed to {@code LensPulse.install()}.
 */
public final class AppSwitchScanner {
    private AppSwitchScanner() {}

    public static final String NAME = "ENABLE_CODE_LENSPULSE";

    // Kotlin: const val ENABLE_CODE_LENSPULSE[: Boolean] = true   Java: boolean ENABLE_CODE_LENSPULSE = true;
    private static final Pattern DECL = Pattern.compile(
            "\\b" + NAME + "\\s*(?::\\s*Boolean\\s*)?=\\s*(true|false)\\b");

    private static final Set<String> SKIP_DIRS = Set.of("build", ".gradle", ".git", ".idea", "node_modules", ".cxx");

    /** The declared value in one file's text, or null when it isn't declared there. */
    public static Boolean parse(String source) {
        if (!source.contains(NAME)) return null; // cheap pre-check, most files stop here
        for (String line : source.split("\r?\n")) {
            String t = line.trim();
            if (t.startsWith("//") || t.startsWith("*") || t.startsWith("/*")) continue;
            Matcher m = DECL.matcher(line);
            if (m.find()) return Boolean.parseBoolean(m.group(1));
        }
        return null;
    }

    /**
     * First declaration under {@code dir} (only .kt / .java files inside a {@code src} folder, build
     * outputs skipped). Declare it once per build; null if none.
     */
    public static Boolean scan(Path dir) throws IOException {
        if (!Files.isDirectory(dir)) return null;
        final Boolean[] found = {null};
        Files.walkFileTree(dir, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path d, BasicFileAttributes attrs) {
                if (!d.equals(dir) && SKIP_DIRS.contains(String.valueOf(d.getFileName()))) {
                    return FileVisitResult.SKIP_SUBTREE;
                }
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path f, BasicFileAttributes attrs) throws IOException {
                String n = f.getFileName().toString();
                if (!(n.endsWith(".kt") || n.endsWith(".java"))) return FileVisitResult.CONTINUE;
                if (!f.toString().replace('\\', '/').contains("/src/")) return FileVisitResult.CONTINUE;
                Boolean v = parse(Files.readString(f, StandardCharsets.UTF_8));
                if (v == null) return FileVisitResult.CONTINUE;
                found[0] = v;
                return FileVisitResult.TERMINATE;
            }
        });
        return found[0];
    }
}
