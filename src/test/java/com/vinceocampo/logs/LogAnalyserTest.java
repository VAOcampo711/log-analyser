package com.vinceocampo.logs;

import com.vinceocampo.logs.LogAnalyser.PathLatency;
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
                List.of(new PathLatency("/slow", 400.0), new PathLatency("/medium", 100.0), new PathLatency("/fast", 10.0)),
                analyser.slowestPaths(entries, 3));
    }

    @Test
    void slowestPathsBreaksTiesDeterministicallyByPath() {
        List<LogEntry> entries = List.of(
                entry("/zebra", 200, 200),
                entry("/alpha", 200, 200),
                entry("/middle", 200, 200));

        assertEquals(
                List.of(new PathLatency("/alpha", 200.0), new PathLatency("/middle", 200.0)),
                analyser.slowestPaths(entries, 2));
        assertEquals(
                List.of(new PathLatency("/alpha", 200.0), new PathLatency("/middle", 200.0)),
                entries.stream().collect(analyser.collector(2)).slowestPaths());
    }

    @Test
    void slowestPathsValidatesAndRespectsLimit() {
        List<LogEntry> entries = List.of(
                entry("/fast", 200, 10),
                entry("/slow", 200, 300));

        assertEquals(List.of(new PathLatency("/slow", 300.0)), analyser.slowestPaths(entries, 1));
        assertEquals(List.of(), analyser.slowestPaths(entries, 0));
        assertThrows(IllegalArgumentException.class, () -> analyser.slowestPaths(entries, -1));
        assertThrows(IllegalArgumentException.class, () -> analyser.collector(-1));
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

    @Test
    void singlePassCollectorMatchesIndividualAnalysesAndHandlesEmptyInput() {
        List<LogEntry> entries = List.of(
                new LogEntry(Instant.parse("2026-10-08T09:15:00Z"), "INFO", "GET", "/a", 200, 100),
                new LogEntry(Instant.parse("2026-10-08T09:45:00Z"), "ERROR", "POST", "/a", 502, 300),
                new LogEntry(Instant.parse("2026-10-08T10:05:00Z"), "INFO", "GET", "/b", 200, 50));

        LogAnalyser.Report report = entries.parallelStream().collect(analyser.collector(3));

        assertEquals(3L, report.entries());
        assertEquals(analyser.errorRate(entries), report.errorRate());
        assertEquals(analyser.slowestPaths(entries, 3), report.slowestPaths());
        assertEquals(List.copyOf(analyser.trafficByHour(entries).entrySet()),
                List.copyOf(report.trafficByHour().entrySet()));

        LogAnalyser.Report empty = List.<LogEntry>of().stream().collect(analyser.collector(3));
        assertEquals(0L, empty.entries());
        assertEquals(0.0, empty.errorRate());
        assertEquals(List.of(), empty.slowestPaths());
        assertTrue(empty.trafficByHour().isEmpty());
    }

    private static LogEntry entry(String path, int status, long durationMs) {
        return new LogEntry(Instant.parse("2026-10-08T09:15:00Z"), "INFO", "GET", path, status, durationMs);
    }

    private static LogEntry entryAt(String timestamp) {
        return new LogEntry(Instant.parse(timestamp), "INFO", "GET", "/a", 200, 10);
    }
}
