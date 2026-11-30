package dev.ninetwofive.basics.perf;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;
import org.bukkit.event.Event;
import org.bukkit.event.EventException;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.NotNull;

/**
 * Per-module timing for the live performance panel. Listeners, commands and tasks registered through this class
 * add their run time to their module's bucket. Measuring costs two {@code System.nanoTime()} calls and an adder
 * increment per call.
 */
public final class Timings {

    public static final class Bucket {
        final LongAdder nanos = new LongAdder();
        final LongAdder calls = new LongAdder();
        volatile long max;

        public void add(long elapsed) {
            nanos.add(elapsed);
            calls.increment();
            if (elapsed > max) {
                max = elapsed;
            }
        }
    }

    /** A snapshot row for display. */
    public record Row(String name, long calls, double totalMs, double avgMicros, double maxMs, double msPerTick) {
    }

    private final Map<String, Bucket> buckets = new ConcurrentHashMap<>();
    private volatile long since = System.nanoTime();

    public @NotNull Bucket bucket(@NotNull String name) {
        return buckets.computeIfAbsent(name, k -> new Bucket());
    }

    public void reset() {
        buckets.clear();
        since = System.nanoTime();
    }

    public long sinceNanos() {
        return since;
    }

    /** Wraps a task so its run time lands in {@code module}'s bucket. */
    public @NotNull Runnable timed(@NotNull String module, @NotNull Runnable task) {
        return () -> {
            Bucket b = bucket(module);
            long start = System.nanoTime();
            try {
                task.run();
            } finally {
                b.add(System.nanoTime() - start);
            }
        };
    }

    /**
     * Registers every {@link EventHandler} method of {@code listener} with a timing executor, the same way
     * {@code registerEvents} would. Reflection happens once here, not per event.
     */
    public void register(@NotNull Plugin plugin, @NotNull String module, @NotNull Listener listener) {
        MethodHandles.Lookup lookup = MethodHandles.lookup();
        for (Class<?> type = listener.getClass(); type != null && type != Object.class; type = type.getSuperclass()) {
            for (Method method : type.getDeclaredMethods()) {
                EventHandler handler = method.getAnnotation(EventHandler.class);
                if (handler == null || method.getParameterCount() != 1 || !Event.class.isAssignableFrom(method.getParameterTypes()[0])) {
                    continue;
                }
                Class<? extends Event> eventType = method.getParameterTypes()[0].asSubclass(Event.class);
                MethodHandle handle;
                try {
                    method.setAccessible(true);
                    handle = lookup.unreflect(method).asType(MethodType.methodType(void.class, Object.class, Object.class));
                } catch (IllegalAccessException e) {
                    throw new IllegalStateException("Cannot access " + method, e);
                }
                Bucket bucket = bucket(module);
                plugin.getServer().getPluginManager().registerEvent(eventType, listener, handler.priority(), (l, event) -> {
                    if (!eventType.isInstance(event)) {
                        return;
                    }
                    long start = System.nanoTime();
                    try {
                        handle.invokeExact((Object) l, (Object) event);
                    } catch (Throwable t) {
                        throw new EventException(t);
                    } finally {
                        bucket.add(System.nanoTime() - start);
                    }
                }, plugin, handler.ignoreCancelled());
            }
        }
    }

    /** Rows sorted by total time, heaviest first. */
    public @NotNull List<Row> snapshot() {
        double elapsedTicks = Math.max(1, (System.nanoTime() - since) / 50_000_000.0);
        List<Row> rows = new ArrayList<>();
        buckets.forEach((name, b) -> {
            long calls = b.calls.sum();
            long nanos = b.nanos.sum();
            rows.add(new Row(name, calls, nanos / 1e6, calls == 0 ? 0 : nanos / 1e3 / calls, b.max / 1e6,
                    name.startsWith("storage") ? 0 : nanos / 1e6 / elapsedTicks));
        });
        rows.sort(Comparator.comparingDouble(Row::totalMs).reversed());
        return rows;
    }
}
