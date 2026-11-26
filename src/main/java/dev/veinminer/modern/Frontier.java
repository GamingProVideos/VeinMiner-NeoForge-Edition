package dev.veinminer.modern;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;

/** Breadth-first search, expanding only from successfully mined positions. */
final class Frontier<P> {
    private final ArrayDeque<P> queue = new ArrayDeque<>();
    private final Set<P> seen = new HashSet<>();
    private final Function<P, Iterable<P>> neighbors;
    private final Predicate<P> inBounds;
    private int remaining;

    Frontier(P origin, int maxTotal, Function<P, Iterable<P>> neighbors, Predicate<P> inBounds) {
        this.neighbors = neighbors;
        this.inBounds = inBounds;
        this.remaining = Math.max(0, maxTotal - 1); // include the manually broken block
        seen.add(origin);
        expand(origin);
    }

    private void expand(P from) {
        if (remaining == 0) return;
        for (P p : neighbors.apply(from)) {
            if (inBounds.test(p) && seen.add(p)) queue.addLast(p);
        }
    }

    P next() { return remaining > 0 ? queue.pollFirst() : null; }
    void success(P p) { if (remaining > 0) { remaining--; expand(p); } }
    boolean done() { return remaining == 0 || queue.isEmpty(); }
}
