package dev.ninetwofive.banking.api;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;

/**
 * The server's economy, provided by NineTwoFiveBanking. Get it with {@link Banking#economy()}.
 *
 * <p><b>Threading.</b> Every method is thread-safe and non-blocking: balances live in memory and are written to
 * storage in the background, so it is fine to call these from the main thread, a Folia region thread or an async
 * task. Operations on one account are atomic, and {@link #transfer} is atomic across both accounts.</p>
 *
 * <p><b>Amounts.</b> Amounts are rounded down to {@link Currency#fractionalDigits()} decimal places. An amount
 * that is negative, or zero after rounding, fails with {@link TransactionStatus#INVALID_AMOUNT}.</p>
 *
 * <p><b>Accounts.</b> Every player gets an account with the starting balance when they first join. Write
 * operations ({@link #deposit}, {@link #withdraw}, {@link #transfer}, {@link #setBalance}) create a missing
 * account first, so offline players who joined before the plugin was installed can still be paid. Read
 * operations never create accounts.</p>
 */
public interface Economy {

    /**
     * Returns the currency this economy uses.
     *
     * @return the currency
     */
    @NotNull Currency currency();

    /**
     * Formats an amount for players, such as {@code $1,250.00}.
     *
     * @param amount the amount
     * @return the formatted text
     */
    default @NotNull String format(@NotNull BigDecimal amount) {
        return currency().format(amount);
    }

    /**
     * Returns whether a player has an account.
     *
     * @param playerId the player
     * @return {@code true} if an account exists
     */
    boolean hasAccount(@NotNull UUID playerId);

    /**
     * Creates an account with the starting balance, or updates the stored name if it already exists.
     *
     * @param playerId the player
     * @param name     the player's current name, used by {@link #account(String)} and the top list
     * @return {@code true} if a new account was created
     */
    boolean createAccount(@NotNull UUID playerId, @NotNull String name);

    /**
     * Returns a player's account.
     *
     * @param playerId the player
     * @return the account, or empty if there is none
     */
    @NotNull Optional<Account> account(@NotNull UUID playerId);

    /**
     * Finds an account by the player's last known name, ignoring case. Never makes a web request.
     *
     * @param name the player name
     * @return the account, or empty if no account has that name
     */
    @NotNull Optional<Account> account(@NotNull String name);

    /**
     * Returns a player's balance.
     *
     * @param playerId the player
     * @return the balance, or zero if they have no account
     */
    @NotNull BigDecimal balance(@NotNull UUID playerId);

    /**
     * Returns whether a player can afford an amount.
     *
     * @param playerId the player
     * @param amount   the amount
     * @return {@code true} if their balance is at least the amount
     */
    boolean has(@NotNull UUID playerId, @NotNull BigDecimal amount);

    /**
     * Gives money to a player.
     *
     * @param playerId the player
     * @param amount   a positive amount
     * @return the result; fails with {@link TransactionStatus#BALANCE_LIMIT} if it would exceed the maximum
     */
    @NotNull TransactionResult deposit(@NotNull UUID playerId, @NotNull BigDecimal amount);

    /**
     * Takes money from a player. Takes nothing if they cannot afford it.
     *
     * @param playerId the player
     * @param amount   a positive amount
     * @return the result; fails with {@link TransactionStatus#INSUFFICIENT_FUNDS} if they cannot afford it
     */
    @NotNull TransactionResult withdraw(@NotNull UUID playerId, @NotNull BigDecimal amount);

    /**
     * Moves money from one player to another in one atomic step: either both balances change or neither does.
     *
     * @param from   the payer
     * @param to     the receiver; must differ from {@code from}
     * @param amount a positive amount
     * @return the result, whose {@link TransactionResult#balance()} is the payer's new balance
     */
    @NotNull TransactionResult transfer(@NotNull UUID from, @NotNull UUID to, @NotNull BigDecimal amount);

    /**
     * Sets a player's balance, for admin tools.
     *
     * @param playerId the player
     * @param amount   zero or more, at most the maximum balance
     * @return the result
     */
    @NotNull TransactionResult setBalance(@NotNull UUID playerId, @NotNull BigDecimal amount);

    /**
     * Returns accounts ordered by balance, richest first, for leaderboards.
     *
     * @param offset how many of the richest accounts to skip
     * @param limit  the most accounts to return
     * @return the accounts
     */
    @NotNull List<Account> topAccounts(int offset, int limit);

    /**
     * Returns how many accounts exist.
     *
     * @return the number of accounts
     */
    int accountCount();
}
