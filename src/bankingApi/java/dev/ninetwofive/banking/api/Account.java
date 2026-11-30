package dev.ninetwofive.banking.api;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A snapshot of an account at the moment it was read.
 *
 * @param playerId the player
 * @param name     the player's last known name, or {@code null} if never seen (for example an account created by
 *                 a payment to a player who has not joined since the plugin was installed)
 * @param balance  the balance
 */
public record Account(@NotNull UUID playerId, @Nullable String name, @NotNull BigDecimal balance) {

    /**
     * Validates the fields.
     *
     * @param playerId the player
     * @param name     the name, or {@code null}
     * @param balance  the balance
     */
    public Account {
        Objects.requireNonNull(playerId, "playerId");
        Objects.requireNonNull(balance, "balance");
    }

    /**
     * Returns the name, or the UUID as text if the name is unknown.
     *
     * @return a displayable name
     */
    public @NotNull String displayName() {
        return name != null ? name : playerId.toString();
    }
}
