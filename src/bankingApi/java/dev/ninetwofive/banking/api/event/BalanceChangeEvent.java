package dev.ninetwofive.banking.api.event;

import dev.ninetwofive.banking.api.TransactionType;
import java.math.BigDecimal;
import java.util.UUID;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Called after a balance changed. It cannot be cancelled: the change is already made.
 *
 * <p>It is called on the thread that made the change, so it is asynchronous ({@link #isAsynchronous()}) when the
 * change came from an async task. A transfer calls it twice, once for each player.</p>
 */
public final class BalanceChangeEvent extends Event {

    private static final HandlerList HANDLERS = new HandlerList();

    private final UUID playerId;
    private final BigDecimal oldBalance;
    private final BigDecimal newBalance;
    private final TransactionType type;
    private final UUID counterparty;

    /**
     * Creates the event.
     *
     * @param async        whether it is called off the main thread
     * @param playerId     the player whose balance changed
     * @param oldBalance   the balance before
     * @param newBalance   the balance after
     * @param type         what changed it
     * @param counterparty the other player in a transfer, or {@code null}
     */
    public BalanceChangeEvent(boolean async, @NotNull UUID playerId, @NotNull BigDecimal oldBalance,
            @NotNull BigDecimal newBalance, @NotNull TransactionType type, @Nullable UUID counterparty) {
        super(async);
        this.playerId = playerId;
        this.oldBalance = oldBalance;
        this.newBalance = newBalance;
        this.type = type;
        this.counterparty = counterparty;
    }

    /** @return the player whose balance changed */
    public @NotNull UUID getPlayerId() {
        return playerId;
    }

    /** @return the balance before the change */
    public @NotNull BigDecimal getOldBalance() {
        return oldBalance;
    }

    /** @return the balance after the change */
    public @NotNull BigDecimal getNewBalance() {
        return newBalance;
    }

    /** @return the new balance minus the old one; negative when money was taken */
    public @NotNull BigDecimal getDelta() {
        return newBalance.subtract(oldBalance);
    }

    /** @return what changed the balance */
    public @NotNull TransactionType getType() {
        return type;
    }

    /** @return the other player in a transfer, or {@code null} for other operations */
    public @Nullable UUID getCounterparty() {
        return counterparty;
    }

    @Override
    public @NotNull HandlerList getHandlers() {
        return HANDLERS;
    }

    /** @return the handler list */
    public static @NotNull HandlerList getHandlerList() {
        return HANDLERS;
    }
}
