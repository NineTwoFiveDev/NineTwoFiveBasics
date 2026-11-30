package dev.ninetwofive.basics.util;

import java.time.Duration;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/** Parses and formats short durations such as {@code 1d12h}, {@code 30m} or {@code 2w}. */
public final class Durations {

    private static final Pattern PART = Pattern.compile("(\\d+)([smhdw])");

    private Durations() {
    }

    /** Returns null when the text is not a valid duration. */
    public static @Nullable Duration parse(@NotNull String text) {
        String s = text.toLowerCase(java.util.Locale.ROOT);
        if (s.isEmpty()) {
            return null;
        }
        Matcher m = PART.matcher(s);
        long seconds = 0;
        int end = 0;
        while (m.find()) {
            if (m.start() != end) {
                return null;
            }
            end = m.end();
            long n;
            try {
                n = Long.parseLong(m.group(1));
            } catch (NumberFormatException e) {
                return null;
            }
            long unit = switch (m.group(2).charAt(0)) {
                case 's' -> 1;
                case 'm' -> 60;
                case 'h' -> 3600;
                case 'd' -> 86400;
                default -> 604800;
            };
            try {
                seconds = Math.addExact(seconds, Math.multiplyExact(n, unit));
            } catch (ArithmeticException e) {
                return null;
            }
        }
        if (end != s.length() || seconds <= 0) {
            return null;
        }
        return Duration.ofSeconds(seconds);
    }

    public static @NotNull String format(@NotNull Duration duration) {
        long total = Math.max(0, duration.toSeconds());
        if (total == 0) {
            return "0s";
        }
        long d = total / 86400, h = total % 86400 / 3600, m = total % 3600 / 60, s = total % 60;
        StringBuilder out = new StringBuilder();
        if (d > 0) out.append(d).append("d ");
        if (h > 0) out.append(h).append("h ");
        if (m > 0) out.append(m).append("m ");
        if (s > 0 && d == 0) out.append(s).append("s ");
        return out.toString().trim();
    }
}
