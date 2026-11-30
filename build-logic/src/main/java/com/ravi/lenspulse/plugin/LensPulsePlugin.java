package com.ravi.lenspulse.plugin;

import com.android.build.api.instrumentation.FramesComputationMode;
import com.android.build.api.instrumentation.InstrumentationScope;
import com.android.build.api.variant.AndroidComponentsExtension;
import com.android.build.api.variant.SourceDirectories;
import com.android.build.api.variant.Variant;
import org.gradle.api.artifacts.DependencySubstitutions;
import org.gradle.api.artifacts.component.ComponentSelector;
import org.gradle.api.artifacts.component.ModuleComponentSelector;
import org.gradle.api.artifacts.component.ProjectComponentSelector;
import org.gradle.api.provider.Provider;
import org.gradle.api.tasks.TaskProvider;
import java.util.List;
import kotlin.Unit;
import org.gradle.api.Action;
import org.gradle.api.Plugin;
import org.gradle.api.Project;

/** Injects PulseTrace.enter/exit into the module's own methods so LensPulse can show the code flow. */
public class LensPulsePlugin implements Plugin<Project> {
    @Override
    public void apply(Project project) {
        LensPulseExtension ext = project.getExtensions().create("lensPulse", LensPulseExtension.class);
        ext.getEnabled().convention(true);
        // The app's own `const val ENABLE_CODE_LENSPULSE`: false -> no tracing, no code index, and
        // (in apps) the no-op libraries instead of the real ones.
        Provider<Boolean> appSwitch = appSwitch(project);
        project.getPlugins().withId("com.android.application", p -> {
            configure(project, ext, appSwitch);
            swapToNoopWhenOff(project, appSwitch);
        });
        project.getPlugins().withId("com.android.library", p -> configure(project, ext, appSwitch));
    }

    private static Provider<Boolean> appSwitch(Project project) {
        return project.getProviders().of(AppSwitchValueSource.class, spec -> {
            spec.getParameters().getModuleDir().set(project.getLayout().getProjectDirectory());
            spec.getParameters().getRootDir().set(project.getRootDir());
        });
    }

    /**
     * Switch off -> the app resolves lenspulse-noop / lenspulse-okhttp-noop instead of the real
     * libraries (same API, empty bodies), so the real library never reaches the APK. Works for
     * Maven coordinates and for project dependencies (:lenspulse -> :lenspulse-noop).
     */
    private static void swapToNoopWhenOff(Project project, Provider<Boolean> appSwitch) {
        project.getConfigurations().configureEach(c -> {
            DependencySubstitutions subs = c.getResolutionStrategy().getDependencySubstitution();
            subs.all(d -> {
                if (!Boolean.FALSE.equals(appSwitch.getOrNull())) return;
                ComponentSelector r = d.getRequested();
                if (r instanceof ModuleComponentSelector) {
                    ModuleComponentSelector m = (ModuleComponentSelector) r;
                    String noop = TraceRules.noopArtifact(m.getGroup(), m.getModule());
                    if (noop != null) {
                        d.useTarget(m.getGroup() + ":" + noop + ":" + m.getVersion(),
                                AppSwitchScanner.NAME + " is false");
                    }
                } else if (r instanceof ProjectComponentSelector) {
                    String path = ((ProjectComponentSelector) r).getProjectPath();
                    String name = path.substring(path.lastIndexOf(':') + 1);
                    String noop = TraceRules.noopArtifact(TraceRules.LENSPULSE_GROUP, name);
                    if (noop == null) return;
                    String noopPath = path.substring(0, path.lastIndexOf(':') + 1) + noop;
                    if (project.findProject(noopPath) != null) {
                        d.useTarget(subs.project(noopPath), AppSwitchScanner.NAME + " is false");
                    }
                }
            });
        });
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private void configure(Project project, LensPulseExtension ext, Provider<Boolean> appSwitch) {
        AndroidComponentsExtension components = project.getExtensions().getByType(AndroidComponentsExtension.class);
        String moduleId = CodeIndexTask.moduleId(project.getPath(), project.getName());
        Action<Variant> action = variant -> {
            String name = variant.getName();
            String cap = Character.toUpperCase(name.charAt(0)) + name.substring(1);
            if (!ext.getEnabled().get()) return;
            if (Boolean.FALSE.equals(appSwitch.getOrNull())) {
                project.getLogger().info("LensPulse: " + AppSwitchScanner.NAME + " = false, skipping " + project.getPath() + ":" + name);
                return;
            }
            List<String> only = ext.getVariants().getOrElse(List.of());
            if (!only.isEmpty() && !only.contains(name)) return;
            variant.getInstrumentation().transformClassesWith(
                    TraceClassVisitorFactory.class,
                    InstrumentationScope.PROJECT,
                    (TraceParams params) -> {
                        List<String> pkgs = ext.getTracePackages().getOrElse(List.of());
                        if (pkgs.isEmpty()) {
                            params.getPackages().add(variant.getNamespace());
                        } else {
                            params.getPackages().set(pkgs);
                        }
                        params.getExcludes().set(ext.getExcludes().getOrElse(List.of()));
                        return Unit.INSTANCE;
                    });
            variant.getInstrumentation().setAsmFramesComputationMode(FramesComputationMode.COPY_FRAMES);

            // Code glimpse: index the module's own sources into an asset the on-device UI reads.
            TaskProvider<CodeIndexTask> index = project.getTasks().register(
                    "lensPulseCodeIndex" + cap,
                    CodeIndexTask.class,
                    task -> {
                        task.getModuleId().set(moduleId);
                        task.getFragmentDir().set(project.getLayout().getBuildDirectory()
                                .dir("intermediates/lenspulse/code-index-fragments/" + name));
                        task.getSources().from(variant.getSources().getJava().getStatic());
                        SourceDirectories.Flat kotlin = variant.getSources().getKotlin();
                        if (kotlin != null) task.getSources().from(kotlin.getStatic());
                    });
            SourceDirectories.Layered assets = variant.getSources().getAssets();
            if (assets != null) assets.addGeneratedSourceDirectory(index, CodeIndexTask::getOutputDir);
        };
        components.onVariants(components.selector().all(), action);
    }
}
