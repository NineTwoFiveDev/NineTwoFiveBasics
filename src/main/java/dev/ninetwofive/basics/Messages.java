package dev.ninetwofive.basics;

import java.io.File;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.NotNull;

/** MiniMessage strings from messages.yml. Missing keys fall back to the defaults bundled in the jar. */
public final class Messages {

    private static final MiniMessage MM = MiniMessage.miniMessage();
    private final Map<String, String> strings = new HashMap<>();
    private TagResolver prefix = TagResolver.empty();

    public void load(@NotNull Plugin plugin) {
        File file = new File(plugin.getDataFolder(), "messages.yml");
        if (!file.exists()) {
            plugin.saveResource("messages.yml", false);
        }
        YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
        var bundled = plugin.getResource("messages.yml");
        if (bundled != null) {
            try (Reader reader = new InputStreamReader(bundled, StandardCharsets.UTF_8)) {
                config.setDefaults(YamlConfiguration.loadConfiguration(reader));
            } catch (java.io.IOException ignored) {
                // Defaults are optional; the user's file still loads.
            }
        }
        strings.clear();
        for (String key : config.getKeys(true)) {
            if (config.isString(key)) {
                strings.put(key, config.getString(key));
            } else if (config.isList(key)) {
                strings.put(key, String.join("\n", config.getStringList(key)));
            }
        }
        prefix = Placeholder.parsed("prefix", strings.getOrDefault("prefix", ""));
    }

    public @NotNull Component get(@NotNull String key, @NotNull TagResolver... placeholders) {
        String raw = strings.get(key);
        if (raw == null) {
            return Component.text(key);
        }
        return MM.deserialize(raw, TagResolver.resolver(prefix, TagResolver.resolver(placeholders)));
    }

    /** One component per line, for item lore. */
    public @NotNull List<Component> lore(@NotNull String key, @NotNull TagResolver... placeholders) {
        String raw = strings.get(key);
        if (raw == null || raw.isEmpty()) {
            return List.of();
        }
        TagResolver all = TagResolver.resolver(prefix, TagResolver.resolver(placeholders));
        return java.util.Arrays.stream(raw.split("\n")).map(line -> MM.deserialize(line, all)).toList();
    }

    public void send(@NotNull Audience to, @NotNull String key, @NotNull TagResolver... placeholders) {
        String raw = strings.get(key);
        if (raw != null && raw.isEmpty()) {
            return; // An empty string in messages.yml turns that message off.
        }
        to.sendMessage(get(key, placeholders));
    }

    /** Parses free-form MiniMessage text from config (MOTD, rules, chat format). */
    public static @NotNull Component parse(@NotNull String raw, @NotNull TagResolver... placeholders) {
        return MM.deserialize(raw, placeholders);
    }

    public static @NotNull Component lines(@NotNull List<String> raw, @NotNull TagResolver... placeholders) {
        return MM.deserialize(String.join("\n", raw), placeholders);
    }

    /** Shorthand for an unparsed placeholder, so player input can never inject tags. */
    public static @NotNull TagResolver p(@NotNull String key, @NotNull Object value) {
        return Placeholder.unparsed(key, String.valueOf(value));
    }

    public static @NotNull TagResolver c(@NotNull String key, @NotNull Component value) {
        return Placeholder.component(key, value);
    }
}
