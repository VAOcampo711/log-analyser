package com.vinceocampo.logs;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Optional;

public class LogParser {

    public Optional<LogEntry> parse(String line) {
        String[] parts = line.trim().split("\\s+");
        if (parts.length != 6) {
            return Optional.empty();
        }
        try {
            return Optional.of(new LogEntry(
                    Instant.parse(parts[0]),
                    parts[1],
                    parts[2],
                    parts[3],
                    Integer.parseInt(parts[4]),
                    Long.parseLong(parts[5])));
        } catch (DateTimeParseException | NumberFormatException e) {
            return Optional.empty();
        }
    }
}
