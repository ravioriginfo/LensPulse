package com.ravi.lenspulse.plugin;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

import org.junit.Test;

public class BuildSwitchesTest {

    @Test
    public void moduleIdsAreFileSafeAndDistinct() {
        assertEquals("app", CodeIndexTask.moduleId(":app", "app"));
        assertEquals("feature-cart", CodeIndexTask.moduleId(":feature:cart", "cart"));
        assertEquals("Root", CodeIndexTask.moduleId(":", "Root"));
    }

    @Test
    public void fragmentNamesAreFixedLength() {
        String a = CodeIndexTask.fragmentName("com/x/A.kt");
        String deep = CodeIndexTask.fragmentName("com/very/deep/" + "pkg/".repeat(60) + "B.kt");
        assertEquals(a.length(), deep.length());
        assertNotEquals(a, CodeIndexTask.fragmentName("com/x/B.kt"));
    }

    @Test
    public void onlyLensPulseLibrariesHaveNoopTwins() {
        assertEquals("lenspulse-noop", TraceRules.noopArtifact("com.ravi.lenspulse", "lenspulse"));
        assertEquals("lenspulse-okhttp-noop", TraceRules.noopArtifact("com.ravi.lenspulse", "lenspulse-okhttp"));
        org.junit.Assert.assertNull(TraceRules.noopArtifact("com.ravi.lenspulse", "lenspulse-gradle-plugin"));
        org.junit.Assert.assertNull(TraceRules.noopArtifact("com.ravi.lenspulse", "lenspulse-noop"));
        org.junit.Assert.assertNull(TraceRules.noopArtifact("com.other", "lenspulse"));
        // JitPack coordinates
        assertEquals("lenspulse-noop", TraceRules.noopArtifact("com.github.someone.LensPulse", "lenspulse"));
        org.junit.Assert.assertNull(TraceRules.noopArtifact("com.github.someone.Other", "okhttp"));
    }
}
