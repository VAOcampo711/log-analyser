package com.vinceocampo.logs;

import java.time.Instant;
import java.util.Objects;

public record LogEntry(Instant timestamp, String level, String method,
                       String path, int status, long durationMs) {

    public LogEntry {
        Objects.requireNonNull(timestamp, "timestamp");
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(method, "method");
        Objects.requireNonNull(path, "path");
        if (level.isBlank() || method.isBlank() || path.isBlank()) {
            throw new IllegalArgumentException("level, method and path must not be blank");
        }
        if (status < 100 || status > 599) {
            throw new IllegalArgumentException("HTTP status must be between 100 and 599: " + status);
        }
        if (durationMs < 0) {
            throw new IllegalArgumentException("durationMs must not be negative: " + durationMs);
        }
    }

    public boolean isError() {
        return status >= 500 && status <= 599;
    }
}
