package dev.ninetwofive.basics.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.nio.file.Path;
import java.sql.ResultSet;
import java.sql.Statement;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DatabaseTest {

    @Test
    void queriesRunOffTheCallingThread(@TempDir Path dir) throws Exception {
        HikariConfig config = new HikariConfig();
        config.setJdbcUrl("jdbc:sqlite:" + dir.resolve("t.db"));
        config.setMaximumPoolSize(1);
        try (Database db = Database.of(new HikariDataSource(config), true)) {
            Thread caller = Thread.currentThread();
            Thread worker = db.supply(c -> Thread.currentThread()).get();
            assertNotEquals(caller, worker);

            db.run(c -> {
                try (Statement s = c.createStatement()) {
                    s.execute("CREATE TABLE t (v INTEGER)");
                    return s.executeUpdate("INSERT INTO t VALUES (42)");
                }
            }).get();
            int value = db.supply(c -> {
                try (Statement s = c.createStatement(); ResultSet rs = s.executeQuery("SELECT v FROM t")) {
                    rs.next();
                    return rs.getInt(1);
                }
            }).get();
            assertEquals(42, value);
        }
    }
}
