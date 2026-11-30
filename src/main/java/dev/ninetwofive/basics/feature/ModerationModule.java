package dev.ninetwofive.basics.feature;

import static dev.ninetwofive.basics.Messages.p;

import dev.ninetwofive.basics.BasicsPlugin;
import dev.ninetwofive.basics.Messages;
import dev.ninetwofive.basics.command.Cmd;
import dev.ninetwofive.basics.module.Module;
import dev.ninetwofive.basics.storage.History;
import dev.ninetwofive.basics.user.UserService.Profile;
import dev.ninetwofive.basics.user.Vanish;
import dev.ninetwofive.basics.util.Durations;
import io.papermc.paper.ban.BanListType;
import java.time.Duration;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.metadata.FixedMetadataValue;
import org.jetbrains.annotations.NotNull;

/**
 * /kick, /ban, /tempban, /unban, /mute, /tempmute, /unmute, /vanish. Bans use the server's own ban list, so they
 * work with vanilla /pardon and survive removing the plugin. Mutes are stored with the player's data.
 */
public final class ModerationModule implements Module, Listener {

    private final BasicsPlugin plugin;

    public ModerationModule(@NotNull BasicsPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public @NotNull String id() {
        return "moderation";
    }

    @Override
    public void enable() {
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        plugin.commands().add(new KickCmd(), new BanCmd("ban", false), new BanCmd("tempban", true), new UnbanCmd(),
                new MuteCmd("mute", false), new MuteCmd("tempmute", true), new UnmuteCmd(), new VanishCmd());
    }

    /** Resolves a player name (online or known) on the main thread, or reports not found. */
    private void resolve(CommandSender sender, String name, Consumer<Profile> then) {
        plugin.users().findProfile(name).thenAccept((Optional<Profile> profile) -> Bukkit.getScheduler().runTask(plugin, () -> {
            if (profile.isEmpty()) {
                plugin.messages().send(sender, "error.player-not-found", p("name", name));
            } else {
                then.accept(profile.get());
            }
        }));
    }

    private boolean exempt(CommandSender sender, UUID id, String permission) {
        Player online = Bukkit.getPlayer(id);
        if (online != null && online.hasPermission(permission) && !(sender instanceof org.bukkit.command.ConsoleCommandSender)) {
            plugin.messages().send(sender, "moderation.exempt", p("name", online.getName()));
            return true;
        }
        return false;
    }

    private void notifyStaff(String key, net.kyori.adventure.text.minimessage.tag.resolver.TagResolver... r) {
        Component line = plugin.messages().get(key, r);
        Bukkit.getConsoleSender().sendMessage(line);
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.hasPermission("basics.moderation.notify")) {
                p.sendMessage(line);
            }
        }
    }

    private final class KickCmd extends Cmd {
        KickCmd() {
            super(ModerationModule.this.plugin, "kick", "basics.kick", "Kicks a player.");
        }

        @Override
        protected void run(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            if (args.length == 0) {
                usage(sender, "<player> [reason]");
                return;
            }
            Player target = findOnline(sender, args[0]);
            if (target == null || exempt(sender, target.getUniqueId(), "basics.kick.exempt")) {
                return;
            }
            String reason = args.length > 1 ? join(args, 1) : plugin.getConfig().getString("moderation.default-reason", "No reason given");
            target.kick(msg.get("moderation.kick-screen", p("reason", reason), p("actor", sender.getName())));
            plugin.history().record(target.getUniqueId(), target.getName(), History.Kind.KICK, reason, sender.getName(), 0);
            notifyStaff("moderation.kicked", p("name", target.getName()), p("actor", sender.getName()), p("reason", reason));
        }

        @Override
        protected @NotNull Collection<String> complete(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            return args.length == 1 ? onlineNames(sender, args[0]) : List.of();
        }
    }

    private final class BanCmd extends Cmd {
        private final boolean temp;

        BanCmd(String name, boolean temp) {
            super(ModerationModule.this.plugin, name, "basics." + name, temp ? "Bans a player for a while." : "Bans a player.");
            this.temp = temp;
        }

        @Override
        protected void run(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            int reasonAt = temp ? 2 : 1;
            if (args.length < reasonAt) {
                usage(sender, temp ? "<player> <duration e.g. 7d> [reason]" : "<player> [reason]");
                return;
            }
            Duration duration = temp ? Durations.parse(args[1]) : null;
            if (temp && duration == null) {
                msg.send(sender, "error.bad-duration", p("input", args[1]));
                return;
            }
            String reason = args.length > reasonAt ? join(args, reasonAt)
                    : plugin.getConfig().getString("moderation.default-reason", "No reason given");
            resolve(sender, args[0], profile -> {
                if (exempt(sender, profile.id(), "basics.ban.exempt")) {
                    return;
                }
                var banProfile = Bukkit.createProfile(profile.id(), profile.name());
                Bukkit.getBanList(BanListType.PROFILE).addBan(banProfile, reason, duration, sender.getName());
                plugin.history().record(profile.id(), profile.name(), duration == null ? History.Kind.BAN : History.Kind.TEMPBAN,
                        reason, sender.getName(), duration == null ? 0 : System.currentTimeMillis() + duration.toMillis());
                String length = duration == null ? "permanent" : Durations.format(duration);
                Player online = Bukkit.getPlayer(profile.id());
                if (online != null) {
                    online.kick(msg.get("moderation.ban-screen", p("reason", reason), p("actor", sender.getName()),
                            p("duration", length)));
                }
                notifyStaff("moderation.banned", p("name", profile.name()), p("actor", sender.getName()),
                        p("reason", reason), p("duration", length));
            });
        }

        @Override
        protected @NotNull Collection<String> complete(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            return args.length == 1 ? onlineNames(sender, args[0]) : List.of();
        }
    }

    private final class UnbanCmd extends Cmd {
        UnbanCmd() {
            super(ModerationModule.this.plugin, "unban", "basics.unban", "Lifts a ban.", "pardon");
        }

        @Override
        protected void run(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            if (args.length != 1) {
                usage(sender, "<player>");
                return;
            }
            resolve(sender, args[0], profile -> {
                var list = Bukkit.getBanList(BanListType.PROFILE);
                var banProfile = Bukkit.createProfile(profile.id(), profile.name());
                if (!list.isBanned(banProfile)) {
                    msg.send(sender, "moderation.not-banned", p("name", profile.name()));
                    return;
                }
                list.pardon(banProfile);
                plugin.history().record(profile.id(), profile.name(), History.Kind.UNBAN, null, sender.getName(), 0);
                notifyStaff("moderation.unbanned", p("name", profile.name()), p("actor", sender.getName()));
            });
        }
    }

    private final class MuteCmd extends Cmd {
        private final boolean temp;

        MuteCmd(String name, boolean temp) {
            super(ModerationModule.this.plugin, name, "basics.mute", temp ? "Mutes a player for a while." : "Mutes a player.");
            this.temp = temp;
        }

        @Override
        protected void run(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            if (args.length < (temp ? 2 : 1)) {
                usage(sender, temp ? "<player> <duration> [reason]" : "<player> [duration] [reason]");
                return;
            }
            Duration duration = args.length > 1 ? Durations.parse(args[1]) : null;
            if (temp && duration == null) {
                msg.send(sender, "error.bad-duration", p("input", args[1]));
                return;
            }
            int reasonAt = duration == null ? 1 : 2;
            String reason = args.length > reasonAt ? join(args, reasonAt)
                    : plugin.getConfig().getString("moderation.default-reason", "No reason given");
            resolve(sender, args[0], profile -> {
                if (exempt(sender, profile.id(), "basics.mute.exempt")) {
                    return;
                }
                long until = duration == null ? Long.MAX_VALUE : System.currentTimeMillis() + duration.toMillis();
                plugin.users().setMute(profile.id(), until, reason);
                plugin.history().record(profile.id(), profile.name(), duration == null ? History.Kind.MUTE : History.Kind.TEMPMUTE,
                        reason, sender.getName(), duration == null ? 0 : until);
                String length = duration == null ? "permanent" : Durations.format(duration);
                Player online = Bukkit.getPlayer(profile.id());
                if (online != null) {
                    msg.send(online, "mute.muted-notice", p("reason", reason), p("duration", length));
                }
                notifyStaff("moderation.muted", p("name", profile.name()), p("actor", sender.getName()),
                        p("reason", reason), p("duration", length));
            });
        }

        @Override
        protected @NotNull Collection<String> complete(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            return args.length == 1 ? onlineNames(sender, args[0]) : List.of();
        }
    }

    private final class UnmuteCmd extends Cmd {
        UnmuteCmd() {
            super(ModerationModule.this.plugin, "unmute", "basics.mute", "Unmutes a player.");
        }

        @Override
        protected void run(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            if (args.length != 1) {
                usage(sender, "<player>");
                return;
            }
            resolve(sender, args[0], profile -> {
                plugin.users().setMute(profile.id(), 0, null);
                plugin.history().record(profile.id(), profile.name(), History.Kind.UNMUTE, null, sender.getName(), 0);
                Player online = Bukkit.getPlayer(profile.id());
                if (online != null) {
                    msg.send(online, "mute.unmuted-notice");
                }
                notifyStaff("moderation.unmuted", p("name", profile.name()), p("actor", sender.getName()));
            });
        }

        @Override
        protected @NotNull Collection<String> complete(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            return args.length == 1 ? onlineNames(sender, args[0]) : List.of();
        }
    }

    // ---- vanish -------------------------------------------------------------------------------------------

    @SuppressWarnings("deprecation") // "vanished" metadata is still the de facto cross-plugin vanish flag
    private void applyVanish(Player target, boolean vanished) {
        plugin.vanish().set(target.getUniqueId(), vanished);
        if (vanished) {
            target.setMetadata("vanished", new FixedMetadataValue(plugin, true)); // read by many plugins
        } else {
            target.removeMetadata("vanished", plugin);
        }
        for (Player other : Bukkit.getOnlinePlayers()) {
            if (other == target) {
                continue;
            }
            if (vanished && !other.hasPermission(Vanish.SEE_PERMISSION)) {
                other.hidePlayer(plugin, target);
            } else {
                other.showPlayer(plugin, target);
            }
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onJoin(PlayerJoinEvent event) {
        Player joined = event.getPlayer();
        if (joined.hasPermission(Vanish.SEE_PERMISSION)) {
            return;
        }
        for (UUID id : plugin.vanish().all()) {
            Player v = Bukkit.getPlayer(id);
            if (v != null) {
                joined.hidePlayer(plugin, v);
            }
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        if (plugin.vanish().isVanished(event.getPlayer())) {
            applyVanish(event.getPlayer(), false);
        }
    }

    private final class VanishCmd extends Cmd {
        VanishCmd() {
            super(ModerationModule.this.plugin, "vanish", "basics.vanish", "Hides you from other players.", "v");
        }

        @Override
        protected void run(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            Player target = selfOrOther(sender, args, 0, "basics.vanish.others");
            if (target == null) {
                return;
            }
            boolean now = !plugin.vanish().isVanished(target);
            applyVanish(target, now);
            msg.send(target, now ? "vanish.enabled" : "vanish.disabled");
            if (sender != target) {
                msg.send(sender, now ? "vanish.enabled-other" : "vanish.disabled-other", Messages.p("name", target.getName()));
            }
        }

        @Override
        protected @NotNull Collection<String> complete(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            return args.length == 1 && sender.hasPermission("basics.vanish.others") ? onlineNames(sender, args[0]) : List.of();
        }
    }
}
