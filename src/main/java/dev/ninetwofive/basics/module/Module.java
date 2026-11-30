package dev.ninetwofive.basics.module;

import org.jetbrains.annotations.NotNull;

/**
 * A feature area that can be turned off in config.yml. A disabled module is never constructed past
 * {@link #id()}, so it registers nothing and costs nothing.
 */
public interface Module {

    /** Key under {@code modules:} in config.yml. */
    @NotNull String id();

    /** Registers listeners, commands and tasks. Called once at startup, on the main thread. */
    void enable();

    /** Re-reads this module's own files after /basics reload or an import. */
    default void reload() {
    }

    /** Releases anything {@link #enable()} acquired. */
    default void disable() {
    }
}
