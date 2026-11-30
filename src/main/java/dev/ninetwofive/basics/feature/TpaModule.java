package dev.ninetwofive.basics.feature;

import static dev.ninetwofive.basics.Messages.p;

import dev.ninetwofive.basics.BasicsPlugin;
import dev.ninetwofive.basics.command.Cmd;
import dev.ninetwofive.basics.module.Module;
import java.util.Collection;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/** /tpa, /tpahere, /tpaccept, /tpdeny, /tpacancel. Requests expire lazily; no timer runs. */
public final class TpaModule implements Module, Listener {

    private record Request(UUID requester, boolean here, long expiresAt) {
    }

    private final BasicsPlugin plugin;
    /** target -> (requester -> request), newest last. Main thread only. */
    private final Map<UUID, LinkedHashMap<UUID, Request>> requests = new ConcurrentHashMap<>();

    public TpaModule(@NotNull BasicsPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public @NotNull String id() {
        return "tpa";
    }

    @Override
    public void enable() {
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        plugin.commands().add(new RequestCmd("tpa", false), new RequestCmd("tpahere", true), new AcceptCmd(true),
                new AcceptCmd(false), new CancelCmd(), new RequestsCmd());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        requests.remove(id);
        requests.values().forEach(m -> m.remove(id));
    }

    private LinkedHashMap<UUID, Request> live(UUID target) {
        LinkedHashMap<UUID, Request> map = requests.get(target);
        if (map == null) {
            return new LinkedHashMap<>();
        }
        long now = System.currentTimeMillis();
        map.values().removeIf(r -> r.expiresAt < now);
        return map;
    }

    private final class RequestCmd extends Cmd {
        private final boolean here;

        RequestCmd(String name, boolean here) {
            super(TpaModule.this.plugin, name, "basics." + name,
                    here ? "Asks a player to teleport to you." : "Asks to teleport to a player.");
            this.here = here;
        }

        @Override
        protected void run(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            Player player = requirePlayer(sender);
            if (player == null) {
                return;
            }
            if (args.length != 1) {
                usage(sender, "<player>");
                return;
            }
            Player target = findOnline(sender, args[0]);
            if (target == null) {
                return;
            }
            if (target == player) {
                msg.send(player, "tpa.self");
                return;
            }
            if (plugin.users().get(target).isIgnoring(player.getUniqueId())) {
                msg.send(player, "tpa.sent", p("name", target.getName())); // don't reveal the ignore
                return;
            }
            long timeout = Math.max(10, plugin.getConfig().getLong("tpa.timeout-seconds", 120)) * 1000L;
            requests.computeIfAbsent(target.getUniqueId(), k -> new LinkedHashMap<>())
                    .put(player.getUniqueId(), new Request(player.getUniqueId(), here, System.currentTimeMillis() + timeout));
            msg.send(player, "tpa.sent", p("name", target.getName()));
            msg.send(target, here ? "tpa.received-here" : "tpa.received", p("name", player.getName()),
                    p("seconds", timeout / 1000));
        }

        @Override
        protected @NotNull Collection<String> complete(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            return args.length == 1 ? onlineNames(sender, args[0]) : List.of();
        }
    }

    private final class AcceptCmd extends Cmd {
        private final boolean accept;

        AcceptCmd(boolean accept) {
            super(TpaModule.this.plugin, accept ? "tpaccept" : "tpdeny", accept ? "basics.tpaccept" : "basics.tpdeny",
                    accept ? "Accepts a teleport request." : "Denies a teleport request.",
                    accept ? new String[] {"tpyes"} : new String[] {"tpno"});
            this.accept = accept;
        }

        @Override
        protected void run(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            Player target = requirePlayer(sender);
            if (target == null) {
                return;
            }
            LinkedHashMap<UUID, Request> map = live(target.getUniqueId());
            Request request = pick(map, args.length > 0 ? args[0] : null);
            if (request == null) {
                msg.send(target, "tpa.none");
                return;
            }
            map.remove(request.requester);
            Player requester = Bukkit.getPlayer(request.requester);
            if (requester == null) {
                msg.send(target, "tpa.none");
                return;
            }
            if (!accept) {
                msg.send(target, "tpa.denied", p("name", requester.getName()));
                msg.send(requester, "tpa.denied-by", p("name", target.getName()));
                return;
            }
            Player mover = request.here ? target : requester;
            Player destination = request.here ? requester : target;
            if (!plugin.claimAllows(mover, destination.getLocation())) {
                if (mover != target) {
                    msg.send(target, "claims.tpa-blocked", p("name", mover.getName()));
                }
                return;
            }
            msg.send(target, "tpa.accepted", p("name", requester.getName()));
            msg.send(requester, "tpa.accepted-by", p("name", target.getName()));
            if (request.here) {
                plugin.teleports().teleport(target, requester.getLocation(), null);
            } else {
                plugin.teleports().teleport(requester, target.getLocation(), null);
            }
        }

        private @Nullable Request pick(LinkedHashMap<UUID, Request> map, @Nullable String name) {
            if (name == null) {
                Request last = null;
                for (Iterator<Request> it = map.values().iterator(); it.hasNext(); ) {
                    last = it.next();
                }
                return last;
            }
            Player p = Bukkit.getPlayerExact(name);
            return p == null ? null : map.get(p.getUniqueId());
        }

        @Override
        protected @NotNull Collection<String> complete(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            if (args.length != 1 || !(sender instanceof Player player)) {
                return List.of();
            }
            return filter(live(player.getUniqueId()).keySet().stream()
                    .map(Bukkit::getPlayer).filter(java.util.Objects::nonNull).map(Player::getName), args[0]);
        }
    }

    private final class RequestsCmd extends Cmd {
        RequestsCmd() {
            super(TpaModule.this.plugin, "tparequests", "basics.tpaccept", "Shows incoming teleport requests.", "tpalist");
        }

        @Override
        protected void run(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            Player player = requirePlayer(sender);
            if (player == null) {
                return;
            }
            List<Player> from = live(player.getUniqueId()).keySet().stream().map(Bukkit::getPlayer)
                    .filter(java.util.Objects::nonNull).toList();
            if (from.isEmpty()) {
                msg.send(player, "tpa.none");
                return;
            }
            dev.ninetwofive.basics.gui.PagedMenu.open(player, msg.get("gui.tpa-title", p("count", from.size())), from,
                    requester -> {
                        Request r = requests.getOrDefault(player.getUniqueId(), new LinkedHashMap<>()).get(requester.getUniqueId());
                        long left = r == null ? 0 : Math.max(0, (r.expiresAt - System.currentTimeMillis()) / 1000);
                        org.bukkit.inventory.ItemStack head = new org.bukkit.inventory.ItemStack(org.bukkit.Material.PLAYER_HEAD);
                        head.editMeta(org.bukkit.inventory.meta.SkullMeta.class, m -> m.setOwningPlayer(requester));
                        var icon = dev.ninetwofive.basics.gui.Menu.icon(org.bukkit.Material.PLAYER_HEAD,
                                msg.get("gui.tpa-name", p("name", requester.getName())),
                                msg.lore(r != null && r.here ? "gui.tpa-lore-here" : "gui.tpa-lore", p("seconds", left)));
                        head.editMeta(m -> {
                            m.displayName(icon.getItemMeta().displayName());
                            m.lore(icon.getItemMeta().lore());
                        });
                        return head;
                    },
                    (requester, click) -> {
                        player.closeInventory();
                        player.performCommand((click.isRightClick() ? "tpdeny " : "tpaccept ") + requester.getName());
                    }, 0);
        }
    }

    private final class CancelCmd extends Cmd {
        CancelCmd() {
            super(TpaModule.this.plugin, "tpacancel", "basics.tpa", "Cancels your outgoing teleport requests.");
        }

        @Override
        protected void run(@NotNull CommandSender sender, @NotNull String @NotNull [] args) {
            Player player = requirePlayer(sender);
            if (player == null) {
                return;
            }
            boolean any = false;
            for (var map : requests.values()) {
                any |= map.remove(player.getUniqueId()) != null;
            }
            msg.send(player, any ? "tpa.cancelled" : "tpa.none");
        }
    }
}
