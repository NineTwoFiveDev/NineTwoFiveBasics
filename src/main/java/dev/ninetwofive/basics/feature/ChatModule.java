package dev.ninetwofive.basics.feature;

import dev.ninetwofive.basics.BasicsPlugin;
import dev.ninetwofive.basics.Messages;
import dev.ninetwofive.basics.module.Module;
import dev.ninetwofive.basics.user.User;
import io.papermc.paper.chat.ChatRenderer;
import io.papermc.paper.event.player.AsyncChatEvent;
import java.util.UUID;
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
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Chat format (replaces EssentialsX Chat). The format is parsed with MiniMessage and supports
 * {@code <prefix>}, {@code <suffix>}, {@code <name>}, {@code <displayname>}, {@code <world>}, {@code <message>} and
 * {@code <papi:placeholder_name>} when PlaceholderAPI is installed. Also enforces mutes and ignores.
 */
public final class ChatModule implements Module, Listener {

    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacyAmpersand();
    private static final MiniMessage PLAYER_FORMAT = MiniMessage.builder()
            .tags(TagResolver.resolver(StandardTags.color(), StandardTags.decorations(), StandardTags.gradient(),
                    StandardTags.rainbow(), StandardTags.reset()))
            .build();

    private final BasicsPlugin plugin;
    private @Nullable LuckPermsMeta luckPerms;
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
        if (Bukkit.getPluginManager().isPluginEnabled("LuckPerms")) {
            luckPerms = LuckPermsMeta.create();
        }
        papi = Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI");
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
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
        String prefix = "";
        String suffix = "";
        if (luckPerms != null) {
            prefix = luckPerms.prefix(player);
            suffix = luckPerms.suffix(player);
        }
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
                Messages.c("prefix", LEGACY.deserialize(prefix)),
                Messages.c("suffix", LEGACY.deserialize(suffix)),
                Messages.c("name", name),
                Messages.c("displayname", displayName),
                Messages.c("message", message));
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
