package io.github.bilipure.fakehost;

/** A host class whose methods the generic method hooks can target. */
public class Greeter {
    /** How many times a real method body ran. */
    public int ran;

    public String greet(String name, int times) {
        ran++;
        return name + times;
    }

    public void ping() {
        ran++;
    }
}
