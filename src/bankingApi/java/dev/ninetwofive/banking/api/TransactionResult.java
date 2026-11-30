package dev.ninetwofive.banking.api;

import java.math.BigDecimal;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * The outcome of a money operation.
 *
 * @param status  how it ended
 * @param amount  the amount after rounding to the currency's decimal places
 * @param balance the player's balance afterwards (for a transfer, the payer's); unchanged if it failed
 */
public record TransactionResult(@NotNull TransactionStatus status, @NotNull BigDecimal amount,
        @NotNull BigDecimal balance) {

    /**
     * Validates the fields.
     *
     * @param status  the status
     * @param amount  the amount
     * @param balance the balance
     */
    public TransactionResult {
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(amount, "amount");
        Objects.requireNonNull(balance, "balance");
    }

    /**
     * Returns whether the money moved.
     *
     * @return {@code true} on {@link TransactionStatus#SUCCESS}
     */
    public boolean isSuccess() {
        return status == TransactionStatus.SUCCESS;
    }
}
