package com.ravi.lenspulse.plugin;

import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.commons.AdviceAdapter;

/** Wraps eligible methods with PulseTrace.enter(owner, name) / PulseTrace.exit(owner, name). */
public class TraceClassVisitor extends ClassVisitor {
    static final String RUNTIME = "com/ravi/lenspulse/trace/PulseTrace";
    static final String ANNOTATION = "Lcom/ravi/lenspulse/LensTrace;";

    private final boolean classIncluded;
    private String owner;
    private boolean isInterface;

    public TraceClassVisitor(ClassVisitor next, boolean classIncluded) {
        super(Opcodes.ASM9, next);
        this.classIncluded = classIncluded;
    }

    @Override
    public void visit(int version, int access, String name, String signature, String superName, String[] interfaces) {
        super.visit(version, access, name, signature, superName, interfaces);
        owner = TraceRules.simpleOwner(name);
        isInterface = (access & Opcodes.ACC_INTERFACE) != 0;
    }

    @Override
    public MethodVisitor visitMethod(int access, String name, String desc, String signature, String[] exceptions) {
        MethodVisitor mv = super.visitMethod(access, name, desc, signature, exceptions);
        if (mv == null || (access & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE)) != 0) return mv;
        if (isInterface && (access & Opcodes.ACC_STATIC) == 0 && name.equals("<clinit>")) return mv;
        if (name.equals("<init>") || name.equals("<clinit>")) return mv;
        boolean byRule = classIncluded && TraceRules.isTraceable(access, name, desc);
        return new TraceMethodVisitor(mv, access, name, desc, owner, byRule);
    }

    static final class TraceMethodVisitor extends AdviceAdapter {
        private final String owner;
        private final String method;
        private final boolean byRule;
        private boolean annotated;
        private boolean active;

        TraceMethodVisitor(MethodVisitor mv, int access, String name, String desc, String owner, boolean byRule) {
            super(Opcodes.ASM9, mv, access, name, desc);
            this.owner = owner;
            this.method = name;
            this.byRule = byRule;
        }

        @Override
        public AnnotationVisitor visitAnnotation(String descriptor, boolean visible) {
            if (ANNOTATION.equals(descriptor)) annotated = true;
            return super.visitAnnotation(descriptor, visible);
        }

        @Override
        protected void onMethodEnter() {
            active = byRule || annotated;
            if (active) call("enter");
        }

        @Override
        protected void onMethodExit(int opcode) {
            if (active) call("exit");
        }

        private void call(String fn) {
            mv.visitLdcInsn(owner);
            mv.visitLdcInsn(method);
            mv.visitMethodInsn(Opcodes.INVOKESTATIC, RUNTIME, fn, "(Ljava/lang/String;Ljava/lang/String;)V", false);
        }

        @Override
        public void visitMaxs(int maxStack, int maxLocals) {
            // Frames/maxs are copied (COPY_FRAMES); we push two refs on top of whatever is there.
            super.visitMaxs(active ? maxStack + 2 : maxStack, maxLocals);
        }
    }
}
