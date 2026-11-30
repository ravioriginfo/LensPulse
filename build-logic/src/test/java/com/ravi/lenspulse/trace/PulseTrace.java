package com.ravi.lenspulse.trace;

import java.util.ArrayList;
import java.util.List;

/** Test double for the runtime class that instrumented bytecode calls. */
public final class PulseTrace {
    public static final List<String> CALLS = new ArrayList<>();

    public static void enter(String owner, String method) { CALLS.add(">" + owner + "." + method); }

    public static void exit(String owner, String method) { CALLS.add("<" + owner + "." + method); }
}
