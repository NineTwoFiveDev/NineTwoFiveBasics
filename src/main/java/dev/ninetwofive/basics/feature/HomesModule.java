package dev.ninetwofive.basics.feature;

import static dev.ninetwofive.basics.Messages.p;

import dev.ninetwofive.basics.BasicsPlugin;
import dev.ninetwofive.basics.command.Cmd;
import dev.ninetwofive.basics.module.Module;
import dev.ninetwofive.basics.user.User;
import dev.ninetwofive.basics.util.Position;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

/**
 * /home, /sethome, /delhome, /homes. Limits come from NineTwoFivePermissions when it sets one (meta
 * {@code basics.homes} or node {@code basics.homes.<n>}), otherwise from config {@code homes.limits}: each key maps
 * to the permission {@code basics.homes.limit.<key>}, and the highest one the player has wins.
 * Admins can use {@code /home <player>:<home>} with basics.home.others, including for offline players.
 */
public final class HomesModule implements Module {

    private static final String DEFAULT = "home";
    private final BasicsPlugin plugin;

    public HomesModule(@NotNull BasicsPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public @NotNull String id() {
        return "homes";
    }

    @Override
    public void enable() {
        plugin.commands().add(new HomeCmd(), new SetHomeCmd(), new DelHomeCmd(), new HomesCmd());
    }

    /** Max homes for a player; -1 is unlimited. */
    int limit(Player player) {
        return PermissionsHook.limit(player, "basics.homes", () -> configLimit(player));
    }

    private int configLimit(Player player) {
        ConfigurationSection limits = plugin.getConfig().getConfigurationSection("homes.limits");
        if (limits == null) {
            return 1;
        }
        int best = limits.getInt("default", 1);
        for (String key : limits.getKeys(false)) {
            if (!key.equals("default") && player.hasPermission("basics.homes.limit." + key)) {
                best = Math.max(best, limits.getInt(key));
            }
        }
        return best;
    }

    private final class HomeCmd extends Cmd {
        HomeCmd() {
            super(HomesModule.this.plugin, "home", "basics.home", "Teleports to one of your homes.", "h");
        }

        @Override
        protected void run(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            Player player = requirePlayer(sender);
            if (player == null) {
                return;
            }
            if (args.length > 0 && args[0].contains(":")) {
                otherHome(player, args[0]);
                return;
            }
            Map<String, Position> homes = plugin.users().get(player).homes();
            if (homes.isEmpty()) {
                msg.send(player, "home.none");
                return;
            }
            String name;
            if (args.length > 0) {
                name = args[0].toLowerCase(Locale.ROOT);
            } else if (homes.size() == 1) {
                name = homes.keySet().iterator().next();
            } else if (homes.containsKey(DEFAULT)) {
                name = DEFAULT;
            } else {
                msg.send(player, "home.list", p("count", homes.size()), p("homes", String.join(", ", new TreeSet<>(homes.keySet()))));
                return;
            }
            go(player, homes.get(name), name);
        }

        private void otherHome(Player player, String arg) {
            if (!player.hasPermission("basics.home.others")) {
                msg.send(player, "error.no-permission");
                return;
            }
            String[] parts = arg.split(":", 2);
            String home = parts[1].isEmpty() ? DEFAULT : parts[1].toLowerCase(Locale.ROOT);
            plugin.users().findProfile(parts[0]).thenCompose(profile -> profile
                    .map(pr -> plugin.users().homesOf(pr.id()))
                    .orElseGet(() -> java.util.concurrent.CompletableFuture.completedFuture(null)))
                    .thenAccept(homes -> Bukkit.getScheduler().runTask(plugin, () -> {
                        if (homes == null) {
                            msg.send(player, "error.player-not-found", p("name", parts[0]));
                        } else if (parts[1].isEmpty() && homes.size() != 1) {
                            msg.send(player, "home.list", p("count", homes.size()),
                                    p("homes", String.join(", ", new TreeSet<>(homes.keySet()))));
                        } else {
                            String name = parts[1].isEmpty() ? homes.keySet().iterator().next() : home;
                            go(player, homes.get(name), name);
                        }
                    }));
        }

        private void go(Player player, Position pos, String name) {
            if (pos == null) {
                msg.send(player, "home.not-found", p("home", name));
                return;
            }
            Location loc = pos.toLocation();
            if (loc == null) {
                msg.send(player, "error.world-missing", p("world", pos.world()));
                return;
            }
            if (!plugin.claimAllows(player, loc)) {
                return;
            }
            plugin.teleports().teleport(player, loc, () -> msg.send(player, "home.teleported", p("home", name)));
        }

        @Override
        protected @NotNull Collection<String> complete(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            if (args.length == 1 && sender instanceof Player player) {
                return filter(plugin.users().get(player).homes().keySet(), args[0]);
            }
            return List.of();
        }
    }

    private final class SetHomeCmd extends Cmd {
        SetHomeCmd() {
            super(HomesModule.this.plugin, "sethome", "basics.sethome", "Sets a home where you stand.");
        }

        @Override
        protected void run(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            Player player = requirePlayer(sender);
            if (player == null) {
                return;
            }
            String name = args.length > 0 ? args[0].toLowerCase(Locale.ROOT) : DEFAULT;
            if (!WarpsModule.NAME.matcher(name).matches()) {
                usage(sender, "[name]");
                return;
            }
            User user = plugin.users().get(player);
            if (!plugin.claimAllows(player, player.getLocation())) {
                return;
            }
            int limit = limit(player);
            if (!user.homes().containsKey(name) && limit >= 0 && user.homes().size() >= limit) {
                msg.send(player, "home.limit", p("limit", limit));
                return;
            }
            plugin.users().setHome(user, name, Position.of(player.getLocation()));
            msg.send(player, "home.set", p("home", name));
        }
    }

    private final class DelHomeCmd extends Cmd {
        DelHomeCmd() {
            super(HomesModule.this.plugin, "delhome", "basics.delhome", "Deletes one of your homes.");
        }

        @Override
        protected void run(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            Player player = requirePlayer(sender);
            if (player == null) {
                return;
            }
            String name = args.length > 0 ? args[0] : DEFAULT;
            if (plugin.users().deleteHome(plugin.users().get(player), name)) {
                msg.send(player, "home.deleted", p("home", name.toLowerCase(Locale.ROOT)));
            } else {
                msg.send(player, "home.not-found", p("home", name));
            }
        }

        @Override
        protected @NotNull Collection<String> complete(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            if (args.length == 1 && sender instanceof Player player) {
                return filter(plugin.users().get(player).homes().keySet(), args[0]);
            }
            return List.of();
        }
    }

    private void openGui(Player player) {
        var msg = plugin.messages();
        User user = plugin.users().get(player);
        List<Map.Entry<String, Position>> entries = new java.util.ArrayList<>(user.homes().entrySet());
        entries.sort(Map.Entry.comparingByKey());
        int limit = limit(player);
        dev.ninetwofive.basics.gui.PagedMenu.open(player,
                msg.get("gui.homes-title", p("count", entries.size()), p("limit", limit < 0 ? "∞" : String.valueOf(limit))),
                entries,
                e -> dev.ninetwofive.basics.gui.Menu.icon(org.bukkit.Material.RED_BED,
                        msg.get("gui.home-name", p("home", e.getKey())),
                        msg.lore("gui.home-lore", p("world", e.getValue().world()), p("x", (int) e.getValue().x()),
                                p("y", (int) e.getValue().y()), p("z", (int) e.getValue().z()))),
                (e, click) -> {
                    if (click == org.bukkit.event.inventory.ClickType.SHIFT_RIGHT) {
                        plugin.users().deleteHome(user, e.getKey());
                        msg.send(player, "home.deleted", p("home", e.getKey()));
                        if (user.homes().isEmpty()) {
                            player.closeInventory();
                        } else {
                            openGui(player);
                        }
                        return;
                    }
                    player.closeInventory();
                    Location loc = e.getValue().toLocation();
                    if (loc == null) {
                        msg.send(player, "error.world-missing", p("world", e.getValue().world()));
                        return;
                    }
                    if (!plugin.claimAllows(player, loc)) {
                        return;
                    }
                    plugin.teleports().teleport(player, loc, () -> msg.send(player, "home.teleported", p("home", e.getKey())));
                }, 0);
    }

    private final class HomesCmd extends Cmd {
        HomesCmd() {
            super(HomesModule.this.plugin, "homes", "basics.home", "Lists your homes.");
        }

        @Override
        protected void run(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            Player player = requirePlayer(sender);
            if (player == null) {
                return;
            }
            Map<String, Position> homes = plugin.users().get(player).homes();
            int limit = limit(player);
            if (plugin.guiEnabled() && !homes.isEmpty() && !(args.length > 0 && args[0].equalsIgnoreCase("text"))) {
                openGui(player);
                return;
            }
            if (homes.isEmpty()) {
                msg.send(player, "home.none");
            } else {
                msg.send(player, "home.list", p("count", homes.size()) , p("homes", String.join(", ", new TreeSet<>(homes.keySet()))));
            }
            msg.send(player, "home.limit-info", p("count", homes.size()), p("limit", limit < 0 ? "∞" : String.valueOf(limit)));
        }
    }
}
