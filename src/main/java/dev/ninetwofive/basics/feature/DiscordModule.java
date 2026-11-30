package dev.ninetwofive.basics.feature;

import dev.ninetwofive.basics.BasicsPlugin;
import dev.ninetwofive.basics.module.Module;
import dev.ninetwofive.basics.storage.History;
import dev.ninetwofive.basics.util.Durations;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.logging.Level;
import org.jetbrains.annotations.NotNull;

/**
 * Posts staff actions to a Discord webhook. Requests go out on a single background thread, one at a time, so a
 * burst of punishments can't flood Discord or block the server.
 */
public final class DiscordModule implements Module {

    private final BasicsPlugin plugin;
    private HttpClient client;
    private java.util.concurrent.ExecutorService executor;
    private URI webhook;
    private final Set<History.Kind> kinds = EnumSet.noneOf(History.Kind.class);

    public DiscordModule(@NotNull BasicsPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public @NotNull String id() {
        return "discord";
    }

    @Override
    public void enable() {
        String url = plugin.getConfig().getString("discord.webhook-url", "");
        if (url.isBlank()) {
            return; // module on but not configured: costs nothing
        }
        if (!url.startsWith("https://discord.com/api/webhooks/") && !url.startsWith("https://discordapp.com/api/webhooks/")) {
            plugin.getLogger().warning("discord.webhook-url doesn't look like a Discord webhook URL; Discord logging is off.");
            return;
        }
        webhook = URI.create(url);
        for (String k : plugin.getConfig().getStringList("discord.log")) {
            try {
                kinds.add(History.Kind.valueOf(k.toUpperCase(Locale.ROOT)));
            } catch (IllegalArgumentException e) {
                plugin.getLogger().warning("discord.log: unknown entry " + k);
            }
        }
        executor = Executors.newSingleThreadExecutor(Thread.ofPlatform().name("Basics-Discord").daemon().factory());
        client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
        plugin.history().listen(this::onEntry);
    }

    @Override
    public void disable() {
        if (executor != null) {
            executor.shutdown();
        }
    }

    private void onEntry(History.Entry e) {
        if (!kinds.contains(e.kind())) {
            return;
        }
        String length = e.expires() == 0 ? "" : " (" + Durations.format(Duration.ofMillis(e.expires() - e.created())) + ")";
        String title = e.kind().name().charAt(0) + e.kind().name().substring(1).toLowerCase(Locale.ROOT) + ": " + e.name() + length;
        String body = "{\"allowed_mentions\":{\"parse\":[]},\"embeds\":[{\"title\":" + json(title)
                + ",\"description\":" + json(e.reason() == null ? "" : e.reason())
                + ",\"color\":" + color(e.kind())
                + ",\"footer\":{\"text\":" + json("by " + e.actor()) + "}"
                + ",\"timestamp\":" + json(java.time.Instant.ofEpochMilli(e.created()).toString()) + "}]}";
        executor.execute(() -> send(body));
    }

    private void send(String body) {
        try {
            HttpResponse<Void> response = client.send(HttpRequest.newBuilder(webhook)
                    .timeout(Duration.ofSeconds(10))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.discarding());
            if (response.statusCode() == 429) {
                Thread.sleep(2000); // rate limited: wait and try once more
                client.send(HttpRequest.newBuilder(webhook).header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.discarding());
            } else if (response.statusCode() >= 300) {
                plugin.getLogger().warning("Discord webhook returned HTTP " + response.statusCode());
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Discord webhook failed: " + e.getMessage());
        }
    }

    static int color(History.Kind kind) {
        return switch (kind) {
            case BAN, TEMPBAN -> 0xE53935;
            case MUTE, TEMPMUTE, KICK -> 0xFB8C00;
            case WARN -> 0xFDD835;
            case UNBAN, UNMUTE -> 0x43A047;
            case NOTE -> 0x757575;
        };
    }

    static String json(String s) {
        StringBuilder out = new StringBuilder("\"");
        for (char c : s.toCharArray()) {
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> {
                    if (c < 0x20) {
                        out.append(String.format("\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
                }
            }
        }
        return out.append('"').toString();
    }
}
