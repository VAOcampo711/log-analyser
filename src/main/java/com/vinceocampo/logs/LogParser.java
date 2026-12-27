package com.vinceocampo.logs;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Optional;
import java.util.regex.Pattern;

public class LogParser {

    private static final Pattern WHITESPACE =
            Pattern.compile("\\s+", Pattern.UNICODE_CHARACTER_CLASS);

    public Optional<LogEntry> parse(String line) {
        if (line == null) {
            return Optional.empty();
        }
        String stripped = line.strip();
        if (stripped.isEmpty()) {
            return Optional.empty();
        }
        String[] parts = WHITESPACE.split(stripped, 7);
        if (parts.length != 6) {
            return Optional.empty();
        }
        String path = stripQuery(parts[3]);
        if (path.isEmpty()) {
            return Optional.empty();
        }
        try {
            return Optional.of(new LogEntry(
                    Instant.parse(parts[0]),
                    parts[1],
                    parts[2],
                    path,
                    Integer.parseInt(parts[4]),
                    Long.parseLong(parts[5])));
        } catch (DateTimeParseException | IllegalArgumentException _) {
            return Optional.empty();
        }
    }

    static String stripQuery(String path) {
        int queryStart = path.indexOf('?');
        return queryStart >= 0 ? path.substring(0, queryStart) : path;
    }
}
