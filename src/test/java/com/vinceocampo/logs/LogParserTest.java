package com.vinceocampo.logs;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class LogParserTest {

    private final LogParser parser = new LogParser();

    @Test
    void parsesAValidLine() {
        Optional<LogEntry> entry =
                parser.parse("2026-10-08T09:15:09Z ERROR POST /api/companies 500 941");

        assertTrue(entry.isPresent());
        assertEquals(Instant.parse("2026-10-08T09:15:09Z"), entry.get().timestamp());
        assertEquals("/api/companies", entry.get().path());
        assertEquals(500, entry.get().status());
        assertTrue(entry.get().isError());
    }

    @Test
    void returnsEmptyForMalformedLines() {
        assertTrue(parser.parse("not a log line").isEmpty());
        assertTrue(parser.parse("").isEmpty());
    }
}
