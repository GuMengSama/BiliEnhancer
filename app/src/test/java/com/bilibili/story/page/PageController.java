package com.bilibili.story.page;

import io.github.bilienhancer.core.RewardAdTest.ItemId;
import java.util.ArrayList;
import java.util.List;
import kotlin.Unit;
import kotlin.coroutines.Continuation;
import kotlin.coroutines.intrinsics.IntrinsicsKt;
import kotlin.coroutines.jvm.internal.ContinuationImpl;

/** The page as R8 leaves it where it narrows the continuation. In Java, as Kotlin hides ContinuationImpl. */
public final class PageController {
    public final long a;
    public final long b;
    public final List<ItemId> moved = new ArrayList<>();
    public final List<Long> started = new ArrayList<>();
    private final List<Continuation<Object>> waiting = new ArrayList<>();
    private boolean locked;

    public PageController(long other, long current, boolean locked) {
        a = other;
        b = current;
        this.locked = locked;
    }

    public void unlock() {
        locked = false;
        for (Continuation<Object> waiter : waiting) waiter.resumeWith(Unit.INSTANCE);
    }

    public Object c(long generation, ItemId item, ContinuationImpl caller, boolean removes) {
        requestAdjacentIfCurrent$1 state;
        if (caller instanceof requestAdjacentIfCurrent$1 && (((requestAdjacentIfCurrent$1) caller).label & Integer.MIN_VALUE) != 0) {
            state = (requestAdjacentIfCurrent$1) caller;
            state.label -= Integer.MIN_VALUE;
        } else {
            state = new requestAdjacentIfCurrent$1(this, caller);
        }
        if (state.label == 0) {
            started.add(generation);
            state.generation = generation;
            state.item = item;
            state.removes = removes;
            state.label = 1;
            if (locked) {
                waiting.add(state);
                return IntrinsicsKt.getCOROUTINE_SUSPENDED();
            }
        }
        boolean moves = state.generation == b && !state.removes;
        if (moves) moved.add(state.item);
        return moves;
    }

    static final class requestAdjacentIfCurrent$1 extends ContinuationImpl {
        long generation;
        ItemId item;
        boolean removes;
        int label;
        final PageController page;

        public requestAdjacentIfCurrent$1(PageController page, Continuation<Object> caller) {
            super(caller);
            this.page = page;
        }

        @Override
        public Object invokeSuspend(Object result) {
            label |= Integer.MIN_VALUE;
            return page.c(0L, null, this, false);
        }
    }
}
