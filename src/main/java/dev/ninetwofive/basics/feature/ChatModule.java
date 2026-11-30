package dev.ninetwofive.basics.feature;

import dev.ninetwofive.basics.BasicsPlugin;
import dev.ninetwofive.basics.Messages;
import dev.ninetwofive.basics.module.Module;
import dev.ninetwofive.basics.user.User;
import io.papermc.paper.chat.ChatRenderer;
import io.papermc.paper.event.player.AsyncChatEvent;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.Tag;
import net.kyori.adventure.text.minimessage.tag.resolver.ArgumentQueue;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.text.minimessage.tag.standard.StandardTags;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Chat format (replaces EssentialsX Chat). The format is parsed with MiniMessage and supports
 * {@code <prefix>}, {@code <suffix>}, {@code <name>}, {@code <displayname>}, {@code <world>}, {@code <message>} and
 * {@code <papi:placeholder_name>} when PlaceholderAPI is installed. Also enforces mutes and ignores.
 *
 * <p>Prefixes and suffixes come from NineTwoFivePermissions when it is installed. They are parsed once per player
 * and cached until NineTwoFivePermissions reports the player's data changed, or the player leaves. Text containing
 * {@code <} is read as MiniMessage, anything else as legacy {@code &} colour codes.</p>
 */
public final class ChatModule implements Module, Listener {

    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacyAmpersand();
    private static final MiniMessage PLAYER_FORMAT = MiniMessage.builder()
            .tags(TagResolver.resolver(StandardTags.color(), StandardTags.decorations(), StandardTags.gradient(),
                    StandardTags.rainbow(), StandardTags.reset()))
            .build();

    private final BasicsPlugin plugin;
    /** Parsed prefix and suffix per online player; filled on first chat, replaced on recalculation. */
    private final Map<UUID, Component[]> affixes = new ConcurrentHashMap<>();
    private boolean permissions;
    private boolean papi;
    private String format = "";
    private java.util.List<String> hover = java.util.List.of();

    public ChatModule(@NotNull BasicsPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public @NotNull String id() {
        return "chat";
    }

    @Override
    public void enable() {
        format = plugin.getConfig().getString("chat.format", "<prefix><name><suffix><gray>: <white><message>");
        hover = plugin.getConfig().getStringList("chat.hover");
        affixes.clear();
        permissions = PermissionsHook.enabled();
        PermissionsHook.onRecalculate(plugin, id(),
                (player, raw) -> affixes.put(player.getUniqueId(), new Component[] {affix(raw[0]), affix(raw[1])}));
        papi = Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI");
        plugin.listen(id(), this);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        affixes.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onChat(AsyncChatEvent event) {
        Player sender = event.getPlayer();
        User user = plugin.users().get(sender);
        if (user.isMuted()) {
            event.setCancelled(true);
            plugin.messages().send(sender, "mute.you-are-muted");
            return;
        }
        UUID id = sender.getUniqueId();
        if (!sender.hasPermission("basics.ignore.exempt")) {
            event.viewers().removeIf(a -> a instanceof Player p && p != sender && plugin.users().get(p).isIgnoring(id));
        }
        Component message = event.message();
        if (sender.hasPermission("basics.chat.format")) {
            message = PLAYER_FORMAT.deserialize(PlainTextComponentSerializer.plainText().serialize(message));
        }
        Component rendered = render(sender, message);
        event.renderer(ChatRenderer.viewerUnaware((source, displayName, msg) -> rendered));
    }

    private Component render(Player player, Component message) {
        Component[] affix = affixes(player);
        TagResolver common = commonTags(player);
        Component name = Component.text(player.getName());
        Component displayName = player.displayName();
        if (!hover.isEmpty()) {
            Component card = Messages.lines(hover, common, Messages.p("name", player.getName()));
            var click = net.kyori.adventure.text.event.ClickEvent.suggestCommand("/msg " + player.getName() + " ");
            name = name.hoverEvent(card).clickEvent(click);
            displayName = displayName.hoverEvent(card).clickEvent(click);
        }
        return Messages.parse(format, common,
                Messages.c("prefix", affix[0]),
                Messages.c("suffix", affix[1]),
                Messages.c("name", name),
                Messages.c("displayname", displayName),
                Messages.c("message", message));
    }

    private Component[] affixes(Player player) {
        if (!permissions) {
            return new Component[] {Component.empty(), Component.empty()};
        }
        return affixes.computeIfAbsent(player.getUniqueId(), id -> {
            String[] raw = PermissionsHook.prefixSuffix(player);
            return new Component[] {affix(raw[0]), affix(raw[1])};
        });
    }

    private static Component affix(String text) {
        if (text.isEmpty()) {
            return Component.empty();
        }
        return text.indexOf('<') >= 0 ? MiniMessage.miniMessage().deserialize(text) : LEGACY.deserialize(text);
    }

    /** Tags usable in both the chat format and the hover card. */
    private TagResolver commonTags(Player player) {
        long active = plugin.activePlaytime(player.getUniqueId());
        String firstJoin = java.time.format.DateTimeFormatter.ISO_LOCAL_DATE.format(java.time.Instant
                .ofEpochMilli(plugin.users().get(player).firstJoin()).atZone(java.time.ZoneId.systemDefault()));
        TagResolver.Builder tags = TagResolver.builder().resolvers(
                Messages.p("world", player.getWorld().getName()),
                Messages.p("ping", player.getPing()),
                Messages.p("first-join", firstJoin),
                Messages.p("playtime", active < 0 ? "?" : dev.ninetwofive.basics.util.Durations.format(java.time.Duration.ofSeconds(active))));
        if (papi) {
            tags.resolver(papiTag(player));
        }
        return tags.build();
    }

    private static TagResolver papiTag(Player player) {
        return TagResolver.resolver("papi", (ArgumentQueue args, net.kyori.adventure.text.minimessage.Context ctx) -> {
            String name = args.popOr("papi tag needs a placeholder name").value();
            String value = me.clip.placeholderapi.PlaceholderAPI.setPlaceholders(player, '%' + name + '%');
            return Tag.selfClosingInserting(LEGACY.deserialize(value.replace('§', '&')));
        });
    }
}
