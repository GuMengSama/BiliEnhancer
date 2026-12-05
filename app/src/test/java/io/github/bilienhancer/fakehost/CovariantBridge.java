package io.github.bilienhancer.fakehost;

interface ObjectGetter {
    Object get();
}

public class CovariantBridge implements ObjectGetter {
    @Override
    public String get() {
        return "narrow";
    }
}
