package dev.ninetwofive.banking.api;

/** What kind of operation changed a balance. */
public enum TransactionType {
    /** {@link Economy#deposit}. */
    DEPOSIT,
    /** {@link Economy#withdraw}. */
    WITHDRAW,
    /** The paying side of {@link Economy#transfer}. */
    TRANSFER_OUT,
    /** The receiving side of {@link Economy#transfer}. */
    TRANSFER_IN,
    /** {@link Economy#setBalance}. */
    SET
}
