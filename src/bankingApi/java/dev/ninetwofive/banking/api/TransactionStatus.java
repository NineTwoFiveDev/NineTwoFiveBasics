package dev.ninetwofive.banking.api;

/** How a transaction ended. */
public enum TransactionStatus {
    /** The money moved. */
    SUCCESS,
    /** The payer cannot afford the amount. Nothing changed. */
    INSUFFICIENT_FUNDS,
    /** The receiver would go over the maximum balance. Nothing changed. */
    BALANCE_LIMIT,
    /** The amount was negative, zero after rounding, or otherwise unusable. Nothing changed. */
    INVALID_AMOUNT,
    /** A transfer named the same player as payer and receiver. Nothing changed. */
    SAME_ACCOUNT,
    /** The economy is shutting down or failed. Nothing changed. */
    UNAVAILABLE
}
