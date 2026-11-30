package com.ravi.lenspulse.plugin;

import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.Property;

/**
 * <pre>
 * lensPulse {
 *     tracePackages.add("com.myapp")          // default: the module namespace
 *     excludes.add("com.myapp.generated")
 *     variants.addAll("debug", "qa")         // default: every variant (runtime switch still gates)
 *     enabled.set(true)
 * }
 * </pre>
 */
public abstract class LensPulseExtension {
    public abstract ListProperty<String> getTracePackages();

    public abstract ListProperty<String> getExcludes();

    public abstract ListProperty<String> getVariants();

    public abstract Property<Boolean> getEnabled();
}
