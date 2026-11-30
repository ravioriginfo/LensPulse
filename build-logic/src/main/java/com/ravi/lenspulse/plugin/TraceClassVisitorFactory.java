package com.ravi.lenspulse.plugin;

import com.android.build.api.instrumentation.AsmClassVisitorFactory;
import com.android.build.api.instrumentation.ClassContext;
import com.android.build.api.instrumentation.ClassData;
import org.objectweb.asm.ClassVisitor;

public abstract class TraceClassVisitorFactory implements AsmClassVisitorFactory<TraceParams> {
    @Override
    public ClassVisitor createClassVisitor(ClassContext classContext, ClassVisitor next) {
        String name = classContext.getCurrentClassData().getClassName();
        TraceParams p = getParameters().get();
        boolean included = TraceRules.inPackages(name, p.getPackages().get(), p.getExcludes().get());
        return new TraceClassVisitor(next, included);
    }

    /**
     * Classes outside the traced packages are skipped here, before ASM reads them, so excluded and
     * third-party-shaped code in the module costs nothing at build time.
     */
    @Override
    public boolean isInstrumentable(ClassData classData) {
        String name = classData.getClassName();
        if (TraceRules.isGeneratedClass(name)) return false;
        TraceParams p = getParameters().get();
        return TraceRules.inPackages(name, p.getPackages().get(), p.getExcludes().get());
    }
}
