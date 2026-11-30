package com.ravi.lenspulse.plugin;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.Test;

public class AppSwitchScannerTest {

    @Test
    public void parsesKotlinAndJavaDeclarations() {
        assertEquals(Boolean.FALSE, AppSwitchScanner.parse("object AppSwitch {\n    const val ENABLE_CODE_LENSPULSE = false\n}"));
        assertEquals(Boolean.TRUE, AppSwitchScanner.parse("const val ENABLE_CODE_LENSPULSE: Boolean = true // on"));
        assertEquals(Boolean.TRUE, AppSwitchScanner.parse("static final boolean ENABLE_CODE_LENSPULSE = true;"));
    }

    @Test
    public void ignoresCommentsUsagesAndOtherFiles() {
        assertNull(AppSwitchScanner.parse("// const val ENABLE_CODE_LENSPULSE = false"));
        assertNull(AppSwitchScanner.parse(" *     const val ENABLE_CODE_LENSPULSE = true"));
        assertNull(AppSwitchScanner.parse("LensPulse.install(this, AppSwitch.ENABLE_CODE_LENSPULSE)"));
        assertNull(AppSwitchScanner.parse("class Unrelated"));
        // Commented-out old value, real value below.
        assertEquals(Boolean.FALSE, AppSwitchScanner.parse(
                "// const val ENABLE_CODE_LENSPULSE = true\nconst val ENABLE_CODE_LENSPULSE = false"));
    }

    @Test
    public void scansSourcesButNotBuildOutputs() throws Exception {
        Path root = Files.createTempDirectory("lp-switch");
        Path gen = root.resolve("app/build/generated/src/X.kt");
        Files.createDirectories(gen.getParent());
        Files.writeString(gen, "const val ENABLE_CODE_LENSPULSE = true");
        assertNull(AppSwitchScanner.scan(root));

        Path src = root.resolve("app/src/main/java/com/x/AppSwitch.kt");
        Files.createDirectories(src.getParent());
        Files.writeString(src, "object AppSwitch { const val ENABLE_CODE_LENSPULSE = false }");
        assertEquals(Boolean.FALSE, AppSwitchScanner.scan(root));
        assertNull(AppSwitchScanner.scan(root.resolve("missing")));
    }
}
