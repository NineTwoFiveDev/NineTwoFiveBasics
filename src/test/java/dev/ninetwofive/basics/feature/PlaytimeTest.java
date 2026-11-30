package dev.ninetwofive.basics.feature;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.List;
import java.util.UUID;
import dev.ninetwofive.basics.storage.Schema;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PlaytimeTest {

    @Test
    void milestoneAndRepeatingRewards() {
        var once = new PlaytimeModule.Reward("a", 3600, 0, BigDecimal.TEN, List.of(), "");
        var every = new PlaytimeModule.Reward("b", 0, 3600, BigDecimal.ONE, List.of(), "");
        assertEquals(0, once.earned(3599));
        assertEquals(1, once.earned(3600));
        assertEquals(1, once.earned(99999));
        assertEquals(0, every.earned(3599));
        assertEquals(3, every.earned(3 * 3600 + 5));
    }

    @Test
    void playtimeUpdatesAreAdditive(@TempDir Path dir) throws Exception {
        UUID id = UUID.randomUUID();
        try (Connection c = DriverManager.getConnection("jdbc:sqlite:" + dir.resolve("t.db"))) {
            Schema.create(c, true);
            PlaytimeModule.addPlaytime(c, id, 60, 50);
            PlaytimeModule.addPlaytime(c, id, 30, 0);
            try (Statement s = c.createStatement();
                 ResultSet rs = s.executeQuery("SELECT total_seconds, active_seconds FROM basics_playtime")) {
                rs.next();
                assertEquals(90, rs.getLong(1));
                assertEquals(50, rs.getLong(2));
            }
        }
    }
}
