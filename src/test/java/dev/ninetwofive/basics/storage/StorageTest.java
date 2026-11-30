package dev.ninetwofive.basics.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import dev.ninetwofive.basics.util.Position;
import java.nio.file.Path;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class StorageTest {

    private static Database open(Path dir) {
        HikariConfig config = new HikariConfig();
        config.setJdbcUrl("jdbc:sqlite:" + dir.resolve("data.db"));
        config.setMaximumPoolSize(1);
        Database db = Database.of(new HikariDataSource(config), true);
        db.run(c -> {
            Schema.create(c, true);
            Schema.create(c, true); // idempotent
            return null;
        }).join();
        return db;
    }

    @Test
    void locationsPersistAcrossReload(@TempDir Path dir) {
        Position spawn = new Position("world", 1.5, 64, -2.5, 90f, 0f);
        try (Database db = open(dir)) {
            LocationStore store = new LocationStore(db);
            store.load();
            store.set("warp", "Shop", spawn);
            store.set("warp", "mine", spawn);
            store.set("spawn", "default", spawn);
            assertTrue(store.delete("warp", "mine"));
            assertFalse(store.delete("warp", "mine"));
        }
        try (Database db = open(dir)) {
            LocationStore store = new LocationStore(db);
            store.load();
            assertEquals(spawn, store.get("warp", "shop"));
            assertEquals(spawn, store.get("spawn", "default"));
            assertNull(store.get("warp", "mine"));
            assertEquals(Set.of("shop"), store.names("warp"));
        }
    }
}
