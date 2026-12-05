package io.github.bilienhancer.fakehost;

public class Greeter {
    public int ran;

    public String greet(String name, int times) {
        ran++;
        return name + times;
    }

    public void ping() {
        ran++;
    }
}
