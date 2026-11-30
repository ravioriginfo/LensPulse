package com.ravi.lenspulse.plugin;

public class Fixture {
    private int value;

    public int getValue() { return value; }

    public void setValue(int v) { value = v; }

    public long start() {
        load();
        long r = compute(3);
        setValue(1);
        return r + getValue();
    }

    void load() { value = 41; }

    long compute(int n) { return n * 2L; }

    public void boom() { throw new IllegalStateException("x"); }
}
