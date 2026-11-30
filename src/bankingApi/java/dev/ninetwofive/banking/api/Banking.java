package dev.ninetwofive.banking.api;

import org.bukkit.Bukkit;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Entry point for other plugins. Add {@code NineTwoFiveBanking} to {@code depend} (or {@code softdepend}) in
 * your plugin.yml, then call {@link #economy()} from {@code onEnable} or later.
 *
 * <p>The economy is also registered with Bukkit's services manager under {@link Economy}.</p>
 */
public final class Banking {

    private Banking() {
    }

    /**
     * Returns the economy.
     *
     * @return the economy
     * @throws IllegalStateException if NineTwoFiveBanking is not installed or not enabled
     */
    public static @NotNull Economy economy() {
        Economy economy = economyOrNull();
        if (economy == null) {
            throw new IllegalStateException("NineTwoFiveBanking is not installed or not enabled");
        }
        return economy;
    }

    /**
     * Returns the economy, or {@code null} if NineTwoFiveBanking is not installed or not enabled.
     *
     * @return the economy, or {@code null}
     */
    public static @Nullable Economy economyOrNull() {
        RegisteredServiceProvider<Economy> provider = Bukkit.getServicesManager().getRegistration(Economy.class);
        return provider == null ? null : provider.getProvider();
    }

    /**
     * Returns whether the economy is ready to use.
     *
     * @return {@code true} if {@link #economy()} will succeed
     */
    public static boolean isAvailable() {
        return economyOrNull() != null;
    }
}
