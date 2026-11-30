package dev.ninetwofive.basics.storage;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import org.jetbrains.annotations.NotNull;

/** Creates the tables. The SQL is portable between SQLite and MySQL; upserts use REPLACE INTO, which both support. */
public final class Schema {

    private Schema() {
    }

    public static void create(@NotNull Connection c, boolean sqlite) throws SQLException {
        try (Statement s = c.createStatement()) {
            s.execute("CREATE TABLE IF NOT EXISTS basics_players ("
                    + "uuid CHAR(36) NOT NULL PRIMARY KEY, name VARCHAR(16) NOT NULL, name_lower VARCHAR(16) NOT NULL, "
                    + "first_join BIGINT NOT NULL, last_seen BIGINT NOT NULL, social_spy TINYINT NOT NULL DEFAULT 0, "
                    + "mute_until BIGINT NOT NULL DEFAULT 0, mute_reason VARCHAR(255)"
                    + (sqlite ? ")" : ", INDEX idx_basics_players_name (name_lower))"));
            if (sqlite) {
                s.execute("CREATE INDEX IF NOT EXISTS idx_basics_players_name ON basics_players (name_lower)");
            }
            s.execute("CREATE TABLE IF NOT EXISTS basics_homes ("
                    + "uuid CHAR(36) NOT NULL, name VARCHAR(32) NOT NULL, world VARCHAR(64) NOT NULL, "
                    + "x DOUBLE NOT NULL, y DOUBLE NOT NULL, z DOUBLE NOT NULL, yaw FLOAT NOT NULL, pitch FLOAT NOT NULL, "
                    + "PRIMARY KEY (uuid, name))");
            s.execute("CREATE TABLE IF NOT EXISTS basics_locations ("
                    + "kind VARCHAR(16) NOT NULL, name VARCHAR(32) NOT NULL, world VARCHAR(64) NOT NULL, "
                    + "x DOUBLE NOT NULL, y DOUBLE NOT NULL, z DOUBLE NOT NULL, yaw FLOAT NOT NULL, pitch FLOAT NOT NULL, "
                    + "PRIMARY KEY (kind, name))");
            s.execute("CREATE TABLE IF NOT EXISTS basics_ignores ("
                    + "uuid CHAR(36) NOT NULL, ignored CHAR(36) NOT NULL, PRIMARY KEY (uuid, ignored))");
            s.execute("CREATE TABLE IF NOT EXISTS basics_kit_usage ("
                    + "uuid CHAR(36) NOT NULL, kit VARCHAR(32) NOT NULL, used_at BIGINT NOT NULL, PRIMARY KEY (uuid, kit))");
            String id = sqlite ? "id INTEGER PRIMARY KEY AUTOINCREMENT" : "id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY";
            s.execute("CREATE TABLE IF NOT EXISTS basics_history (" + id + ", "
                    + "uuid CHAR(36) NOT NULL, name VARCHAR(16) NOT NULL, kind VARCHAR(16) NOT NULL, reason VARCHAR(255), "
                    + "actor VARCHAR(36) NOT NULL, created BIGINT NOT NULL, expires BIGINT NOT NULL DEFAULT 0"
                    + (sqlite ? ")" : ", INDEX idx_basics_history_uuid (uuid))"));
            if (sqlite) {
                s.execute("CREATE INDEX IF NOT EXISTS idx_basics_history_uuid ON basics_history (uuid)");
            }
            s.execute("CREATE TABLE IF NOT EXISTS basics_claim_warps ("
                    + "owner CHAR(36) NOT NULL, name VARCHAR(32) NOT NULL, claim_id CHAR(36) NOT NULL, "
                    + "world VARCHAR(64) NOT NULL, x DOUBLE NOT NULL, y DOUBLE NOT NULL, z DOUBLE NOT NULL, "
                    + "yaw FLOAT NOT NULL, pitch FLOAT NOT NULL, is_public TINYINT NOT NULL DEFAULT 1, PRIMARY KEY (owner, name))");
            s.execute("CREATE TABLE IF NOT EXISTS basics_playtime ("
                    + "uuid CHAR(36) NOT NULL PRIMARY KEY, total_seconds BIGINT NOT NULL DEFAULT 0, "
                    + "active_seconds BIGINT NOT NULL DEFAULT 0)");
            s.execute("CREATE TABLE IF NOT EXISTS basics_playtime_rewards ("
                    + "uuid CHAR(36) NOT NULL, reward VARCHAR(32) NOT NULL, times BIGINT NOT NULL, PRIMARY KEY (uuid, reward))");
        }
    }
}
