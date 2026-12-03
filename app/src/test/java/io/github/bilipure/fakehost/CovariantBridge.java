package io.github.bilipure.fakehost;

interface ObjectGetter {
    Object get();
}

public class CovariantBridge implements ObjectGetter {
    @Override
    public String get() {
        return "narrow";
    }
}
