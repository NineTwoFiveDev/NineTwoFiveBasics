package dev.ninetwofive.basics.feature;

import static dev.ninetwofive.basics.Messages.p;

import dev.ninetwofive.basics.BasicsPlugin;
import dev.ninetwofive.basics.command.Cmd;
import dev.ninetwofive.basics.module.Module;
import dev.ninetwofive.basics.util.Position;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * ClaimMe integration (only loaded when ClaimMe is installed):
 * <ul>
 *   <li>/home, /sethome and /tpa refuse destinations inside claims where the player isn't the owner or trusted.</li>
 *   <li>Claim warps: owners set named warps inside their own claims, public or trusted-only.</li>
 * </ul>
 * Claim warps are loaded once and kept in memory; each use re-checks that the claim still exists and still covers
 * the warp, so unclaiming or selling land disables its warps automatically.
 */
public final class ClaimsModule implements Module {

    record ClaimWarp(UUID owner, String name, UUID claimId, Position pos, boolean isPublic) {
        String key() {
            return owner + ":" + name;
        }
    }

    private final BasicsPlugin plugin;
    private final Map<String, ClaimWarp> warps = new ConcurrentHashMap<>();
    private ClaimHook claims;

    public ClaimsModule(@NotNull BasicsPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public @NotNull String id() {
        return "claims";
    }

    @Override
    public void enable() {
        claims = ClaimHook.create();
        if (claims == null) {
            plugin.getLogger().warning("ClaimMe is enabled but its API isn't registered; claim features are off.");
            return;
        }
        var c = plugin.getConfig();
        if (c.getBoolean("claims.protect-teleports", true)) {
            plugin.setClaimGuard(this::guard);
        }
        if (c.getBoolean("claims.warps.enabled", true)) {
            loadWarps();
            plugin.commands().add(new ClaimWarpCmd(), new SetClaimWarpCmd(), new DelClaimWarpCmd());
        }
    }

    @Override
    public void disable() {
        plugin.setClaimGuard((p, l) -> true);
    }

    private boolean guard(Player player, Location location) {
        if (player.hasPermission("basics.claims.bypass") || claims.canAccess(player.getUniqueId(), location)) {
            return true;
        }
        ClaimHook.Claim claim = claims.claimAt(location);
        plugin.messages().send(player, "claims.untrusted", p("claim", claim == null ? "?" : claim.name()));
        return false;
    }

    // ---- claim warps --------------------------------------------------------------------------------------

    private void loadWarps() {
        List<ClaimWarp> loaded = plugin.database().supply(c -> {
            List<ClaimWarp> out = new ArrayList<>();
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT owner, name, claim_id, world, x, y, z, yaw, pitch, is_public FROM basics_claim_warps");
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(new ClaimWarp(UUID.fromString(rs.getString(1)), rs.getString(2), UUID.fromString(rs.getString(3)),
                            new Position(rs.getString(4), rs.getDouble(5), rs.getDouble(6), rs.getDouble(7),
                                    rs.getFloat(8), rs.getFloat(9)), rs.getBoolean(10)));
                }
            }
            return out;
        }).join();
        warps.clear();
        loaded.forEach(w -> warps.put(w.key(), w));
    }

    private void save(ClaimWarp w) {
        warps.put(w.key(), w);
        plugin.database().run(c -> {
            try (PreparedStatement ps = c.prepareStatement("REPLACE INTO basics_claim_warps "
                    + "(owner, name, claim_id, world, x, y, z, yaw, pitch, is_public) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
                ps.setString(1, w.owner().toString());
                ps.setString(2, w.name());
                ps.setString(3, w.claimId().toString());
                ps.setString(4, w.pos().world());
                ps.setDouble(5, w.pos().x());
                ps.setDouble(6, w.pos().y());
                ps.setDouble(7, w.pos().z());
                ps.setFloat(8, w.pos().yaw());
                ps.setFloat(9, w.pos().pitch());
                ps.setBoolean(10, w.isPublic());
                return ps.executeUpdate();
            }
        });
    }

    private boolean delete(UUID owner, String name) {
        if (warps.remove(owner + ":" + name) == null) {
            return false;
        }
        plugin.database().run(c -> {
            try (PreparedStatement ps = c.prepareStatement("DELETE FROM basics_claim_warps WHERE owner = ? AND name = ?")) {
                ps.setString(1, owner.toString());
                ps.setString(2, name);
                return ps.executeUpdate();
            }
        });
        return true;
    }

    private List<ClaimWarp> ownedBy(UUID owner) {
        return warps.values().stream().filter(w -> w.owner().equals(owner))
                .sorted(java.util.Comparator.comparing(ClaimWarp::name)).toList();
    }

    /** Warps the player can visit right now. */
    private List<ClaimWarp> visible(Player player) {
        return warps.values().stream().filter(w -> canVisit(player, w) == null)
                .sorted(java.util.Comparator.comparing((ClaimWarp w) -> ownerName(w.owner())).thenComparing(ClaimWarp::name))
                .toList();
    }

    /** Null if the player may visit; otherwise the message key explaining why not. */
    private @Nullable String canVisit(Player player, ClaimWarp w) {
        Location loc = w.pos().toLocation();
        if (loc == null) {
            return "error.world-missing";
        }
        ClaimHook.Claim claim = claims.claimAt(loc);
        if (claim == null || !claim.id().equals(w.claimId()) || !claim.owner().equals(w.owner())) {
            return "claims.warp-gone";
        }
        if (!w.isPublic() && !player.hasPermission("basics.claims.bypass")
                && !claims.isTrusted(player.getUniqueId(), loc, w.claimId())) {
            return "claims.warp-private";
        }
        return null;
    }

    private static String ownerName(UUID id) {
        OfflinePlayer p = Bukkit.getOfflinePlayer(id);
        return p.getName() == null ? id.toString().substring(0, 8) : p.getName();
    }

    private void visit(Player player, ClaimWarp w) {
        String denied = canVisit(player, w);
        if (denied != null) {
            plugin.messages().send(player, denied, p("warp", w.name()), p("world", w.pos().world()));
            return;
        }
        plugin.teleports().teleport(player, w.pos().toLocation(), () -> plugin.messages().send(player, "claims.warp-teleported",
                p("warp", w.name()), p("owner", ownerName(w.owner()))));
    }

    private void openGui(Player player, List<ClaimWarp> list) {
        var msg = plugin.messages();
        dev.ninetwofive.basics.gui.PagedMenu.open(player, msg.get("gui.claim-warps-title", p("count", list.size())), list,
                w -> dev.ninetwofive.basics.gui.Menu.icon(w.isPublic() ? Material.LODESTONE : Material.ENDER_EYE,
                        msg.get("gui.claim-warp-name", p("warp", w.name()), p("owner", ownerName(w.owner()))),
                        msg.lore(w.isPublic() ? "gui.claim-warp-lore" : "gui.claim-warp-lore-private",
                                p("owner", ownerName(w.owner())), p("world", w.pos().world()))),
                (w, click) -> {
                    player.closeInventory();
                    visit(player, w);
                }, 0);
    }

    private final class ClaimWarpCmd extends Cmd {
        ClaimWarpCmd() {
            super(ClaimsModule.this.plugin, "claimwarp", "basics.claimwarp", "Visits or lists claim warps.", "cwarp", "cwarps");
        }

        @Override
        protected void run(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            Player player = requirePlayer(sender);
            if (player == null) {
                return;
            }
            if (args.length == 0) {
                List<ClaimWarp> list = visible(player);
                if (list.isEmpty()) {
                    msg.send(player, "claims.warp-none");
                } else if (plugin.guiEnabled()) {
                    openGui(player, list);
                } else {
                    msg.send(player, "claims.warp-list", p("warps", String.join(", ",
                            list.stream().map(w -> ownerName(w.owner()) + ":" + w.name()).toList())));
                }
                return;
            }
            // "/cwarp <owner>:<name>", "/cwarp <owner> <name>", or "/cwarp <name>" for your own.
            String ownerName;
            String name;
            if (args[0].contains(":")) {
                String[] parts = args[0].split(":", 2);
                ownerName = parts[0];
                name = parts[1];
            } else if (args.length > 1) {
                ownerName = args[0];
                name = args[1];
            } else {
                ownerName = player.getName();
                name = args[0];
            }
            String warpName = name.toLowerCase(Locale.ROOT);
            plugin.users().findProfile(ownerName).thenAccept(profile -> Bukkit.getScheduler().runTask(plugin, () -> {
                ClaimWarp w = profile.map(pr -> warps.get(pr.id() + ":" + warpName)).orElse(null);
                if (w == null) {
                    msg.send(player, "claims.warp-not-found", p("warp", name));
                } else {
                    visit(player, w);
                }
            }));
        }

        @Override
        protected @NotNull Collection<String> complete(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            if (args.length == 1 && sender instanceof Player player) {
                return filter(visible(player).stream().map(w -> ownerName(w.owner()) + ":" + w.name()), args[0]);
            }
            return List.of();
        }
    }

    private final class SetClaimWarpCmd extends Cmd {
        SetClaimWarpCmd() {
            super(ClaimsModule.this.plugin, "setclaimwarp", "basics.claimwarp.set", "Creates a warp in your claim.", "setcwarp");
        }

        @Override
        protected void run(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            Player player = requirePlayer(sender);
            if (player == null) {
                return;
            }
            if (args.length < 1 || !WarpsModule.NAME.matcher(args[0]).matches()
                    || (args.length > 1 && !args[1].equalsIgnoreCase("public") && !args[1].equalsIgnoreCase("private"))) {
                usage(sender, "<name> [public|private]");
                return;
            }
            ClaimHook.Claim claim = claims.claimAt(player.getLocation());
            if (claim == null || !claim.owner().equals(player.getUniqueId())) {
                msg.send(player, "claims.warp-not-owner");
                return;
            }
            String name = args[0].toLowerCase(Locale.ROOT);
            boolean exists = warps.containsKey(player.getUniqueId() + ":" + name);
            int max = maxWarps(player);
            if (!exists && max >= 0 && ownedBy(player.getUniqueId()).size() >= max) {
                msg.send(player, "claims.warp-limit", p("limit", max));
                return;
            }
            boolean isPublic = args.length < 2 || args[1].equalsIgnoreCase("public");
            save(new ClaimWarp(player.getUniqueId(), name, claim.id(), Position.of(player.getLocation()), isPublic));
            msg.send(player, isPublic ? "claims.warp-set" : "claims.warp-set-private", p("warp", name), p("claim", claim.name()));
        }

        private int maxWarps(Player player) {
            if (player.hasPermission("basics.claimwarp.unlimited")) {
                return -1;
            }
            return plugin.getConfig().getInt("claims.warps.max-per-player", 3);
        }
    }

    private final class DelClaimWarpCmd extends Cmd {
        DelClaimWarpCmd() {
            super(ClaimsModule.this.plugin, "delclaimwarp", "basics.claimwarp.set", "Deletes one of your claim warps.", "delcwarp");
        }

        @Override
        protected void run(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            Player player = requirePlayer(sender);
            if (player == null) {
                return;
            }
            if (args.length != 1) {
                usage(sender, "<name>");
                return;
            }
            String name = args[0].toLowerCase(Locale.ROOT);
            msg.send(player, delete(player.getUniqueId(), name) ? "claims.warp-deleted" : "claims.warp-not-found", p("warp", name));
        }

        @Override
        protected @NotNull Collection<String> complete(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            if (args.length == 1 && sender instanceof Player player) {
                return filter(ownedBy(player.getUniqueId()).stream().map(ClaimWarp::name), args[0]);
            }
            return List.of();
        }
    }
}
