# LensPulse public API + runtime entry points called by instrumented bytecode.
-keep class com.ravi.lenspulse.LensPulse { *; }
-keep class com.ravi.lenspulse.LensPulseConfig { *; }
-keep class com.ravi.lenspulse.LensPulseConfig$Builder { *; }
-keep class com.ravi.lenspulse.LensPulseAvailability { *; }
-keep class com.ravi.lenspulse.LensTrace { *; }
-keep class com.ravi.lenspulse.trace.PulseTrace { public static *; }
-keep class com.ravi.lenspulse.ui.LensPulseActivity
