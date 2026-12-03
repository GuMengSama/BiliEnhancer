package io.github.bilipure.fakehost;

import java.util.List;

public class Basket {
    public final List<String> items;
    public final int limit;

    public Basket(List<String> items, int limit) {
        this.items = items;
        this.limit = limit;
    }
}
