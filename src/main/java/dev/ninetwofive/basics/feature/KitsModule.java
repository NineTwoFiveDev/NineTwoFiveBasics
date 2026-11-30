package dev.ninetwofive.basics.feature;

import static dev.ninetwofive.basics.Messages.p;

import dev.ninetwofive.basics.BasicsPlugin;
import dev.ninetwofive.basics.command.Cmd;
import dev.ninetwofive.basics.module.Module;
import dev.ninetwofive.basics.user.User;
import dev.ninetwofive.basics.util.Durations;
import java.io.File;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Level;
import org.bukkit.Material;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.NotNull;

/**
 * Kits from kits.yml. Items are either {@code MATERIAL:amount} strings (easy to hand-write) or a base64 blob
 * written by /createkit, which keeps enchantments, names and all other item data. Cooldown -1 means once ever.
 */
public final class KitsModule implements Module {

    record Kit(String name, long cooldownSeconds, List<ItemStack> items) {
    }

    private final BasicsPlugin plugin;
    private final Map<String, Kit> kits = new LinkedHashMap<>();
    private File file;

    public KitsModule(@NotNull BasicsPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public @NotNull String id() {
        return "kits";
    }

    @Override
    public void enable() {
        file = new File(plugin.getDataFolder(), "kits.yml");
        if (!file.exists()) {
            plugin.saveResource("kits.yml", false);
        }
        load();
        plugin.commands().add(new KitCmd(), new CreateKitCmd(), new DelKitCmd());
    }

    @Override
    public void reload() {
        load();
    }

    private void load() {
        kits.clear();
        YamlConfiguration yml = YamlConfiguration.loadConfiguration(file);
        ConfigurationSection root = yml.getConfigurationSection("kits");
        if (root == null) {
            return;
        }
        for (String name : root.getKeys(false)) {
            ConfigurationSection s = root.getConfigurationSection(name);
            if (s == null) {
                continue;
            }
            List<ItemStack> items = new ArrayList<>();
            String data = s.getString("data");
            if (data != null && !data.isEmpty()) {
                try {
                    for (ItemStack item : ItemStack.deserializeItemsFromBytes(Base64.getDecoder().decode(data))) {
                        if (item != null && !item.getType().isAir()) {
                            items.add(item);
                        }
                    }
                } catch (RuntimeException e) {
                    plugin.getLogger().log(Level.WARNING, "Kit '" + name + "' has unreadable item data", e);
                }
            }
            for (String line : s.getStringList("items")) {
                ItemStack item = parseItem(line);
                if (item == null) {
                    plugin.getLogger().warning("Kit '" + name + "': unknown item '" + line + "'");
                } else {
                    items.add(item);
                }
            }
            String key = name.toLowerCase(Locale.ROOT);
            kits.put(key, new Kit(key, s.getLong("cooldown", 0), List.copyOf(items)));
        }
    }

    static ItemStack parseItem(String line) {
        String[] parts = line.trim().split("[: ]", 2);
        Material material = Material.matchMaterial(parts[0]);
        if (material == null || !material.isItem() || material.isAir()) {
            return null;
        }
        int amount = 1;
        if (parts.length > 1) {
            try {
                amount = Math.max(1, Integer.parseInt(parts[1].trim()));
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return new ItemStack(material, amount);
    }

    private boolean allowed(CommandSender sender, String kit) {
        return sender.hasPermission("basics.kits." + kit) || sender.hasPermission("basics.kits.*");
    }

    private void save(YamlConfiguration yml) {
        try {
            yml.save(file);
        } catch (IOException e) {
            plugin.getLogger().log(Level.SEVERE, "Could not save kits.yml", e);
        }
    }

    private final class KitCmd extends Cmd {
        KitCmd() {
            super(KitsModule.this.plugin, "kit", "basics.kit", "Claims a kit, or lists kits.", "kits");
        }

        @Override
        protected void run(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            if (args.length == 0) {
                List<String> names = kits.keySet().stream().filter(k -> allowed(sender, k)).toList();
                if (sender instanceof Player player && plugin.guiEnabled() && !names.isEmpty()) {
                    openGui(player, names);
                    return;
                }
                msg.send(sender, names.isEmpty() ? "kit.none" : "kit.list", p("kits", String.join(", ", names)));
                return;
            }
            String name = args[0].toLowerCase(Locale.ROOT);
            Kit kit = kits.get(name);
            if (kit == null || !allowed(sender, name)) {
                msg.send(sender, "kit.not-found", p("kit", args[0]));
                return;
            }
            Player target = selfOrOther(sender, args, 1, "basics.kit.others");
            if (target == null) {
                return;
            }
            User user = plugin.users().get(target);
            long now = System.currentTimeMillis();
            Long used = user.kitUsedAt(name);
            boolean bypass = sender.hasPermission("basics.kit.bypass-cooldown") || target != sender;
            if (!bypass && used != null) {
                if (kit.cooldownSeconds < 0) {
                    msg.send(sender, "kit.once", p("kit", name));
                    return;
                }
                long readyAt = used + kit.cooldownSeconds * 1000L;
                if (readyAt > now) {
                    msg.send(sender, "kit.cooldown", p("kit", name), p("time", Durations.format(Duration.ofMillis(readyAt - now))));
                    return;
                }
            }
            for (ItemStack item : kit.items) {
                target.getInventory().addItem(item.clone()).values()
                        .forEach(left -> target.getWorld().dropItemNaturally(target.getLocation(), left));
            }
            if (kit.cooldownSeconds != 0 && target == sender) {
                plugin.users().setKitUsed(user, name, now);
            }
            msg.send(target, "kit.received", p("kit", name));
            if (target != sender) {
                msg.send(sender, "kit.given", p("kit", name), p("name", target.getName()));
            }
        }

        @Override
        protected @NotNull Collection<String> complete(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            if (args.length == 1) {
                return filter(kits.keySet().stream().filter(k -> allowed(sender, k)), args[0]);
            }
            return args.length == 2 && sender.hasPermission("basics.kit.others") ? onlineNames(sender, args[1]) : List.of();
        }
    }

    /** Remaining cooldown in ms (0 = ready, -1 = already claimed once-only kit). */
    private long remaining(Player player, Kit kit) {
        if (player.hasPermission("basics.kit.bypass-cooldown")) {
            return 0;
        }
        Long used = plugin.users().get(player).kitUsedAt(kit.name());
        if (used == null) {
            return 0;
        }
        if (kit.cooldownSeconds() < 0) {
            return -1;
        }
        return Math.max(0, used + kit.cooldownSeconds() * 1000L - System.currentTimeMillis());
    }

    private void openGui(Player player, List<String> names) {
        var msg = plugin.messages();
        List<Kit> list = names.stream().map(kits::get).toList();
        dev.ninetwofive.basics.gui.PagedMenu.open(player, msg.get("gui.kits-title"), list,
                kit -> {
                    long left = remaining(player, kit);
                    ItemStack shown = kit.items().isEmpty() ? new ItemStack(Material.CHEST) : kit.items().get(0).clone();
                    shown.setAmount(1);
                    String status = left == 0 ? "gui.kit-ready" : left < 0 ? "gui.kit-claimed" : "gui.kit-cooldown";
                    List<net.kyori.adventure.text.Component> lore = new ArrayList<>(
                            msg.lore("gui.kit-lore", p("count", kit.items().size())));
                    lore.addAll(msg.lore(status, p("time", Durations.format(Duration.ofMillis(Math.max(0, left))))));
                    var icon = dev.ninetwofive.basics.gui.Menu.icon(shown.getType(), msg.get("gui.kit-name", p("kit", kit.name())), lore);
                    return icon;
                },
                (kit, click) -> {
                    player.closeInventory();
                    player.performCommand("kit " + kit.name());
                }, 0);
    }

    private final class CreateKitCmd extends Cmd {
        CreateKitCmd() {
            super(KitsModule.this.plugin, "createkit", "basics.createkit", "Saves your inventory as a kit.");
        }

        @Override
        protected void run(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            Player player = requirePlayer(sender);
            if (player == null) {
                return;
            }
            if (args.length < 1 || !WarpsModule.NAME.matcher(args[0]).matches()) {
                usage(sender, "<name> [cooldown e.g. 1d, or -1 for once]");
                return;
            }
            long cooldown = 0;
            if (args.length > 1) {
                if (args[1].equals("-1")) {
                    cooldown = -1;
                } else {
                    Duration d = Durations.parse(args[1]);
                    if (d == null) {
                        msg.send(sender, "error.bad-duration", p("input", args[1]));
                        return;
                    }
                    cooldown = d.toSeconds();
                }
            }
            List<ItemStack> items = new ArrayList<>();
            for (ItemStack item : player.getInventory().getContents()) {
                if (item != null && !item.getType().isAir()) {
                    items.add(item.clone());
                }
            }
            if (items.isEmpty()) {
                msg.send(sender, "kit.empty-inventory");
                return;
            }
            String name = args[0].toLowerCase(Locale.ROOT);
            YamlConfiguration yml = YamlConfiguration.loadConfiguration(file);
            yml.set("kits." + name + ".cooldown", cooldown);
            yml.set("kits." + name + ".items", null);
            yml.set("kits." + name + ".data", Base64.getEncoder().encodeToString(ItemStack.serializeItemsAsBytes(items)));
            save(yml);
            kits.put(name, new Kit(name, cooldown, List.copyOf(items)));
            msg.send(sender, "kit.created", p("kit", name), p("count", items.size()));
        }
    }

    private final class DelKitCmd extends Cmd {
        DelKitCmd() {
            super(KitsModule.this.plugin, "delkit", "basics.createkit", "Deletes a kit.");
        }

        @Override
        protected void run(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            if (args.length != 1) {
                usage(sender, "<name>");
                return;
            }
            String name = args[0].toLowerCase(Locale.ROOT);
            if (kits.remove(name) == null) {
                msg.send(sender, "kit.not-found", p("kit", args[0]));
                return;
            }
            YamlConfiguration yml = YamlConfiguration.loadConfiguration(file);
            yml.set("kits." + name, null);
            save(yml);
            msg.send(sender, "kit.deleted", p("kit", name));
        }

        @Override
        protected @NotNull Collection<String> complete(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            return args.length == 1 ? filter(kits.keySet(), args[0]) : List.of();
        }
    }
}
