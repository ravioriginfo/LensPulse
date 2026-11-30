package com.ravi.lenspulse.plugin;

import java.util.List;
import java.util.Set;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

/** Pure decisions about what gets traced; unit tested. */
public final class TraceRules {
    private TraceRules() {}

    /** Called on every frame / layout pass: tracing them would drown the flow in noise. */
    private static final Set<String> HOT_METHODS = Set.of(
            "onDraw", "draw", "dispatchDraw", "onMeasure", "onLayout", "computeScroll",
            "onTouchEvent", "dispatchTouchEvent", "onInterceptTouchEvent",
            "toString", "hashCode", "equals", "compareTo", "onScrolled", "onAnimationUpdate");

    public static final String LENSPULSE_GROUP = "com.ravi.lenspulse";

    /**
     * "lenspulse" -> "lenspulse-noop", "lenspulse-okhttp" -> "lenspulse-okhttp-noop"; null for anything
     * else. Group: ours, or a JitPack build of it (com.github.<user>.<repo>).
     */
    public static String noopArtifact(String group, String module) {
        if (!LENSPULSE_GROUP.equals(group) && !group.startsWith("com.github.")) return null;
        if (module.equals("lenspulse") || module.equals("lenspulse-okhttp")) return module + "-noop";
        return null;
    }

    public static boolean isGeneratedClass(String dottedName) {
        String simple = dottedName.substring(dottedName.lastIndexOf('.') + 1);
        return simple.equals("R") || simple.startsWith("R$") || simple.equals("BuildConfig")
                || dottedName.contains(".databinding.") || simple.endsWith("Binding")
                || simple.endsWith("$$serializer") || simple.startsWith("Hilt_")
                || simple.endsWith("_Factory") || simple.endsWith("_Impl")
                || dottedName.startsWith("com.ravi.lenspulse.trace.");
    }

    public static boolean inPackages(String dottedName, List<String> packages, List<String> excludes) {
        for (String ex : excludes) {
            if (dottedName.equals(ex) || dottedName.startsWith(ex + ".")) return false;
        }
        for (String p : packages) {
            if (dottedName.equals(p) || dottedName.startsWith(p + ".")) return true;
        }
        return false;
    }

    public static boolean isTraceable(int access, String name, String desc) {
        if ((access & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE | Opcodes.ACC_BRIDGE)) != 0) return false;
        if (name.equals("<init>") || name.equals("<clinit>")) return false;
        boolean lambda = name.startsWith("lambda$") || name.contains("$lambda");
        if ((access & Opcodes.ACC_SYNTHETIC) != 0 && !lambda) return false;
        if (name.startsWith("access$") || name.endsWith("$default")) return false;
        if (HOT_METHODS.contains(name)) return false;
        if (name.matches("component\\d+") || name.equals("copy")) return false;
        return !isGetter(name, desc) && !isSetter(name, desc);
    }

    static boolean isGetter(String name, String desc) {
        boolean prefix = (name.startsWith("get") && name.length() > 3 && Character.isUpperCase(name.charAt(3)))
                || (name.startsWith("is") && name.length() > 2 && Character.isUpperCase(name.charAt(2)));
        return prefix && desc.startsWith("()") && !desc.endsWith(")V");
    }

    static boolean isSetter(String name, String desc) {
        if (!(name.startsWith("set") && name.length() > 3 && Character.isUpperCase(name.charAt(3)))) return false;
        return desc.endsWith(")V") && Type.getArgumentTypes(desc).length == 1;
    }

    /** "com/app/ui/MainActivity$onCreate$1" -> "MainActivity$onCreate$1". */
    public static String simpleOwner(String internalName) {
        String n = internalName.replace('/', '.');
        return n.substring(n.lastIndexOf('.') + 1);
    }
}
