package dev.ninetwofive.basics.command;

import dev.ninetwofive.basics.BasicsPlugin;
import dev.ninetwofive.basics.Messages;
import io.papermc.paper.command.brigadier.BasicCommand;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Base for every command. Registered through Paper's Brigadier lifecycle API, so there is no reflection into
 * the Bukkit command map and the client sees only commands it has permission for.
 */
public abstract class Cmd implements BasicCommand {

    protected final BasicsPlugin plugin;
    protected final Messages msg;
    private final String name;
    private final String permission;
    private final String description;
    private final List<String> aliases;
    private dev.ninetwofive.basics.perf.Timings.Bucket timing;

    protected Cmd(@NotNull BasicsPlugin plugin, @NotNull String name, @Nullable String permission,
                  @NotNull String description, @NotNull String... aliases) {
        this.plugin = plugin;
        this.msg = plugin.messages();
        this.name = name;
        this.permission = permission;
        this.description = description;
        this.aliases = List.of(aliases);
    }

    public final @NotNull String name() {
        return name;
    }

    public final @NotNull String description() {
        return description;
    }

    public final @NotNull List<String> aliases() {
        return aliases;
    }

    @Override
    public final @Nullable String permission() {
        return permission;
    }

    void timeWith(dev.ninetwofive.basics.perf.Timings.Bucket bucket) {
        this.timing = bucket;
    }

    @Override
    public final void execute(@NotNull CommandSourceStack source, @NotNull String @NotNull [] args) {
        long start = System.nanoTime();
        try {
            run(source.getSender(), args);
        } finally {
            if (timing != null) {
                timing.add(System.nanoTime() - start);
            }
        }
    }

    @Override
    public final @NotNull Collection<String> suggest(@NotNull CommandSourceStack source, @NotNull String @NotNull [] args) {
        String[] a = args.length == 0 ? new String[] {""} : args;
        return complete(source.getSender(), a);
    }

    protected abstract void run(@NotNull CommandSender sender, @NotNull String @NotNull [] args);

    /** {@code args} always has at least one element; the last one is the word being typed. */
    protected @NotNull Collection<String> complete(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
        return List.of();
    }

    // ---- helpers -------------------------------------------------------------------------------------------

    protected @Nullable Player requirePlayer(@NotNull CommandSender sender) {
        if (sender instanceof Player player) {
            return player;
        }
        msg.send(sender, "error.players-only");
        return null;
    }

    /** Finds an online player the sender is allowed to see (vanished players are hidden). */
    protected @Nullable Player findOnline(@NotNull CommandSender sender, @NotNull String name) {
        Player target = Bukkit.getPlayerExact(name);
        if (target == null) {
            target = Bukkit.getPlayer(name); // prefix match
        }
        if (target == null || !plugin.vanish().canSee(sender, target)) {
            msg.send(sender, "error.player-not-found", Messages.p("name", name));
            return null;
        }
        return target;
    }

    /**
     * Resolves the target of a "[player]" argument at {@code index}: the named player if present and the sender
     * has {@code othersPermission}, otherwise the sender. Returns null after sending an error.
     */
    protected @Nullable Player selfOrOther(@NotNull CommandSender sender, @NotNull String[] args, int index,
                                           @NotNull String othersPermission) {
        if (args.length > index) {
            if (!sender.hasPermission(othersPermission)) {
                msg.send(sender, "error.no-permission");
                return null;
            }
            return findOnline(sender, args[index]);
        }
        return requirePlayer(sender);
    }

    protected void usage(@NotNull CommandSender sender, @NotNull String usage) {
        msg.send(sender, "error.usage", Messages.p("usage", "/" + name + " " + usage));
    }

    protected @NotNull List<String> onlineNames(@NotNull CommandSender sender, @NotNull String prefix) {
        String lower = prefix.toLowerCase(Locale.ROOT);
        return Bukkit.getOnlinePlayers().stream()
                .filter(p -> plugin.vanish().canSee(sender, p))
                .map(Player::getName)
                .filter(n -> n.toLowerCase(Locale.ROOT).startsWith(lower))
                .toList();
    }

    protected static @NotNull List<String> filter(@NotNull Stream<String> options, @NotNull String prefix) {
        String lower = prefix.toLowerCase(Locale.ROOT);
        return options.filter(o -> o.toLowerCase(Locale.ROOT).startsWith(lower)).sorted().toList();
    }

    protected static @NotNull List<String> filter(@NotNull Collection<String> options, @NotNull String prefix) {
        return filter(options.stream(), prefix);
    }

    protected static @NotNull String join(@NotNull String[] args, int from) {
        return String.join(" ", Arrays.copyOfRange(args, Math.min(from, args.length), args.length));
    }
}
