package dev.ninetwofive.basics.feature;

import static dev.ninetwofive.basics.Messages.p;

import dev.ninetwofive.basics.BasicsPlugin;
import dev.ninetwofive.basics.command.Cmd;
import dev.ninetwofive.basics.module.Module;
import dev.ninetwofive.basics.util.Position;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.bukkit.Location;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

/** /warp, /warps, /setwarp, /delwarp. Optional per-warp permission basics.warps.&lt;name&gt;. */
public final class WarpsModule implements Module {

    private static final String KIND = "warp";
    static final java.util.regex.Pattern NAME = java.util.regex.Pattern.compile("[a-zA-Z0-9_-]{1,32}");
    private final BasicsPlugin plugin;

    public WarpsModule(@NotNull BasicsPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public @NotNull String id() {
        return "warps";
    }

    @Override
    public void enable() {
        plugin.commands().add(new WarpCmd(), new WarpsCmd(), new SetWarpCmd(), new DelWarpCmd());
    }

    private boolean allowed(CommandSender sender, String warp) {
        return !plugin.getConfig().getBoolean("warps.per-warp-permissions", false)
                || sender.hasPermission("basics.warps." + warp.toLowerCase(Locale.ROOT))
                || sender.hasPermission("basics.warps.*");
    }

    private List<String> usable(CommandSender sender, String prefix) {
        Set<String> names = plugin.locations().names(KIND);
        return prefixed(names.stream().filter(n -> allowed(sender, n)).toList(), prefix);
    }

    private static List<String> prefixed(Collection<String> names, String prefix) {
        String lower = prefix.toLowerCase(Locale.ROOT);
        return names.stream().filter(n -> n.startsWith(lower)).sorted().toList();
    }

    private final class WarpCmd extends Cmd {
        WarpCmd() {
            super(WarpsModule.this.plugin, "warp", "basics.warp", "Teleports to a warp.");
        }

        @Override
        protected void run(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            if (args.length == 0) {
                listWarps(sender);
                return;
            }
            Player target = selfOrOther(sender, args, 1, "basics.warp.others");
            if (target == null) {
                return;
            }
            String name = args[0].toLowerCase(Locale.ROOT);
            Position pos = plugin.locations().get(KIND, name);
            if (pos == null || !allowed(sender, name)) {
                msg.send(sender, "warp.not-found", p("warp", args[0]));
                return;
            }
            Location loc = pos.toLocation();
            if (loc == null) {
                msg.send(sender, "error.world-missing", p("world", pos.world()));
                return;
            }
            Runnable done = () -> msg.send(target, "warp.teleported", p("warp", name));
            if (target == sender) {
                plugin.teleports().teleport(target, loc, done);
            } else {
                plugin.teleports().now(target, loc, done);
            }
        }

        @Override
        protected @NotNull Collection<String> complete(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            if (args.length == 1) {
                return usable(sender, args[0]);
            }
            return args.length == 2 && sender.hasPermission("basics.warp.others") ? onlineNames(sender, args[1]) : List.of();
        }
    }

    private void listWarps(CommandSender sender) {
        List<String> names = usable(sender, "");
        if (sender instanceof Player player && plugin.guiEnabled() && !names.isEmpty()) {
            openGui(player, names);
            return;
        }
        if (names.isEmpty()) {
            plugin.messages().send(sender, "warp.none");
        } else {
            plugin.messages().send(sender, "warp.list", p("count", names.size()), p("warps", String.join(", ", names)));
        }
    }

    private void openGui(Player player, List<String> names) {
        var msg = plugin.messages();
        var icons = plugin.getConfig().getConfigurationSection("warps.icons");
        dev.ninetwofive.basics.gui.PagedMenu.open(player, msg.get("gui.warps-title", p("count", names.size())), names,
                name -> {
                    org.bukkit.Material icon = icons == null ? null : org.bukkit.Material.matchMaterial(icons.getString(name, ""));
                    Position pos = plugin.locations().get(KIND, name);
                    return dev.ninetwofive.basics.gui.Menu.icon(icon == null || !icon.isItem() ? org.bukkit.Material.ENDER_PEARL : icon,
                            msg.get("gui.warp-name", p("warp", name)),
                            msg.lore("gui.warp-lore", p("world", pos == null ? "?" : pos.world())));
                },
                (name, click) -> {
                    player.closeInventory();
                    player.performCommand("warp " + name);
                }, 0);
    }

    private final class WarpsCmd extends Cmd {
        WarpsCmd() {
            super(WarpsModule.this.plugin, "warps", "basics.warp", "Lists warps.");
        }

        @Override
        protected void run(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            listWarps(sender);
        }
    }

    private final class SetWarpCmd extends Cmd {
        SetWarpCmd() {
            super(WarpsModule.this.plugin, "setwarp", "basics.setwarp", "Creates or moves a warp.");
        }

        @Override
        protected void run(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            Player player = requirePlayer(sender);
            if (player == null) {
                return;
            }
            if (args.length != 1 || !NAME.matcher(args[0]).matches()) {
                usage(sender, "<name>");
                return;
            }
            plugin.locations().set(KIND, args[0], Position.of(player.getLocation()));
            msg.send(sender, "warp.set", p("warp", args[0].toLowerCase(Locale.ROOT)));
        }
    }

    private final class DelWarpCmd extends Cmd {
        DelWarpCmd() {
            super(WarpsModule.this.plugin, "delwarp", "basics.delwarp", "Deletes a warp.");
        }

        @Override
        protected void run(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            if (args.length != 1) {
                usage(sender, "<name>");
                return;
            }
            if (plugin.locations().delete(KIND, args[0])) {
                msg.send(sender, "warp.deleted", p("warp", args[0].toLowerCase(Locale.ROOT)));
            } else {
                msg.send(sender, "warp.not-found", p("warp", args[0]));
            }
        }

        @Override
        protected @NotNull Collection<String> complete(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            return args.length == 1 ? filter(plugin.locations().names(KIND), args[0]) : List.of();
        }
    }
}
