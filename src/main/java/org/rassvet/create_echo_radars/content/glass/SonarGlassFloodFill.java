package org.rassvet.create_echo_radars.content.glass;

import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import it.unimi.dsi.fastutil.longs.LongSets;

import java.util.function.LongFunction;
import java.util.function.LongPredicate;

final class SonarGlassFloodFill {
    private SonarGlassFloodFill() {}

    static Result find(long start, LongPredicate included, LongFunction<long[]> neighbors, int limit) {
        if (!included.test(start)) return new Result(LongSets.EMPTY_SET, false);
        LongArrayFIFOQueue queue = new LongArrayFIFOQueue();
        LongLinkedOpenHashSet found = new LongLinkedOpenHashSet();
        // Adjacent panes can share the same missing block or unloaded neighbour.
        LongOpenHashSet checked = new LongOpenHashSet();
        checked.add(start);
        queue.enqueue(start);
        found.add(start);
        while (!queue.isEmpty()) {
            long current = queue.dequeueLong();
            for (long next : neighbors.apply(current)) {
                if (!checked.add(next) || !included.test(next)) continue;
                // An exactly full window is valid unless another glass block is reachable.
                if (found.size() == limit) return new Result(LongSets.unmodifiable(found), true);
                found.add(next);
                queue.enqueue(next);
            }
        }
        return new Result(LongSets.unmodifiable(found), false);
    }

    record Result(LongSet nodes, boolean overflow) {}
}
