package dev.ninetwofive.basics.feature;

import static dev.ninetwofive.basics.Messages.p;

import dev.ninetwofive.basics.BasicsPlugin;
import dev.ninetwofive.basics.command.Cmd;
import dev.ninetwofive.basics.module.Module;
import dev.ninetwofive.basics.user.User;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/** /msg, /r, /ignore, /socialspy. */
public final class MessagingModule implements Module {

    /** Stand-in id so players can /r to the console. */
    private static final UUID CONSOLE = new UUID(0, 0);
    private final BasicsPlugin plugin;
    private volatile @Nullable UUID consoleReplyTo;

    public MessagingModule(@NotNull BasicsPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public @NotNull String id() {
        return "messaging";
    }

    @Override
    public void enable() {
        plugin.commands().add(new MsgCmd(), new ReplyCmd(), new IgnoreCmd(), new SocialSpyCmd());
    }

    private void send(CommandSender from, CommandSender to, String text) {
        var msg = plugin.messages();
        if (from instanceof Player fp) {
            User fu = plugin.users().get(fp);
            if (fu.isMuted()) {
                msg.send(from, "mute.you-are-muted");
                return;
            }
        }
        String fromName = from.getName();
        String toName = to.getName();
        UUID fromId = from instanceof Player fp ? fp.getUniqueId() : CONSOLE;
        UUID toId = to instanceof Player tp ? tp.getUniqueId() : CONSOLE;

        msg.send(from, "msg.to", p("name", toName), p("message", text));
        if (to instanceof Player tp && plugin.isAfk(tp.getUniqueId())) {
            msg.send(from, "msg.target-afk", p("name", toName));
        }
        boolean ignored = to instanceof Player tp && plugin.users().get(tp).isIgnoring(fromId)
                && !from.hasPermission("basics.ignore.exempt");
        if (!ignored) {
            msg.send(to, "msg.from", p("name", fromName), p("message", text));
            setReply(to, fromId);
        }
        setReply(from, toId);

        for (Player spy : Bukkit.getOnlinePlayers()) {
            if (spy != from && spy != to && plugin.users().get(spy).socialSpy() && spy.hasPermission("basics.socialspy")) {
                msg.send(spy, "msg.spy", p("from", fromName), p("to", toName), p("message", text));
            }
        }
    }

    private void setReply(CommandSender who, UUID other) {
        if (who instanceof Player p) {
            plugin.users().get(p).replyTo(other);
        } else {
            consoleReplyTo = other;
        }
    }

    private final class MsgCmd extends Cmd {
        MsgCmd() {
            super(MessagingModule.this.plugin, "msg", "basics.msg", "Sends a private message.",
                    "tell", "w", "whisper", "m", "pm");
        }

        @Override
        protected void run(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            if (args.length < 2) {
                usage(sender, "<player> <message>");
                return;
            }
            CommandSender target = args[0].equalsIgnoreCase("console") ? Bukkit.getConsoleSender() : findOnline(sender, args[0]);
            if (target == null) {
                return;
            }
            send(sender, target, join(args, 1));
        }

        @Override
        protected @NotNull Collection<String> complete(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            return args.length == 1 ? onlineNames(sender, args[0]) : List.of();
        }
    }

    private final class ReplyCmd extends Cmd {
        ReplyCmd() {
            super(MessagingModule.this.plugin, "reply", "basics.msg", "Replies to your last private message.", "r");
        }

        @Override
        protected void run(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            if (args.length == 0) {
                usage(sender, "<message>");
                return;
            }
            UUID to = sender instanceof Player p ? plugin.users().get(p).replyTo() : consoleReplyTo;
            CommandSender target = to == null ? null : CONSOLE.equals(to) ? Bukkit.getConsoleSender() : Bukkit.getPlayer(to);
            if (target == null || (target instanceof Player tp && !plugin.vanish().canSee(sender, tp))) {
                msg.send(sender, "msg.no-reply");
                return;
            }
            send(sender, target, join(args, 0));
        }
    }

    private final class IgnoreCmd extends Cmd {
        IgnoreCmd() {
            super(MessagingModule.this.plugin, "ignore", "basics.ignore", "Ignores or unignores a player.");
        }

        @Override
        protected void run(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            Player player = requirePlayer(sender);
            if (player == null) {
                return;
            }
            User user = plugin.users().get(player);
            if (args.length == 0) {
                List<String> names = user.ignored().stream().map(Bukkit::getOfflinePlayer)
                        .map(OfflinePlayer::getName).filter(java.util.Objects::nonNull).sorted().toList();
                msg.send(player, names.isEmpty() ? "ignore.none" : "ignore.list", p("names", String.join(", ", names)));
                return;
            }
            plugin.users().findProfile(args[0]).thenAccept(profile -> Bukkit.getScheduler().runTask(plugin, () -> {
                if (profile.isEmpty()) {
                    msg.send(player, "error.player-not-found", p("name", args[0]));
                    return;
                }
                var target = profile.get();
                if (target.id().equals(player.getUniqueId())) {
                    msg.send(player, "ignore.self");
                    return;
                }
                Player online = Bukkit.getPlayer(target.id());
                if (online != null && online.hasPermission("basics.ignore.exempt") && !user.isIgnoring(target.id())) {
                    msg.send(player, "ignore.exempt", p("name", target.name()));
                    return;
                }
                boolean now = plugin.users().toggleIgnore(user, target.id());
                msg.send(player, now ? "ignore.added" : "ignore.removed", p("name", target.name()));
            }));
        }

        @Override
        protected @NotNull Collection<String> complete(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            return args.length == 1 ? onlineNames(sender, args[0]) : List.of();
        }
    }

    private final class SocialSpyCmd extends Cmd {
        SocialSpyCmd() {
            super(MessagingModule.this.plugin, "socialspy", "basics.socialspy", "Shows other players' private messages.");
        }

        @Override
        protected void run(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            Player player = requirePlayer(sender);
            if (player == null) {
                return;
            }
            User user = plugin.users().get(player);
            boolean now = !user.socialSpy();
            plugin.users().setSocialSpy(user, now);
            msg.send(player, now ? "socialspy.enabled" : "socialspy.disabled");
        }
    }
}
