package com.ravi.lenspulse.plugin;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import org.gradle.api.DefaultTask;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.FileType;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.CacheableTask;
import org.gradle.api.tasks.IgnoreEmptyDirectories;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputFiles;
import org.gradle.api.tasks.OutputDirectory;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.SkipWhenEmpty;
import org.gradle.api.tasks.TaskAction;
import org.gradle.work.ChangeType;
import org.gradle.work.FileChange;
import org.gradle.work.InputChanges;

/**
 * Packs a code glimpse of every function in this module into
 * {@code assets/lenspulse/code-index/<moduleId>.txt}.
 *
 * <p>Incremental: each source file's excerpts are kept as a fragment in {@link #getFragmentDir()},
 * and only added / changed / removed files are re-indexed. The asset is then re-assembled from the
 * fragments, which is a plain concatenation. One asset per module, so every module that applies the
 * plugin keeps its snippets after asset merging.
 */
@CacheableTask
public abstract class CodeIndexTask extends DefaultTask {

    public static final String ASSET_DIR = "lenspulse/code-index";

    @InputFiles
    @SkipWhenEmpty // also makes the input incremental (getFileChanges)
    @IgnoreEmptyDirectories
    @PathSensitive(PathSensitivity.RELATIVE)
    public abstract ConfigurableFileCollection getSources();

    /** File name of this module's index, e.g. "app" or "feature-cart". */
    @Input
    public abstract Property<String> getModuleId();

    /** Per-source-file excerpts, reused between builds. */
    @OutputDirectory
    public abstract DirectoryProperty getFragmentDir();

    @OutputDirectory
    public abstract DirectoryProperty getOutputDir();

    @TaskAction
    public void generate(InputChanges changes) throws IOException {
        File frags = getFragmentDir().get().getAsFile();
        if (!changes.isIncremental()) clear(frags);
        if (!frags.isDirectory() && !frags.mkdirs()) throw new IOException("cannot create " + frags);

        for (FileChange c : changes.getFileChanges(getSources())) {
            if (c.getFileType() == FileType.DIRECTORY) continue;
            String path = c.getNormalizedPath();
            if (!path.endsWith(".kt") && !path.endsWith(".java")) continue;
            File frag = new File(frags, fragmentName(path));
            if (c.getChangeType() == ChangeType.REMOVED) {
                Files.deleteIfExists(frag.toPath());
                continue;
            }
            String text = Files.readString(c.getFile().toPath(), StandardCharsets.UTF_8);
            StringBuilder sb = new StringBuilder();
            SourceIndexer.write(SourceIndexer.index(c.getFile().getName(), text), sb);
            Files.writeString(frag.toPath(), sb.toString(), StandardCharsets.UTF_8);
        }

        File[] parts = frags.listFiles(File::isFile);
        if (parts == null) parts = new File[0];
        Arrays.sort(parts); // stable order -> identical output for identical sources
        StringBuilder out = new StringBuilder();
        for (File part : parts) out.append(Files.readString(part.toPath(), StandardCharsets.UTF_8));

        File root = getOutputDir().get().getAsFile();
        clear(root); // drop stale files, e.g. a renamed module id
        File dir = new File(root, ASSET_DIR);
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("cannot create " + dir);
        Files.writeString(new File(dir, getModuleId().get() + ".txt").toPath(), out.toString(), StandardCharsets.UTF_8);
    }

    /** Fixed-length name: deep package paths would otherwise hit Windows' path length limit. */
    static String fragmentName(String normalizedPath) {
        try {
            byte[] h = MessageDigest.getInstance("SHA-1").digest(normalizedPath.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : h) sb.append(String.format("%02x", b));
            return sb.append(".idx").toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** ":feature:cart" -> "feature-cart"; the root project uses its name. */
    public static String moduleId(String projectPath, String projectName) {
        String id = projectPath.replaceAll("^:+", "").replace(':', '-');
        id = id.isEmpty() ? projectName : id;
        return id.replaceAll("[^A-Za-z0-9._-]", "_");
    }

    private static void clear(File dir) throws IOException {
        File[] kids = dir.listFiles();
        if (kids == null) return;
        for (File k : kids) {
            if (k.isDirectory()) clear(k);
            Files.deleteIfExists(k.toPath());
        }
    }
}
