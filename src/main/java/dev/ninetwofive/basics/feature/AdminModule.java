package dev.ninetwofive.basics.feature;

import static dev.ninetwofive.basics.Messages.p;

import dev.ninetwofive.basics.BasicsPlugin;
import dev.ninetwofive.basics.Messages;
import dev.ninetwofive.basics.command.Cmd;
import dev.ninetwofive.basics.module.Module;
import dev.ninetwofive.basics.util.Durations;
import java.time.Duration;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.attribute.Attribute;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.MenuType;
import org.jetbrains.annotations.NotNull;

/** Everyday staff and utility commands. */
public final class AdminModule implements Module, Listener {

    private final BasicsPlugin plugin;
    private final Set<UUID> readOnlyViewers = ConcurrentHashMap.newKeySet();

    public AdminModule(@NotNull BasicsPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public @NotNull String id() {
        return "admin";
    }

    @Override
    public void enable() {
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        plugin.commands().add(
                new FlyCmd(), new GameModeCmd(), new GmShortcut("gmc", GameMode.CREATIVE), new GmShortcut("gms", GameMode.SURVIVAL),
                new GmShortcut("gma", GameMode.ADVENTURE), new GmShortcut("gmsp", GameMode.SPECTATOR),
                new SimpleSelfOther("heal", "Restores health and hunger.", t -> {
                    var max = t.getAttribute(Attribute.MAX_HEALTH);
                    t.setHealth(max == null ? 20 : max.getValue());
                    t.setFoodLevel(20);
                    t.setSaturation(20);
                    t.setFireTicks(0);
                    t.getActivePotionEffects().forEach(e -> t.removePotionEffect(e.getType()));
                }),
                new SimpleSelfOther("feed", "Fills hunger.", t -> {
                    t.setFoodLevel(20);
                    t.setSaturation(20);
                }),
                new GodCmd(), new SpeedCmd(), new TpCmd(), new TpHereCmd(), new InvseeCmd(), new EnderChestCmd(),
                new HatCmd(), new WorkbenchCmd(), new SeenCmd(), new ListCmd(), new BroadcastCmd(),
                new TextCmd("motd", "Shows the message of the day."), new TextCmd("rules", "Shows the server rules."));
    }

    // ---- listeners ----------------------------------------------------------------------------------------

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (event.getEntity() instanceof Player player && plugin.users().get(player).god()) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onHunger(FoodLevelChangeEvent event) {
        if (event.getEntity() instanceof Player player && plugin.users().get(player).god()
                && event.getFoodLevel() < player.getFoodLevel()) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        List<String> motd = plugin.getConfig().getStringList("motd");
        if (!motd.isEmpty() && plugin.getConfig().getBoolean("motd-on-join", true)) {
            event.getPlayer().sendMessage(Messages.lines(motd, p("name", event.getPlayer().getName()),
                    p("online", Bukkit.getOnlinePlayers().size())));
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onClick(InventoryClickEvent event) {
        if (readOnlyViewers.contains(event.getWhoClicked().getUniqueId())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onDrag(InventoryDragEvent event) {
        if (readOnlyViewers.contains(event.getWhoClicked().getUniqueId())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onClose(InventoryCloseEvent event) {
        readOnlyViewers.remove(event.getPlayer().getUniqueId());
    }

    // ---- commands -----------------------------------------------------------------------------------------

    /** A command that applies an action to the sender or, with .others, to a named player. */
    private class SimpleSelfOther extends Cmd {
        private final Consumer<Player> action;

        SimpleSelfOther(String name, String description, Consumer<Player> action) {
            super(AdminModule.this.plugin, name, "basics." + name, description);
            this.action = action;
        }

        @Override
        protected void run(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            Player target = selfOrOther(sender, args, 0, "basics." + name() + ".others");
            if (target == null) {
                return;
            }
            action.accept(target);
            done(sender, target, name() + ".done", name() + ".done-other");
        }

        @Override
        protected @NotNull Collection<String> complete(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            return args.length == 1 && sender.hasPermission("basics." + name() + ".others") ? onlineNames(sender, args[0]) : List.of();
        }
    }

    private void done(CommandSender sender, Player target, String self, String other, TagResolver... extra) {
        TagResolver r = TagResolver.resolver(TagResolver.resolver(extra), p("name", target.getName()));
        plugin.messages().send(target, self, r);
        if (sender != target) {
            plugin.messages().send(sender, other, r);
        }
    }

    private final class FlyCmd extends SimpleSelfOther {
        FlyCmd() {
            super("fly", "Toggles flight.", t -> {
                t.setAllowFlight(!t.getAllowFlight());
                if (!t.getAllowFlight()) {
                    t.setFlying(false);
                }
            });
        }

        @Override
        protected void run(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            Player target = selfOrOther(sender, args, 0, "basics.fly.others");
            if (target == null) {
                return;
            }
            boolean now = !target.getAllowFlight();
            target.setAllowFlight(now);
            if (!now) {
                target.setFlying(false);
            }
            done(sender, target, now ? "fly.enabled" : "fly.disabled", now ? "fly.enabled-other" : "fly.disabled-other");
        }
    }

    private final class GodCmd extends SimpleSelfOther {
        GodCmd() {
            super("god", "Toggles invulnerability.", t -> { });
        }

        @Override
        protected void run(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            Player target = selfOrOther(sender, args, 0, "basics.god.others");
            if (target == null) {
                return;
            }
            var user = plugin.users().get(target);
            boolean now = !user.god();
            user.god(now);
            done(sender, target, now ? "god.enabled" : "god.disabled", now ? "god.enabled-other" : "god.disabled-other");
        }
    }

    private void setMode(CommandSender sender, Player target, GameMode mode) {
        String key = mode.name().toLowerCase(Locale.ROOT);
        if (!sender.hasPermission("basics.gamemode." + key)) {
            plugin.messages().send(sender, "error.no-permission");
            return;
        }
        target.setGameMode(mode);
        done(sender, target, "gamemode.done", "gamemode.done-other", p("mode", key));
    }

    static GameMode parseMode(String s) {
        return switch (s.toLowerCase(Locale.ROOT)) {
            case "0", "s", "survival" -> GameMode.SURVIVAL;
            case "1", "c", "creative" -> GameMode.CREATIVE;
            case "2", "a", "adventure" -> GameMode.ADVENTURE;
            case "3", "sp", "spectator" -> GameMode.SPECTATOR;
            default -> null;
        };
    }

    private final class GameModeCmd extends Cmd {
        GameModeCmd() {
            super(AdminModule.this.plugin, "gamemode", "basics.gamemode", "Changes game mode.", "gm");
        }

        @Override
        protected void run(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            GameMode mode = args.length == 0 ? null : parseMode(args[0]);
            if (mode == null) {
                usage(sender, "<survival|creative|adventure|spectator> [player]");
                return;
            }
            Player target = selfOrOther(sender, args, 1, "basics.gamemode.others");
            if (target != null) {
                setMode(sender, target, mode);
            }
        }

        @Override
        protected @NotNull Collection<String> complete(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            if (args.length == 1) {
                return filter(List.of("survival", "creative", "adventure", "spectator"), args[0]);
            }
            return args.length == 2 && sender.hasPermission("basics.gamemode.others") ? onlineNames(sender, args[1]) : List.of();
        }
    }

    private final class GmShortcut extends Cmd {
        private final GameMode mode;

        GmShortcut(String name, GameMode mode) {
            super(AdminModule.this.plugin, name, "basics.gamemode", "Switches to " + mode.name().toLowerCase(Locale.ROOT) + ".");
            this.mode = mode;
        }

        @Override
        protected void run(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            Player target = selfOrOther(sender, args, 0, "basics.gamemode.others");
            if (target != null) {
                setMode(sender, target, mode);
            }
        }

        @Override
        protected @NotNull Collection<String> complete(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            return args.length == 1 && sender.hasPermission("basics.gamemode.others") ? onlineNames(sender, args[0]) : List.of();
        }
    }

    private final class SpeedCmd extends Cmd {
        SpeedCmd() {
            super(AdminModule.this.plugin, "speed", "basics.speed", "Sets walk or fly speed (1-10).");
        }

        @Override
        protected void run(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            float speed;
            try {
                speed = args.length == 0 ? -1 : Float.parseFloat(args[0]);
            } catch (NumberFormatException e) {
                speed = -1;
            }
            if (speed < 0 || speed > 10) {
                usage(sender, "<0-10> [player]");
                return;
            }
            Player target = selfOrOther(sender, args, 1, "basics.speed.others");
            if (target == null) {
                return;
            }
            boolean flying = target.isFlying();
            // Vanilla defaults are 0.2 walk and 0.1 fly; 1 on our scale is the default.
            float value = Math.min(1f, (flying ? 0.1f : 0.2f) * speed);
            if (speed > 1) {
                float base = flying ? 0.1f : 0.2f;
                value = base + (1f - base) * ((speed - 1) / 9f);
            }
            if (flying) {
                target.setFlySpeed(value);
            } else {
                target.setWalkSpeed(value);
            }
            done(sender, target, "speed.done", "speed.done-other", p("speed", args[0]), p("type", flying ? "fly" : "walk"));
        }
    }

    private final class TpCmd extends Cmd {
        TpCmd() {
            super(AdminModule.this.plugin, "tp", "basics.tp", "Teleports to a player or coordinates.", "teleport");
        }

        @Override
        protected void run(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            if (args.length == 3 || args.length == 4) {
                Player target = args.length == 4 ? (sender.hasPermission("basics.tp.others") ? findOnline(sender, args[0]) : null)
                        : requirePlayer(sender);
                if (target == null) {
                    if (args.length == 4 && !sender.hasPermission("basics.tp.others")) {
                        msg.send(sender, "error.no-permission");
                    }
                    return;
                }
                int o = args.length - 3;
                Location base = target.getLocation();
                try {
                    Location dest = new Location(base.getWorld(), coord(args[o], base.getX()), coord(args[o + 1], base.getY()),
                            coord(args[o + 2], base.getZ()), base.getYaw(), base.getPitch());
                    plugin.teleports().now(target, dest, () -> msg.send(sender, "tp.done-coords",
                            p("x", (int) dest.getX()), p("y", (int) dest.getY()), p("z", (int) dest.getZ())));
                } catch (NumberFormatException e) {
                    usage(sender, "<x> <y> <z>");
                }
                return;
            }
            if (args.length == 1) {
                Player self = requirePlayer(sender);
                Player to = self == null ? null : findOnline(sender, args[0]);
                if (to != null) {
                    plugin.teleports().now(self, to.getLocation(), () -> msg.send(self, "tp.done", p("name", to.getName())));
                }
                return;
            }
            if (args.length == 2) {
                if (!sender.hasPermission("basics.tp.others")) {
                    msg.send(sender, "error.no-permission");
                    return;
                }
                Player who = findOnline(sender, args[0]);
                Player to = who == null ? null : findOnline(sender, args[1]);
                if (to != null) {
                    plugin.teleports().now(who, to.getLocation(), () -> msg.send(sender, "tp.done-other",
                            p("name", who.getName()), p("target", to.getName())));
                }
                return;
            }
            usage(sender, "<player> [player] | [player] <x> <y> <z>");
        }

        private static double coord(String s, double current) {
            if (s.startsWith("~")) {
                return current + (s.length() == 1 ? 0 : Double.parseDouble(s.substring(1)));
            }
            return Double.parseDouble(s);
        }

        @Override
        protected @NotNull Collection<String> complete(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            return args.length <= 2 ? onlineNames(sender, args[args.length - 1]) : List.of();
        }
    }

    private final class TpHereCmd extends Cmd {
        TpHereCmd() {
            super(AdminModule.this.plugin, "tphere", "basics.tphere", "Teleports a player to you.", "s");
        }

        @Override
        protected void run(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            Player self = requirePlayer(sender);
            if (self == null) {
                return;
            }
            if (args.length != 1) {
                usage(sender, "<player>");
                return;
            }
            Player who = findOnline(sender, args[0]);
            if (who != null) {
                plugin.teleports().now(who, self.getLocation(), () -> msg.send(self, "tp.here", p("name", who.getName())));
            }
        }

        @Override
        protected @NotNull Collection<String> complete(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            return args.length == 1 ? onlineNames(sender, args[0]) : List.of();
        }
    }

    private final class InvseeCmd extends Cmd {
        InvseeCmd() {
            super(AdminModule.this.plugin, "invsee", "basics.invsee", "Opens another player's inventory.");
        }

        @Override
        protected void run(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            Player self = requirePlayer(sender);
            if (self == null) {
                return;
            }
            if (args.length != 1) {
                usage(sender, "<player>");
                return;
            }
            Player target = findOnline(sender, args[0]);
            if (target == null || target == self) {
                return;
            }
            self.openInventory(target.getInventory());
            if (!self.hasPermission("basics.invsee.modify")) {
                readOnlyViewers.add(self.getUniqueId());
            }
        }

        @Override
        protected @NotNull Collection<String> complete(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            return args.length == 1 ? onlineNames(sender, args[0]) : List.of();
        }
    }

    private final class EnderChestCmd extends Cmd {
        EnderChestCmd() {
            super(AdminModule.this.plugin, "enderchest", "basics.enderchest", "Opens your or another player's ender chest.", "ec");
        }

        @Override
        protected void run(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            Player self = requirePlayer(sender);
            if (self == null) {
                return;
            }
            Player target = selfOrOther(sender, args, 0, "basics.enderchest.others");
            if (target == null) {
                return;
            }
            self.openInventory(target.getEnderChest());
            if (target != self && !self.hasPermission("basics.enderchest.modify")) {
                readOnlyViewers.add(self.getUniqueId());
            }
        }

        @Override
        protected @NotNull Collection<String> complete(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            return args.length == 1 && sender.hasPermission("basics.enderchest.others") ? onlineNames(sender, args[0]) : List.of();
        }
    }

    private final class HatCmd extends Cmd {
        HatCmd() {
            super(AdminModule.this.plugin, "hat", "basics.hat", "Wears the item in your hand.");
        }

        @Override
        protected void run(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            Player self = requirePlayer(sender);
            if (self == null) {
                return;
            }
            ItemStack hand = self.getInventory().getItemInMainHand();
            if (hand.getType().isAir()) {
                msg.send(self, "hat.empty");
                return;
            }
            ItemStack head = self.getInventory().getHelmet();
            self.getInventory().setHelmet(hand);
            self.getInventory().setItemInMainHand(head);
            msg.send(self, "hat.done");
        }
    }

    private final class WorkbenchCmd extends Cmd {
        WorkbenchCmd() {
            super(AdminModule.this.plugin, "workbench", "basics.workbench", "Opens a crafting table.", "wb", "craft");
        }

        @Override
        protected void run(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            Player self = requirePlayer(sender);
            if (self != null) {
                MenuType.CRAFTING.create(self).open();
            }
        }
    }

    private final class SeenCmd extends Cmd {
        SeenCmd() {
            super(AdminModule.this.plugin, "seen", "basics.seen", "Shows when a player was last online.");
        }

        @Override
        protected void run(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            if (args.length != 1) {
                usage(sender, "<player>");
                return;
            }
            Player online = Bukkit.getPlayerExact(args[0]);
            if (online != null && plugin.vanish().canSee(sender, online)) {
                msg.send(sender, "seen.online", p("name", online.getName()));
                return;
            }
            plugin.users().findProfile(args[0]).thenAccept(profile -> {
                if (profile.isEmpty()) {
                    msg.send(sender, "error.player-not-found", p("name", args[0]));
                } else {
                    Duration ago = Duration.ofMillis(System.currentTimeMillis() - profile.get().lastSeen());
                    msg.send(sender, "seen.offline", p("name", profile.get().name()), p("ago", Durations.format(ago)));
                }
            });
        }

        @Override
        protected @NotNull Collection<String> complete(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            return args.length == 1 ? onlineNames(sender, args[0]) : List.of();
        }
    }

    private final class ListCmd extends Cmd {
        ListCmd() {
            super(AdminModule.this.plugin, "list", "basics.list", "Lists online players.", "online", "who");
        }

        @Override
        protected void run(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            List<String> names = Bukkit.getOnlinePlayers().stream()
                    .filter(pl -> plugin.vanish().canSee(sender, pl))
                    .map(pl -> plugin.vanish().isVanished(pl) ? pl.getName() + "*" : pl.getName())
                    .sorted(String.CASE_INSENSITIVE_ORDER).toList();
            msg.send(sender, "list.header", p("count", names.size()), p("max", Bukkit.getMaxPlayers()));
            msg.send(sender, "list.players", p("players", String.join(", ", names)));
        }
    }

    private final class BroadcastCmd extends Cmd {
        BroadcastCmd() {
            super(AdminModule.this.plugin, "broadcast", "basics.broadcast", "Broadcasts a message to everyone.", "bc");
        }

        @Override
        protected void run(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            if (args.length == 0) {
                usage(sender, "<message>");
                return;
            }
            // Staff-only command, so MiniMessage formatting in the text is allowed.
            Bukkit.getServer().sendMessage(msg.get("broadcast.format", Messages.c("message", Messages.parse(join(args, 0)))));
        }
    }

    private final class TextCmd extends Cmd {
        TextCmd(String name, String description) {
            super(AdminModule.this.plugin, name, "basics." + name, description);
        }

        @Override
        protected void run(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            List<String> lines = plugin.getConfig().getStringList(name());
            if (lines.isEmpty()) {
                msg.send(sender, "text.empty", p("name", name()));
                return;
            }
            sender.sendMessage(Messages.lines(lines, p("name", sender.getName()), p("online", Bukkit.getOnlinePlayers().size())));
        }
    }
}
