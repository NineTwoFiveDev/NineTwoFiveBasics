package dev.ninetwofive.basics.gui;

import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Function;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.NotNull;

/** A list of entries spread over pages of 45 slots, with previous/next buttons on the bottom row. */
public final class PagedMenu {

    private static final int PER_PAGE = 45;

    private PagedMenu() {
    }

    public static <T> void open(@NotNull Player player, @NotNull Component title, @NotNull List<T> entries,
                                @NotNull Function<T, ItemStack> icon, @NotNull BiConsumer<T, ClickType> onClick, int page) {
        int pages = Math.max(1, (entries.size() + PER_PAGE - 1) / PER_PAGE);
        int current = Math.max(0, Math.min(page, pages - 1));
        int rows = pages > 1 ? 6 : Math.max(1, (entries.size() + 8) / 9);
        Menu menu = new Menu(rows, pages > 1 ? title.append(Component.text(" (" + (current + 1) + "/" + pages + ")")) : title);
        int from = current * PER_PAGE;
        for (int i = 0; i < PER_PAGE && from + i < entries.size(); i++) {
            T entry = entries.get(from + i);
            menu.set(i, icon.apply(entry), type -> onClick.accept(entry, type));
        }
        if (pages > 1) {
            if (current > 0) {
                menu.set(45, Menu.icon(Material.ARROW, Component.text("Previous page", NamedTextColor.YELLOW), List.of()),
                        t -> open(player, title, entries, icon, onClick, current - 1));
            }
            if (current < pages - 1) {
                menu.set(53, Menu.icon(Material.ARROW, Component.text("Next page", NamedTextColor.YELLOW), List.of()),
                        t -> open(player, title, entries, icon, onClick, current + 1));
            }
        }
        menu.open(player);
    }
}
