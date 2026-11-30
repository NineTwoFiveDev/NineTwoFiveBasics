package dev.ninetwofive.banking.api;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * The server's currency.
 *
 * @param nameSingular     the name for one unit, such as {@code Dollar}
 * @param namePlural       the name for several units, such as {@code Dollars}
 * @param symbol           the symbol placed before amounts, such as {@code $}; may be empty
 * @param fractionalDigits decimal places kept, 0 to 8
 */
public record Currency(@NotNull String nameSingular, @NotNull String namePlural, @NotNull String symbol,
        int fractionalDigits) {

    /**
     * Validates the fields.
     *
     * @param nameSingular     the singular name
     * @param namePlural       the plural name
     * @param symbol           the symbol
     * @param fractionalDigits the decimal places
     */
    public Currency {
        Objects.requireNonNull(nameSingular, "nameSingular");
        Objects.requireNonNull(namePlural, "namePlural");
        Objects.requireNonNull(symbol, "symbol");
        if (fractionalDigits < 0 || fractionalDigits > 8) {
            throw new IllegalArgumentException("fractionalDigits must be 0 to 8, was " + fractionalDigits);
        }
    }

    /**
     * Rounds an amount down to this currency's decimal places.
     *
     * @param amount the amount
     * @return the rounded amount
     */
    public @NotNull BigDecimal round(@NotNull BigDecimal amount) {
        return amount.setScale(fractionalDigits, RoundingMode.DOWN);
    }

    /**
     * Formats an amount with the symbol and thousands separators, such as {@code $1,250.00} or {@code -$5.00}.
     *
     * @param amount the amount
     * @return the formatted text
     */
    public @NotNull String format(@NotNull BigDecimal amount) {
        BigDecimal rounded = round(amount);
        StringBuilder pattern = new StringBuilder("#,##0");
        if (fractionalDigits > 0) {
            pattern.append('.').append("0".repeat(fractionalDigits));
        }
        DecimalFormat format = new DecimalFormat(pattern.toString(), DecimalFormatSymbols.getInstance(Locale.ROOT));
        format.setRoundingMode(RoundingMode.DOWN);
        String digits = format.format(rounded.abs());
        return (rounded.signum() < 0 ? "-" : "") + symbol + digits;
    }

    /**
     * Returns the singular or plural name to go with an amount.
     *
     * @param amount the amount
     * @return {@link #nameSingular()} for exactly one, otherwise {@link #namePlural()}
     */
    public @NotNull String name(@NotNull BigDecimal amount) {
        return amount.compareTo(BigDecimal.ONE) == 0 ? nameSingular : namePlural;
    }
}
