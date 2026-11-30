package dev.ninetwofive.basics.perf;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class TimingsTest {

    @Test
    void timedTasksAccumulatePerModule() {
        Timings t = new Timings();
        Runnable work = t.timed("afk", () -> {
            long until = System.nanoTime() + 1_000_000;
            while (System.nanoTime() < until) {
                Thread.onSpinWait();
            }
        });
        work.run();
        work.run();
        t.timed("homes", () -> { }).run();
        var rows = t.snapshot();
        assertEquals("afk", rows.get(0).name());
        assertEquals(2, rows.get(0).calls());
        assertTrue(rows.get(0).totalMs() >= 2.0);
        t.reset();
        assertTrue(t.snapshot().isEmpty());
    }
}
