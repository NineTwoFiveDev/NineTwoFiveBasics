package dev.ninetwofive.basics.migrate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.ninetwofive.basics.util.Position;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class EssentialsImporterTest {

    private final EssentialsImporter importer = new EssentialsImporter(null);

    @Test
    void readsUserdata(@TempDir Path dir) throws Exception {
        Path userdata = Files.createDirectories(dir.resolve("userdata"));
        UUID id = UUID.randomUUID();
        UUID ignored = UUID.randomUUID();
        long future = System.currentTimeMillis() + 3_600_000;
        Files.writeString(userdata.resolve(id + ".yml"), """
                last-account-name: Steve
                socialspy: true
                muted: true
                mute-reason: spam
                ignore:
                - %s
                - notauuid
                timestamps:
                  login: 1000
                  logout: 2000
                  mute: %d
                  kits:
                    Starter: 1500
                homes:
                  Base:
                    world: 6b0a1f6e-0000-0000-0000-000000000000
                    world-name: world
                    x: 10.5
                    y: 64.0
                    z: -3.5
                    yaw: 90.0
                    pitch: 0.0
                  "bad name!":
                    world-name: world
                    x: 0
                    y: 0
                    z: 0
                """.formatted(ignored, future));
        Files.writeString(userdata.resolve("not-a-uuid.yml"), "last-account-name: Old\n");

        List<EssentialsImporter.ImportedPlayer> players = importer.readPlayers(userdata.toFile());
        assertEquals(1, players.size());
        var p = players.get(0);
        assertEquals("Steve", p.name());
        assertEquals(new Position("world", 10.5, 64, -3.5, 90f, 0f), p.homes().get("base"));
        assertEquals(1, p.homes().size());
        assertEquals(List.of(ignored), p.ignores());
        assertTrue(p.socialSpy());
        assertEquals(future, p.muteUntil());
        assertEquals("spam", p.muteReason());
        assertEquals(1500L, p.kitUsage().get("starter"));
        assertEquals(1000, p.firstJoin());
        assertEquals(2000, p.lastSeen());
    }

    @Test
    void readsWarpsAndSpawn(@TempDir Path dir) throws Exception {
        Path warps = Files.createDirectories(dir.resolve("warps"));
        Files.writeString(warps.resolve("shop.yml"), "name: Shop\nworld-name: world\nx: 1\ny: 2\nz: 3\nyaw: 0\npitch: 0\n");
        Files.writeString(dir.resolve("spawn.yml"), "spawns:\n  default:\n    world-name: lobby\n    x: 0\n    y: 100\n    z: 0\n    yaw: 0\n    pitch: 0\n");
        assertEquals(new Position("world", 1, 2, 3, 0, 0), importer.readWarps(warps.toFile()).get("shop"));
        assertEquals(new Position("lobby", 0, 100, 0, 0, 0), importer.readSpawn(new File(dir.toFile(), "spawn.yml")));
    }
}
