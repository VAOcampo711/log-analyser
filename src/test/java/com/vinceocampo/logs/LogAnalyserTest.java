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
    void reportIsEmptyForNoEntries() {
        LogAnalyser.Report report = analyse(List.of(), 3);

        assertEquals(0L, report.entries());
        assertEquals(0.0, report.errorRate());
        assertEquals(List.of(), report.slowestPaths());
        assertTrue(report.trafficByHour().isEmpty());
    }

    @Test
    void errorRateIsTheShareOfServerErrors() {
        List<LogEntry> entries = List.of(
                entry("/a", 200, 10),
                entry("/a", 200, 10),
                entry("/a", 429, 10),
                entry("/a", 500, 10));

        assertEquals(0.25, analyse(entries, 3).errorRate());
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
                analyse(entries, 3).slowestPaths());
    }

    @Test
    void slowestPathsBreaksTiesDeterministicallyByPath() {
        List<LogEntry> entries = List.of(
                entry("/zebra", 200, 200),
                entry("/alpha", 200, 200),
                entry("/middle", 200, 200));

        assertEquals(
                List.of(new PathLatency("/alpha", 200.0), new PathLatency("/middle", 200.0)),
                analyse(entries, 2).slowestPaths());
    }

    @Test
    void slowestPathsValidatesAndRespectsLimit() {
        List<LogEntry> entries = List.of(
                entry("/fast", 200, 10),
                entry("/slow", 200, 300));

        assertEquals(List.of(new PathLatency("/slow", 300.0)), analyse(entries, 1).slowestPaths());
        assertEquals(List.of(), analyse(entries, 0).slowestPaths());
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
                List.copyOf(analyse(entries, 3).trafficByHour().entrySet()));
    }

    @Test
    void mergesPartialResultsFromAParallelStream() {
        List<LogEntry> entries = List.of(
                new LogEntry(Instant.parse("2026-10-08T09:15:00Z"), "INFO", "GET", "/a", 200, 100),
                new LogEntry(Instant.parse("2026-10-08T09:45:00Z"), "ERROR", "POST", "/a", 502, 300),
                new LogEntry(Instant.parse("2026-10-08T10:05:00Z"), "INFO", "GET", "/b", 200, 50),
                new LogEntry(Instant.parse("2026-10-08T10:10:00Z"), "INFO", "GET", "/b", 200, 70));

        LogAnalyser.Report report = entries.parallelStream().collect(analyser.collector(3));

        assertEquals(4L, report.entries());
        assertEquals(0.25, report.errorRate());
        assertEquals(List.of(new PathLatency("/a", 200.0), new PathLatency("/b", 60.0)), report.slowestPaths());
        assertEquals(
                Map.of(Instant.parse("2026-10-08T09:00:00Z"), 2L, Instant.parse("2026-10-08T10:00:00Z"), 2L),
                report.trafficByHour());
    }

    private LogAnalyser.Report analyse(List<LogEntry> entries, int slowestLimit) {
        return entries.stream().collect(analyser.collector(slowestLimit));
    }

    private static LogEntry entry(String path, int status, long durationMs) {
        return new LogEntry(Instant.parse("2026-10-08T09:15:00Z"), "INFO", "GET", path, status, durationMs);
    }

    private static LogEntry entryAt(String timestamp) {
        return new LogEntry(Instant.parse(timestamp), "INFO", "GET", "/a", 200, 10);
    }
}
