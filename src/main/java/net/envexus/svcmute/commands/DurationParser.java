package net.envexus.svcmute.commands;

import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class DurationParser {
    private static final Pattern DURATION = Pattern.compile("([1-9][0-9]*)([smhdw])");

    private DurationParser() {
    }

    public static Optional<DurationSpec> parse(String input) {
        String normalized = input.toLowerCase(Locale.ROOT);
        if (normalized.equals("perm") || normalized.equals("permanent")) {
            return Optional.of(new DurationSpec(true, -1L, "Permanent"));
        }

        Matcher matcher = DURATION.matcher(normalized);
        if (!matcher.matches()) {
            return Optional.empty();
        }

        try {
            long amount = Long.parseLong(matcher.group(1));
            long millis = switch (matcher.group(2)) {
                case "s" -> TimeUnit.SECONDS.toMillis(amount);
                case "m" -> TimeUnit.MINUTES.toMillis(amount);
                case "h" -> TimeUnit.HOURS.toMillis(amount);
                case "d" -> TimeUnit.DAYS.toMillis(amount);
                case "w" -> Math.multiplyExact(TimeUnit.DAYS.toMillis(amount), 7L);
                default -> throw new IllegalArgumentException("Unsupported duration unit");
            };
            if (millis <= 0L) {
                return Optional.empty();
            }
            return Optional.of(new DurationSpec(false, millis, normalized));
        } catch (ArithmeticException | NumberFormatException exception) {
            return Optional.empty();
        }
    }

    public record DurationSpec(boolean permanent, long durationMillis, String display) {
        public long unmuteTime(long now) {
            return permanent ? -1L : Math.addExact(now, durationMillis);
        }
    }
}

