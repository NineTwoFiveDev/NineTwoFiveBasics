package dev.ninetwofive.basics.migrate;

import static dev.ninetwofive.basics.Messages.p;

import dev.ninetwofive.basics.BasicsPlugin;
import dev.ninetwofive.basics.util.Position;
import java.io.File;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * /basics import essentials: copies EssentialsX data (plugins/Essentials) into NineTwoFiveBasics.
 * Imports homes, ignores, social spy, mutes, kit cooldowns, first/last seen, warps, spawn and kits.
 * Files are read on an async thread and player data is written in one database transaction. Existing entries with
 * the same name are overwritten; nothing in the Essentials folder is changed.
 */
public final class EssentialsImporter {

    record ImportedPlayer(UUID id, String name, long firstJoin, long lastSeen, Map<String, Position> homes,
                          List<UUID> ignores, boolean socialSpy, long muteUntil, @Nullable String muteReason,
                          Map<String, Long> kitUsage) {
    }

    record ImportedKit(String name, long cooldown, List<ItemStack> items, int skipped) {
    }

    private final BasicsPlugin plugin;
    private final File essentials;

    public EssentialsImporter(@NotNull BasicsPlugin plugin) {
        this.plugin = plugin;
        this.essentials = plugin == null ? new File("Essentials") : new File(plugin.getDataFolder().getParentFile(), "Essentials");
    }

    public void run(@NotNull CommandSender sender) {
        var msg = plugin.messages();
        if (!essentials.isDirectory()) {
            msg.send(sender, "import.no-folder", p("path", essentials.getPath()));
            return;
        }
        msg.send(sender, "import.started");
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            try {
                List<ImportedPlayer> players = readPlayers(new File(essentials, "userdata"));
                Map<String, Position> warps = readWarps(new File(essentials, "warps"));
                Position spawn = readSpawn(new File(essentials, "spawn.yml"));
                int homes = players.stream().mapToInt(pl -> pl.homes().size()).sum();
                plugin.database().run(c -> {
                    write(c, players);
                    return null;
                }).join();
                Bukkit.getScheduler().runTask(plugin, () -> {
                    warps.forEach((name, pos) -> plugin.locations().set("warp", name, pos));
                    if (spawn != null) {
                        plugin.locations().set("spawn", "default", spawn);
                    }
                    List<ImportedKit> kits = readKits(new File(essentials, "kits.yml"));
                    int skippedMeta = writeKits(kits);
                    plugin.modules().reloadAll();
                    msg.send(sender, "import.done", p("players", players.size()), p("homes", homes),
                            p("warps", warps.size()), p("kits", kits.size()), p("spawn", spawn == null ? "no" : "yes"));
                    if (skippedMeta > 0) {
                        msg.send(sender, "import.kit-warning", p("count", skippedMeta));
                    }
                    if (!Bukkit.getOnlinePlayers().isEmpty()) {
                        msg.send(sender, "import.rejoin");
                    }
                });
            } catch (RuntimeException e) {
                plugin.getLogger().log(Level.SEVERE, "EssentialsX import failed", e);
                msg.send(sender, "import.failed", p("error", String.valueOf(e.getMessage())));
            }
        });
    }

    // ---- reading ------------------------------------------------------------------------------------------

    List<ImportedPlayer> readPlayers(File folder) {
        List<ImportedPlayer> out = new ArrayList<>();
        File[] files = folder.listFiles((d, n) -> n.endsWith(".yml"));
        if (files == null) {
            return out;
        }
        for (File file : files) {
            UUID id;
            try {
                id = UUID.fromString(file.getName().substring(0, file.getName().length() - 4));
            } catch (IllegalArgumentException e) {
                continue; // pre-UUID file names
            }
            YamlConfiguration y = YamlConfiguration.loadConfiguration(file);
            String name = y.getString("last-account-name", y.getString("lastAccountName", ""));
            if (name.isEmpty() || name.length() > 16) {
                continue;
            }
            Map<String, Position> homes = new LinkedHashMap<>();
            ConfigurationSection hs = y.getConfigurationSection("homes");
            if (hs != null) {
                for (String home : hs.getKeys(false)) {
                    Position pos = position(hs.getConfigurationSection(home));
                    if (pos != null && home.matches("[a-zA-Z0-9_-]{1,32}")) {
                        homes.put(home.toLowerCase(Locale.ROOT), pos);
                    }
                }
            }
            List<UUID> ignores = new ArrayList<>();
            for (String s : y.getStringList("ignore")) {
                try {
                    ignores.add(UUID.fromString(s));
                } catch (IllegalArgumentException ignored) {
                    // old name-based entries can't be resolved reliably
                }
            }
            long muteUntil = 0;
            if (y.getBoolean("muted", false)) {
                long ts = y.getLong("timestamps.mute", 0);
                muteUntil = ts > System.currentTimeMillis() ? ts : ts == 0 ? Long.MAX_VALUE : 0;
            }
            Map<String, Long> kits = new LinkedHashMap<>();
            ConfigurationSection ks = y.getConfigurationSection("timestamps.kits");
            if (ks != null) {
                for (String kit : ks.getKeys(false)) {
                    kits.put(kit.toLowerCase(Locale.ROOT), ks.getLong(kit));
                }
            }
            long login = y.getLong("timestamps.login", 0);
            long logout = y.getLong("timestamps.logout", login);
            out.add(new ImportedPlayer(id, name, login == 0 ? System.currentTimeMillis() : login,
                    Math.max(login, logout), homes, ignores, y.getBoolean("socialspy", false), muteUntil,
                    y.getString("mute-reason"), kits));
        }
        return out;
    }

    Map<String, Position> readWarps(File folder) {
        Map<String, Position> out = new LinkedHashMap<>();
        File[] files = folder.listFiles((d, n) -> n.endsWith(".yml"));
        if (files == null) {
            return out;
        }
        for (File file : files) {
            YamlConfiguration y = YamlConfiguration.loadConfiguration(file);
            String name = y.getString("name", file.getName().substring(0, file.getName().length() - 4));
            Position pos = position(y);
            if (pos != null && name.matches("[a-zA-Z0-9_-]{1,32}")) {
                out.put(name.toLowerCase(Locale.ROOT), pos);
            }
        }
        return out;
    }

    @Nullable Position readSpawn(File file) {
        if (!file.isFile()) {
            return null;
        }
        return position(YamlConfiguration.loadConfiguration(file).getConfigurationSection("spawns.default"));
    }

    /** Reads an Essentials location: "world" may be a world UUID (newer versions) or name; "world-name" wins. */
    static @Nullable Position position(@Nullable ConfigurationSection s) {
        if (s == null || !s.isSet("x")) {
            return null;
        }
        String world = s.getString("world-name");
        if (world == null || world.isEmpty()) {
            world = s.getString("world", "");
            try {
                World w = Bukkit.getWorld(UUID.fromString(world));
                if (w == null) {
                    return null;
                }
                world = w.getName();
            } catch (IllegalArgumentException notUuid) {
                // already a name
            }
        }
        if (world.isEmpty()) {
            return null;
        }
        return new Position(world, s.getDouble("x"), s.getDouble("y"), s.getDouble("z"),
                (float) s.getDouble("yaw"), (float) s.getDouble("pitch"));
    }

    List<ImportedKit> readKits(File file) {
        List<ImportedKit> out = new ArrayList<>();
        if (!file.isFile()) {
            return out;
        }
        ConfigurationSection kits = YamlConfiguration.loadConfiguration(file).getConfigurationSection("kits");
        if (kits == null) {
            return out;
        }
        for (String name : kits.getKeys(false)) {
            ConfigurationSection k = kits.getConfigurationSection(name);
            if (k == null || !name.matches("[a-zA-Z0-9_-]{1,32}")) {
                continue;
            }
            List<ItemStack> items = new ArrayList<>();
            int skipped = 0;
            for (String line : k.getStringList("items")) {
                if (line.startsWith("@")) {
                    try {
                        items.add(ItemStack.deserializeBytes(Base64.getDecoder().decode(line.substring(1))));
                    } catch (RuntimeException e) {
                        skipped++;
                    }
                    continue;
                }
                String[] parts = line.trim().split("\\s+");
                Material m = Material.matchMaterial(parts[0]);
                if (m == null || !m.isItem() || m.isAir()) {
                    skipped++;
                    continue;
                }
                int amount = 1;
                if (parts.length > 1) {
                    try {
                        amount = Math.max(1, Integer.parseInt(parts[1]));
                    } catch (NumberFormatException e) {
                        // keep 1
                    }
                }
                if (parts.length > 2) {
                    skipped++; // enchantments, names etc. in Essentials' text format aren't converted
                }
                items.add(new ItemStack(m, amount));
            }
            long delay = k.getLong("delay", 0);
            out.add(new ImportedKit(name.toLowerCase(Locale.ROOT), delay < 0 ? -1 : delay, items, skipped));
        }
        return out;
    }

    // ---- writing ------------------------------------------------------------------------------------------

    private static void write(Connection c, List<ImportedPlayer> players) throws java.sql.SQLException {
        boolean auto = c.getAutoCommit();
        c.setAutoCommit(false);
        try (PreparedStatement up = c.prepareStatement(
                "UPDATE basics_players SET social_spy = ?, mute_until = ?, mute_reason = ? WHERE uuid = ?");
             PreparedStatement in = c.prepareStatement("INSERT INTO basics_players "
                     + "(uuid, name, name_lower, first_join, last_seen, social_spy, mute_until, mute_reason) VALUES (?, ?, ?, ?, ?, ?, ?, ?)");
             PreparedStatement home = c.prepareStatement(
                     "REPLACE INTO basics_homes (uuid, name, world, x, y, z, yaw, pitch) VALUES (?, ?, ?, ?, ?, ?, ?, ?)");
             PreparedStatement ignore = c.prepareStatement("REPLACE INTO basics_ignores (uuid, ignored) VALUES (?, ?)");
             PreparedStatement kit = c.prepareStatement("REPLACE INTO basics_kit_usage (uuid, kit, used_at) VALUES (?, ?, ?)")) {
            for (ImportedPlayer pl : players) {
                String id = pl.id().toString();
                up.setBoolean(1, pl.socialSpy());
                up.setLong(2, pl.muteUntil());
                up.setString(3, pl.muteReason());
                up.setString(4, id);
                if (up.executeUpdate() == 0) {
                    in.setString(1, id);
                    in.setString(2, pl.name());
                    in.setString(3, pl.name().toLowerCase(Locale.ROOT));
                    in.setLong(4, pl.firstJoin());
                    in.setLong(5, pl.lastSeen());
                    in.setBoolean(6, pl.socialSpy());
                    in.setLong(7, pl.muteUntil());
                    in.setString(8, pl.muteReason());
                    in.executeUpdate();
                }
                for (var h : pl.homes().entrySet()) {
                    Position pos = h.getValue();
                    home.setString(1, id);
                    home.setString(2, h.getKey());
                    home.setString(3, pos.world());
                    home.setDouble(4, pos.x());
                    home.setDouble(5, pos.y());
                    home.setDouble(6, pos.z());
                    home.setFloat(7, pos.yaw());
                    home.setFloat(8, pos.pitch());
                    home.addBatch();
                }
                for (UUID other : pl.ignores()) {
                    ignore.setString(1, id);
                    ignore.setString(2, other.toString());
                    ignore.addBatch();
                }
                for (var k : pl.kitUsage().entrySet()) {
                    kit.setString(1, id);
                    kit.setString(2, k.getKey());
                    kit.setLong(3, k.getValue());
                    kit.addBatch();
                }
            }
            home.executeBatch();
            ignore.executeBatch();
            kit.executeBatch();
            c.commit();
        } catch (java.sql.SQLException | RuntimeException e) {
            c.rollback();
            throw e;
        } finally {
            c.setAutoCommit(auto);
        }
    }

    /** Adds kits to kits.yml (full item data as base64). Returns how many item lines lost extra data. */
    private int writeKits(List<ImportedKit> kits) {
        if (kits.isEmpty()) {
            return 0;
        }
        File file = new File(plugin.getDataFolder(), "kits.yml");
        YamlConfiguration yml = YamlConfiguration.loadConfiguration(file);
        int skipped = 0;
        for (ImportedKit kit : kits) {
            String base = "kits." + kit.name();
            yml.set(base, null);
            yml.set(base + ".cooldown", kit.cooldown());
            if (!kit.items().isEmpty()) {
                yml.set(base + ".data", Base64.getEncoder().encodeToString(ItemStack.serializeItemsAsBytes(kit.items())));
            }
            skipped += kit.skipped();
        }
        try {
            yml.save(file);
        } catch (java.io.IOException e) {
            plugin.getLogger().log(Level.SEVERE, "Could not save imported kits", e);
        }
        return skipped;
    }
}
