package com.vinceocampo.logs;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Optional;
import java.util.regex.Pattern;

public class LogParser {

    private static final Pattern WHITESPACE = Pattern.compile("\\s+");

    public Optional<LogEntry> parse(String line) {
        if (line == null) {
            return Optional.empty();
        }
        String trimmed = line.trim();
        if (trimmed.isEmpty()) {
            return Optional.empty();
        }
        String[] parts = WHITESPACE.split(trimmed, 7);
        if (parts.length != 6) {
            return Optional.empty();
        }
        try {
            int status = Integer.parseInt(parts[4]);
            long durationMs = Long.parseLong(parts[5]);
            if (status < 100 || status > 599 || durationMs < 0) {
                return Optional.empty();
            }
            return Optional.of(new LogEntry(
                    Instant.parse(parts[0]),
                    parts[1],
                    parts[2],
                    parts[3],
                    status,
                    durationMs));
        } catch (DateTimeParseException | NumberFormatException e) {
            return Optional.empty();
        }
    }
}
