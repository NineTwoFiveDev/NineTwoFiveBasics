package dev.ninetwofive.basics.gui;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A chest menu whose clicks are always cancelled and routed to per-slot handlers. Menus are built on demand and
 * thrown away on close, so nothing is kept per player between uses.
 */
public final class Menu implements InventoryHolder {

    private final Inventory inventory;
    private final Map<Integer, Consumer<ClickType>> handlers = new HashMap<>();

    public Menu(int rows, @NotNull Component title) {
        this.inventory = Bukkit.createInventory(this, Math.max(1, Math.min(6, rows)) * 9, title);
    }

    @Override
    public @NotNull Inventory getInventory() {
        return inventory;
    }

    public void set(int slot, @NotNull ItemStack item, @Nullable Consumer<ClickType> onClick) {
        inventory.setItem(slot, item);
        if (onClick == null) {
            handlers.remove(slot);
        } else {
            handlers.put(slot, onClick);
        }
    }

    void click(int slot, @NotNull ClickType type) {
        Consumer<ClickType> handler = handlers.get(slot);
        if (handler != null) {
            handler.accept(type);
        }
    }

    public void open(@NotNull Player player) {
        player.openInventory(inventory);
    }

    /** An item with a non-italic name and lore. */
    public static @NotNull ItemStack icon(@NotNull Material material, @NotNull Component name, @NotNull List<Component> lore) {
        ItemStack item = new ItemStack(material);
        item.editMeta(meta -> {
            meta.displayName(name.decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE));
            meta.lore(lore.stream().map(l -> l.decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE)).toList());
        });
        return item;
    }
}
