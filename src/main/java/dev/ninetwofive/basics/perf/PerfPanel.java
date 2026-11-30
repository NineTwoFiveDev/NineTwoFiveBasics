package dev.ninetwofive.basics.perf;

import static dev.ninetwofive.basics.Messages.p;

import dev.ninetwofive.basics.BasicsPlugin;
import dev.ninetwofive.basics.gui.Menu;
import java.util.List;
import java.util.Locale;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;
import org.jetbrains.annotations.NotNull;

/** /basics perf: a live menu (players) or a table (console) of per-module timings. */
public final class PerfPanel {

    private PerfPanel() {
    }

    public static void show(@NotNull BasicsPlugin plugin, @NotNull CommandSender sender) {
        if (sender instanceof Player player) {
            openLive(plugin, player);
            return;
        }
        var msg = plugin.messages();
        msg.send(sender, "perf.header", p("tps", String.format(Locale.ROOT, "%.1f", Bukkit.getTPS()[0])),
                p("mspt", String.format(Locale.ROOT, "%.1f", Bukkit.getAverageTickTime())),
                p("minutes", (System.nanoTime() - plugin.timings().sinceNanos()) / 60_000_000_000L));
        for (Timings.Row r : plugin.timings().snapshot()) {
            msg.send(sender, "perf.line", p("name", r.name()), p("calls", r.calls()),
                    p("total", fmt(r.totalMs())), p("avg", fmt(r.avgMicros())), p("max", fmt(r.maxMs())),
                    p("pertick", String.format(Locale.ROOT, "%.3f", r.msPerTick())));
        }
    }

    private static String fmt(double v) {
        return String.format(Locale.ROOT, v >= 100 ? "%.0f" : "%.2f", v);
    }

    private static void openLive(BasicsPlugin plugin, Player player) {
        var msg = plugin.messages();
        Menu menu = new Menu(6, msg.get("perf.title"));
        menu.open(player);
        BukkitTask[] task = new BukkitTask[1];
        task[0] = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            if (player.getOpenInventory().getTopInventory() != menu.getInventory()) {
                task[0].cancel(); // panel closed: stop refreshing
                return;
            }
            fill(plugin, menu);
        }, 0, 20);
    }

    private static void fill(BasicsPlugin plugin, Menu menu) {
        var msg = plugin.messages();
        menu.getInventory().clear();
        double mspt = Bukkit.getAverageTickTime();
        menu.set(4, Menu.icon(mspt > 45 ? Material.RED_CONCRETE : mspt > 30 ? Material.YELLOW_CONCRETE : Material.LIME_CONCRETE,
                msg.get("perf.server-name"), msg.lore("perf.server-lore",
                        p("tps", String.format(Locale.ROOT, "%.1f", Bukkit.getTPS()[0])),
                        p("mspt", String.format(Locale.ROOT, "%.1f", mspt)),
                        p("minutes", (System.nanoTime() - plugin.timings().sinceNanos()) / 60_000_000_000L))), null);
        List<Timings.Row> rows = plugin.timings().snapshot();
        for (int i = 0; i < rows.size() && i < 36; i++) {
            Timings.Row r = rows.get(i);
            Material icon = r.name().startsWith("storage") ? Material.CHEST
                    : r.msPerTick() > 0.5 ? Material.RED_STAINED_GLASS_PANE
                    : r.msPerTick() > 0.1 ? Material.YELLOW_STAINED_GLASS_PANE : Material.LIME_STAINED_GLASS_PANE;
            menu.set(9 + i, Menu.icon(icon, msg.get("perf.module-name", p("name", r.name())), msg.lore("perf.module-lore",
                    p("calls", r.calls()), p("total", fmt(r.totalMs())), p("avg", fmt(r.avgMicros())), p("max", fmt(r.maxMs())),
                    p("pertick", String.format(Locale.ROOT, "%.3f", r.msPerTick())))), null);
        }
        menu.set(49, Menu.icon(Material.BARRIER, msg.get("perf.reset-name"), msg.lore("perf.reset-lore")),
                click -> plugin.timings().reset());
    }
}
