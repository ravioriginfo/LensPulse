package com.ravi.lenspulse.plugin;

import com.android.build.api.instrumentation.InstrumentationParameters;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.tasks.Input;

public interface TraceParams extends InstrumentationParameters {
    @Input
    ListProperty<String> getPackages();

    @Input
    ListProperty<String> getExcludes();
}
