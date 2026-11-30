package dev.ninetwofive.basics.feature;

import static dev.ninetwofive.basics.Messages.p;

import dev.ninetwofive.basics.BasicsPlugin;
import dev.ninetwofive.basics.command.Cmd;
import dev.ninetwofive.basics.gui.Menu;
import dev.ninetwofive.basics.module.Module;
import dev.ninetwofive.basics.storage.History;
import dev.ninetwofive.basics.storage.History.Kind;
import dev.ninetwofive.basics.user.UserService.Profile;
import dev.ninetwofive.basics.util.Durations;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

/** Staff tools: /warn, /note, /notes, /delnote, /history and the /punish menu with preset reasons. */
public final class StaffModule implements Module {

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault());

    /** A punish-menu preset: runs one of the moderation commands with a fixed duration and reason. */
    record Preset(String id, Material icon, String label, String action, String duration, String reason) {

        /** The command line (without slash) this preset runs against {@code target}. */
        String command(String target) {
            return switch (action) {
                case "warn" -> "warn " + target + " " + reason;
                case "kick" -> "kick " + target + " " + reason;
                case "mute" -> duration.isEmpty() ? "mute " + target + " " + reason : "tempmute " + target + " " + duration + " " + reason;
                default -> duration.isEmpty() ? "ban " + target + " " + reason : "tempban " + target + " " + duration + " " + reason;
            };
        }
    }

    private final BasicsPlugin plugin;
    private final List<Preset> presets = new ArrayList<>();

    public StaffModule(@NotNull BasicsPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public @NotNull String id() {
        return "staff";
    }

    @Override
    public void enable() {
        loadPresets(plugin.getConfig().getConfigurationSection("staff.presets"));
        plugin.commands().add(new WarnCmd(), new NoteCmd(), new NotesCmd(), new DelNoteCmd(), new HistoryCmd(), new PunishCmd());
    }

    private void loadPresets(ConfigurationSection section) {
        presets.clear();
        if (section == null) {
            return;
        }
        for (String id : section.getKeys(false)) {
            ConfigurationSection s = section.getConfigurationSection(id);
            if (s == null) {
                continue;
            }
            String action = s.getString("action", "ban").toLowerCase(java.util.Locale.ROOT);
            if (!List.of("warn", "kick", "mute", "ban").contains(action)) {
                plugin.getLogger().warning("Punish preset '" + id + "': action must be warn, kick, mute or ban");
                continue;
            }
            String duration = s.getString("duration", "");
            if (!duration.isEmpty() && Durations.parse(duration) == null) {
                plugin.getLogger().warning("Punish preset '" + id + "': invalid duration " + duration);
                continue;
            }
            Material icon = Material.matchMaterial(s.getString("icon", "PAPER"));
            presets.add(new Preset(id, icon == null || !icon.isItem() ? Material.PAPER : icon, s.getString("name", id),
                    action, duration, s.getString("reason", id)));
        }
    }

    private void resolve(CommandSender sender, String name, Consumer<Profile> then) {
        plugin.users().findProfile(name).thenAccept(profile -> Bukkit.getScheduler().runTask(plugin, () -> {
            if (profile.isEmpty()) {
                plugin.messages().send(sender, "error.player-not-found", p("name", name));
            } else {
                then.accept(profile.get());
            }
        }));
    }

    private Component line(History.Entry e) {
        String expires = e.expires() == 0 ? "" : e.expires() > System.currentTimeMillis()
                ? Durations.format(Duration.ofMillis(e.expires() - System.currentTimeMillis())) + " left" : "expired";
        return plugin.messages().get("staff.history-line", p("id", e.id()), p("date", DATE.format(Instant.ofEpochMilli(e.created()))),
                p("kind", e.kind().name().toLowerCase(java.util.Locale.ROOT)), p("reason", e.reason() == null ? "" : e.reason()),
                p("actor", e.actor()), p("expires", expires));
    }

    private void show(CommandSender sender, Profile profile, String header, Kind... kinds) {
        plugin.history().list(profile.id(), 15, kinds).thenAccept(entries -> {
            plugin.messages().send(sender, header, p("name", profile.name()), p("count", entries.size()));
            if (entries.isEmpty()) {
                plugin.messages().send(sender, "staff.history-empty");
            }
            entries.forEach(e -> sender.sendMessage(line(e)));
        });
    }

    private abstract class PlayerArgCmd extends Cmd {
        PlayerArgCmd(String name, String permission, String description, String... aliases) {
            super(StaffModule.this.plugin, name, permission, description, aliases);
        }

        @Override
        protected @NotNull Collection<String> complete(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            return args.length == 1 ? onlineNames(sender, args[0]) : List.of();
        }
    }

    private final class WarnCmd extends PlayerArgCmd {
        WarnCmd() {
            super("warn", "basics.warn", "Warns a player and records it.");
        }

        @Override
        protected void run(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            if (args.length < 2) {
                usage(sender, "<player> <reason>");
                return;
            }
            String reason = join(args, 1);
            resolve(sender, args[0], profile -> {
                plugin.history().record(profile.id(), profile.name(), Kind.WARN, reason, sender.getName(), 0);
                Player online = Bukkit.getPlayer(profile.id());
                if (online != null) {
                    msg.send(online, "staff.warned-notice", p("reason", reason), p("actor", sender.getName()));
                }
                msg.send(sender, "staff.warned", p("name", profile.name()), p("reason", reason));
            });
        }
    }

    private final class NoteCmd extends PlayerArgCmd {
        NoteCmd() {
            super("note", "basics.notes", "Adds a private staff note to a player.");
        }

        @Override
        protected void run(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            if (args.length < 2) {
                usage(sender, "<player> <note>");
                return;
            }
            String note = join(args, 1);
            resolve(sender, args[0], profile -> {
                plugin.history().record(profile.id(), profile.name(), Kind.NOTE, note, sender.getName(), 0);
                msg.send(sender, "staff.note-added", p("name", profile.name()));
            });
        }
    }

    private final class NotesCmd extends PlayerArgCmd {
        NotesCmd() {
            super("notes", "basics.notes", "Shows staff notes for a player.");
        }

        @Override
        protected void run(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            if (args.length != 1) {
                usage(sender, "<player>");
                return;
            }
            resolve(sender, args[0], profile -> show(sender, profile, "staff.notes-header", Kind.NOTE));
        }
    }

    private final class DelNoteCmd extends Cmd {
        DelNoteCmd() {
            super(StaffModule.this.plugin, "delnote", "basics.notes", "Deletes a staff note by its number.");
        }

        @Override
        protected void run(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            long id;
            try {
                id = args.length == 1 ? Long.parseLong(args[0].replace("#", "")) : -1;
            } catch (NumberFormatException e) {
                id = -1;
            }
            if (id < 0) {
                usage(sender, "<note number>");
                return;
            }
            long noteId = id;
            plugin.history().deleteNote(noteId).thenAccept(ok ->
                    msg.send(sender, ok ? "staff.note-deleted" : "staff.note-not-found", p("id", noteId)));
        }
    }

    private final class HistoryCmd extends PlayerArgCmd {
        HistoryCmd() {
            super("history", "basics.history", "Shows a player's punishments, warnings and notes.", "hist");
        }

        @Override
        protected void run(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            if (args.length != 1) {
                usage(sender, "<player>");
                return;
            }
            resolve(sender, args[0], profile -> show(sender, profile, "staff.history-header"));
        }
    }

    private final class PunishCmd extends PlayerArgCmd {
        PunishCmd() {
            super("punish", "basics.punish", "Opens the punishment menu for a player.");
        }

        @Override
        protected void run(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            Player staff = requirePlayer(sender);
            if (staff == null) {
                return;
            }
            if (args.length != 1) {
                usage(sender, "<player>");
                return;
            }
            if (presets.isEmpty()) {
                msg.send(sender, "staff.no-presets");
                return;
            }
            resolve(sender, args[0], profile -> plugin.history().list(profile.id(), 5).thenAccept(recent ->
                    Bukkit.getScheduler().runTask(plugin, () -> open(staff, profile, recent))));
        }

        private void open(Player staff, Profile target, List<History.Entry> recent) {
            int rows = Math.min(6, 2 + (presets.size() + 8) / 9);
            Menu menu = new Menu(rows, msg.get("gui.punish-title", p("name", target.name())));
            org.bukkit.inventory.ItemStack head = new org.bukkit.inventory.ItemStack(Material.PLAYER_HEAD);
            head.editMeta(org.bukkit.inventory.meta.SkullMeta.class, m -> {
                m.setOwningPlayer(Bukkit.getOfflinePlayer(target.id()));
                m.displayName(msg.get("gui.punish-head", p("name", target.name())));
                List<Component> lore = new ArrayList<>(msg.lore("gui.punish-head-lore", p("count", recent.size())));
                recent.forEach(e -> lore.add(line(e)));
                m.lore(lore);
            });
            menu.set(4, head, null);
            for (int i = 0; i < presets.size() && 9 + i < rows * 9; i++) {
                Preset preset = presets.get(i);
                String length = preset.duration().isEmpty() ? (preset.action().equals("mute") || preset.action().equals("ban")
                        ? "permanent" : "-") : preset.duration();
                menu.set(9 + i, Menu.icon(preset.icon(), dev.ninetwofive.basics.Messages.parse(preset.label()),
                        msg.lore("gui.punish-preset-lore", p("action", preset.action()), p("duration", length),
                                p("reason", preset.reason()))), click -> {
                    staff.closeInventory();
                    staff.performCommand(preset.command(target.name()));
                });
            }
            menu.open(staff);
        }
    }
}
