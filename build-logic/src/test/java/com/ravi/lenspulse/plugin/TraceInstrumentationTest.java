package com.ravi.lenspulse.plugin;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.ravi.lenspulse.trace.PulseTrace;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.List;
import org.junit.Before;
import org.junit.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;

public class TraceInstrumentationTest {
    @Before
    public void reset() { PulseTrace.CALLS.clear(); }

    private Class<?> instrumented() throws Exception {
        String res = "/" + Fixture.class.getName().replace('.', '/') + ".class";
        byte[] original;
        try (InputStream in = Fixture.class.getResourceAsStream(res)) { original = in.readAllBytes(); }
        ClassWriter writer = new ClassWriter(0); // mimic COPY_FRAMES: nothing recomputed
        new ClassReader(original).accept(new TraceClassVisitor(writer, true), 0);
        byte[] out = writer.toByteArray();
        ClassLoader loader = new ClassLoader(getClass().getClassLoader()) {
            @Override
            protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                if (name.equals(Fixture.class.getName())) {
                    Class<?> c = findLoadedClass(name);
                    return c != null ? c : defineClass(name, out, 0, out.length);
                }
                return super.loadClass(name, resolve);
            }
        };
        return loader.loadClass(Fixture.class.getName());
    }

    @Test
    public void recordsNestedCallsInOrderAndSkipsAccessors() throws Exception {
        Class<?> c = instrumented();
        Object o = c.getDeclaredConstructor().newInstance();
        Method start = c.getMethod("start");
        assertEquals(7L, start.invoke(o));
        assertEquals(List.of(">Fixture.start", ">Fixture.load", "<Fixture.load",
                ">Fixture.compute", "<Fixture.compute", "<Fixture.start"), PulseTrace.CALLS);
    }

    @Test
    public void exitRecordedOnThrow() throws Exception {
        Class<?> c = instrumented();
        Object o = c.getDeclaredConstructor().newInstance();
        try {
            c.getMethod("boom").invoke(o);
        } catch (InvocationTargetException expected) {
            // expected
        }
        assertEquals(List.of(">Fixture.boom", "<Fixture.boom"), PulseTrace.CALLS);
    }

    @Test
    public void rules() {
        assertFalse(TraceRules.isTraceable(Opcodes.ACC_PUBLIC, "getName", "()Ljava/lang/String;"));
        assertFalse(TraceRules.isTraceable(Opcodes.ACC_PUBLIC, "setName", "(Ljava/lang/String;)V"));
        assertTrue(TraceRules.isTraceable(Opcodes.ACC_PUBLIC, "getUsers", "(I)Ljava/util/List;"));
        assertFalse(TraceRules.isTraceable(Opcodes.ACC_PUBLIC, "onDraw", "(Landroid/graphics/Canvas;)V"));
        assertFalse(TraceRules.isTraceable(Opcodes.ACC_SYNTHETIC, "access$000", "()V"));
        assertTrue(TraceRules.isTraceable(Opcodes.ACC_SYNTHETIC | Opcodes.ACC_PRIVATE, "lambda$onCreate$0", "(Landroid/view/View;)V"));
        assertTrue(TraceRules.isTraceable(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC, "onCreate$lambda$0", "(Lcom/x/A;Landroid/view/View;)V"));
        assertTrue(TraceRules.inPackages("com.app.ui.Main", List.of("com.app"), List.of()));
        assertFalse(TraceRules.inPackages("com.application.Main", List.of("com.app"), List.of()));
        assertFalse(TraceRules.inPackages("com.app.gen.X", List.of("com.app"), List.of("com.app.gen")));
        assertTrue(TraceRules.isGeneratedClass("com.app.R$id"));
        assertTrue(TraceRules.isGeneratedClass("com.app.databinding.ActivityMainBinding"));
        assertEquals("MainActivity$onCreate$1", TraceRules.simpleOwner("com/app/MainActivity$onCreate$1"));
    }
}
