package dev.ninetwofive.basics;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

/** Every message key the code sends must exist in the bundled messages.yml. */
class MessageKeysTest {

    private static final Pattern SEND = Pattern.compile("(?:send|get|lore)\\([^\"()]*?\"([a-z-]+\\.[a-z-]+)\"");
    private static final Pattern TERNARY = Pattern.compile("\\? \"([a-z-]+\\.[a-z-]+)\" : \"([a-z-]+\\.[a-z-]+)\"");

    @Test
    void allKeysExist() throws IOException {
        YamlConfiguration yml;
        try (var in = getClass().getClassLoader().getResourceAsStream("messages.yml")) {
            yml = YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8));
        }
        Set<String> used = new TreeSet<>();
        try (Stream<Path> files = Files.walk(Path.of("src/main/java"))) {
            for (Path file : files.filter(f -> f.toString().endsWith(".java")).toList()) {
                String src = Files.readString(file);
                Matcher m = SEND.matcher(src);
                while (m.find()) {
                    used.add(m.group(1));
                }
                m = TERNARY.matcher(src);
                while (m.find()) {
                    used.add(m.group(1));
                    used.add(m.group(2));
                }
            }
        }
        // Keys built at runtime from command names.
        used.addAll(Set.of("heal.done", "heal.done-other", "feed.done", "feed.done-other"));
        used.removeIf(k -> k.startsWith("basics."));
        Set<String> missing = new TreeSet<>();
        for (String key : used) {
            if (!yml.isString(key) && !yml.isList(key)) {
                missing.add(key);
            }
        }
        assertTrue(used.size() > 50, "scanner found too few keys: " + used);
        assertTrue(missing.isEmpty(), "missing from messages.yml: " + missing);
    }
}
