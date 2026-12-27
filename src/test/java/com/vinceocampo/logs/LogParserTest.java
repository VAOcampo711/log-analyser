package com.vinceocampo.logs;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class LogParserTest {

    private final LogParser parser = new LogParser();

    @Test
    void parsesAllFieldsOfAValidLine() {
        Optional<LogEntry> entry =
                parser.parse("2026-10-08T09:15:09Z ERROR POST /api/companies 500 941");

        LogEntry expected = new LogEntry(
                Instant.parse("2026-10-08T09:15:09Z"),
                "ERROR",
                "POST",
                "/api/companies",
                500,
                941L);
        assertEquals(Optional.of(expected), entry);
        assertTrue(entry.orElseThrow().isError());
    }

    @Test
    void trimsAndSplitsRunsOfWhitespaceIncludingUnicodeSpaces() {
        Optional<LogEntry> entry =
                parser.parse("  \u30002026-10-08T09:15:02Z\u2000INFO\tGET   /api/companies  200   0\u3000  ");

        assertTrue(entry.isPresent());
        assertEquals("INFO", entry.get().level());
        assertEquals("GET", entry.get().method());
        assertEquals(0L, entry.get().durationMs());
        assertFalse(entry.get().isError());

        // Unicode space between timestamp and GET is treated as whitespace (5 tokens), never crashing LogEntry
        assertTrue(parser.parse("2026-10-08T09:15:02Z \u3000 GET /api/companies 200 123").isEmpty());
        assertTrue(parser.parse("\u3000\u2000").isEmpty());
    }

    @Test
    void stripsQueryStringFromPathAndRejectsEmptyPath() {
        LogEntry entry = parser.parse("2026-10-08T09:16:11Z INFO GET /api/search?q=acme&page=2 200 312")
                .orElseThrow();

        assertEquals("/api/search", entry.path());
        assertTrue(parser.parse("2026-10-08T09:16:11Z INFO GET ?q=acme 200 312").isEmpty());
    }

    @Test
    void returnsEmptyForNullBlankOrWrongTokenCount() {
        assertTrue(parser.parse(null).isEmpty());
        assertTrue(parser.parse("").isEmpty());
        assertTrue(parser.parse("   \t  ").isEmpty());
        assertTrue(parser.parse("not a log line").isEmpty());
        assertTrue(parser.parse("2026-10-08T09:15:09Z ERROR POST /api/companies 500 941 extra").isEmpty());
    }

    @Test
    void returnsEmptyForInvalidTimestampOrNumbers() {
        assertTrue(parser.parse("not-a-timestamp INFO GET /api/companies 200 10").isEmpty());
        assertTrue(parser.parse("2026-10-08T09:15:09Z INFO GET /api/companies ok 10").isEmpty());
        assertTrue(parser.parse("2026-10-08T09:15:09Z INFO GET /api/companies 200 slow").isEmpty());
    }

    @Test
    void enforcesValidHttpStatusRangeAndNonNegativeDuration() {
        assertTrue(parser.parse("2026-10-08T09:15:09Z INFO GET /a 99 10").isEmpty());
        assertTrue(parser.parse("2026-10-08T09:15:09Z INFO GET /a 0 10").isEmpty());
        assertTrue(parser.parse("2026-10-08T09:15:09Z INFO GET /a -200 10").isEmpty());
        assertTrue(parser.parse("2026-10-08T09:15:09Z INFO GET /a 600 10").isEmpty());
        assertTrue(parser.parse("2026-10-08T09:15:09Z INFO GET /a 9999 10").isEmpty());
        assertTrue(parser.parse("2026-10-08T09:15:09Z INFO GET /a 200 -1").isEmpty());

        LogEntry status499 = parser.parse("2026-10-08T09:15:09Z WARN GET /a 499 10").orElseThrow();
        LogEntry status500 = parser.parse("2026-10-08T09:15:09Z ERROR GET /a 500 10").orElseThrow();
        LogEntry status599 = parser.parse("2026-10-08T09:15:09Z ERROR GET /a 599 10").orElseThrow();
        assertFalse(status499.isError());
        assertTrue(status500.isError());
        assertTrue(status599.isError());
    }

    @Test
    void logEntryRecordValidatesComponents() {
        Instant now = Instant.parse("2026-10-08T09:15:09Z");
        assertThrows(NullPointerException.class, () -> new LogEntry(null, "INFO", "GET", "/a", 200, 10));
        assertThrows(IllegalArgumentException.class, () -> new LogEntry(now, " ", "GET", "/a", 200, 10));
        assertThrows(IllegalArgumentException.class, () -> new LogEntry(now, "INFO", "GET", "/a", 99, 10));
        assertThrows(IllegalArgumentException.class, () -> new LogEntry(now, "INFO", "GET", "/a", 600, 10));
        assertThrows(IllegalArgumentException.class, () -> new LogEntry(now, "INFO", "GET", "/a", 200, -5));
    }
}
