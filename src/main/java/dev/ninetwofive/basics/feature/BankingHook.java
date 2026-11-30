package dev.ninetwofive.basics.feature;

import dev.ninetwofive.banking.api.Banking;
import dev.ninetwofive.banking.api.Economy;
import java.math.BigDecimal;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/** Isolates the NineTwoFiveBanking API so the plugin loads without it. Only touched after an isPluginEnabled check. */
final class BankingHook {

    private BankingHook() {
    }

    /** Deposits and returns the formatted amount, or null if the economy is missing or refused. */
    static @Nullable String deposit(@NotNull UUID player, @NotNull BigDecimal amount) {
        Economy economy = Banking.economyOrNull();
        if (economy == null || !economy.deposit(player, amount).isSuccess()) {
            return null;
        }
        return economy.format(amount);
    }
}
