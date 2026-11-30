package dev.ninetwofive.basics.feature;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import dev.ninetwofive.basics.storage.History;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import org.bukkit.Material;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class StaffTest {

    @Test
    void presetCommands() {
        assertEquals("tempmute Bob 30m Spamming", new StaffModule.Preset("s", Material.PAPER, "", "mute", "30m", "Spamming").command("Bob"));
        assertEquals("mute Bob Spamming", new StaffModule.Preset("s", Material.PAPER, "", "mute", "", "Spamming").command("Bob"));
        assertEquals("ban Bob Cheating", new StaffModule.Preset("c", Material.PAPER, "", "ban", "", "Cheating").command("Bob"));
        assertEquals("warn Bob Be nice", new StaffModule.Preset("w", Material.PAPER, "", "warn", "", "Be nice").command("Bob"));
    }

    @Test
    void jsonEscaping() {
        assertEquals("\"a\\\"b\\\\c\\nd\\u0001\"", DiscordModule.json("a\"b\\c\nd\u0001"));
    }

    @Test
    void historyRoundTrip(@TempDir Path dir) throws Exception {
        HikariConfig config = new HikariConfig();
        config.setJdbcUrl("jdbc:sqlite:" + dir.resolve("h.db"));
        config.setMaximumPoolSize(1);
        Method of = dev.ninetwofive.basics.storage.Database.class.getDeclaredMethod("of", HikariDataSource.class, boolean.class);
        of.setAccessible(true);
        try (var db = (dev.ninetwofive.basics.storage.Database) of.invoke(null, new HikariDataSource(config), true)) {
            db.run(c -> {
                dev.ninetwofive.basics.storage.Schema.create(c, true);
                return null;
            }).join();
            History history = new History(db);
            UUID id = UUID.randomUUID();
            history.record(id, "Bob", History.Kind.WARN, "first", "Mod", 0);
            history.record(id, "Bob", History.Kind.NOTE, "watch him", "Mod", 0);
            history.record(UUID.randomUUID(), "Other", History.Kind.BAN, "x", "Mod", 0);
            List<History.Entry> all = history.list(id, 10).join();
            assertEquals(2, all.size());
            List<History.Entry> notes = history.list(id, 10, History.Kind.NOTE).join();
            assertEquals(1, notes.size());
            long warnId = all.stream().filter(e -> e.kind() == History.Kind.WARN).findFirst().orElseThrow().id();
            assertEquals(false, history.deleteNote(warnId).join(), "only notes can be deleted");
            assertEquals(true, history.deleteNote(notes.get(0).id()).join());
            assertEquals(1, history.list(id, 10).join().size());
        }
    }
}
