package com.vinceocampo.logs;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class LogAnalyserTest {

    private final LogAnalyser analyser = new LogAnalyser();

    @Test
    void errorRateIsZeroForAnEmptyList() {
        assertEquals(0.0, analyser.errorRate(List.of()));
    }

    @Test
    void errorRateIsTheShareOfServerErrors() {
        List<LogEntry> entries = List.of(
                entry("/a", 200, 10),
                entry("/a", 200, 10),
                entry("/a", 429, 10),
                entry("/a", 500, 10));

        assertEquals(0.25, analyser.errorRate(entries));
    }

    @Test
    void slowestPathsReturnsTheSlowestAverageFirst() {
        List<LogEntry> entries = List.of(
                entry("/fast", 200, 10),
                entry("/slow", 200, 300),
                entry("/slow", 200, 500),
                entry("/medium", 200, 100));

        assertEquals(
                List.of(Map.entry("/slow", 400.0), Map.entry("/medium", 100.0), Map.entry("/fast", 10.0)),
                analyser.slowestPaths(entries, 3));
    }

    @Test
    void slowestPathsStopsAtTheLimit() {
        List<LogEntry> entries = List.of(
                entry("/fast", 200, 10),
                entry("/slow", 200, 300));

        assertEquals(List.of(Map.entry("/slow", 300.0)), analyser.slowestPaths(entries, 1));
    }

    @Test
    void trafficByHourCountsEntriesInHourOrder() {
        List<LogEntry> entries = List.of(
                entryAt("2026-10-08T10:00:00Z"),
                entryAt("2026-10-08T09:59:59Z"),
                entryAt("2026-10-08T09:00:00Z"));

        // Compared as lists because Map.equals ignores order
        assertEquals(
                List.of(Map.entry(Instant.parse("2026-10-08T09:00:00Z"), 2L),
                        Map.entry(Instant.parse("2026-10-08T10:00:00Z"), 1L)),
                List.copyOf(analyser.trafficByHour(entries).entrySet()));
    }

    private static LogEntry entry(String path, int status, long durationMs) {
        return new LogEntry(Instant.parse("2026-10-08T09:15:00Z"), "INFO", "GET", path, status, durationMs);
    }

    private static LogEntry entryAt(String timestamp) {
        return new LogEntry(Instant.parse(timestamp), "INFO", "GET", "/a", 200, 10);
    }
}
