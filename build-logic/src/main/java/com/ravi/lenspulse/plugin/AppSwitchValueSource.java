package com.ravi.lenspulse.plugin;

import java.io.IOException;
import java.io.UncheckedIOException;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.provider.ValueSource;
import org.gradle.api.provider.ValueSourceParameters;

/**
 * Reads {@code ENABLE_CODE_LENSPULSE} from source at configuration time. A ValueSource, so the
 * configuration cache re-checks it on every build and notices when the constant is flipped.
 *
 * <p>Looks in the module first (the usual place for an app), then the whole build, so library
 * modules that apply the plugin follow the app's switch too. Null when nothing declares it.
 */
public abstract class AppSwitchValueSource implements ValueSource<Boolean, AppSwitchValueSource.Params> {

    public interface Params extends ValueSourceParameters {
        DirectoryProperty getModuleDir();

        DirectoryProperty getRootDir();
    }

    @Override
    public Boolean obtain() {
        try {
            Boolean v = AppSwitchScanner.scan(getParameters().getModuleDir().get().getAsFile().toPath());
            if (v != null) return v;
            return AppSwitchScanner.scan(getParameters().getRootDir().get().getAsFile().toPath());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
