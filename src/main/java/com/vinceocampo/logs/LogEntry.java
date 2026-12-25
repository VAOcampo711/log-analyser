package com.vinceocampo.logs;

import java.time.Instant;

public record LogEntry(Instant timestamp, String level, String method,
                       String path, int status, long durationMs) {

    public boolean isError() {
        return status >= 500;
    }
}
