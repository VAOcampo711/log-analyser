package com.vinceocampo.logs;

import com.vinceocampo.logs.LogAnalyser.PathLatency;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.stream.Collector;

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

    @Test
    void groupsPathsIgnoringQueryStrings() {
        List<LogEntry> entries = List.of(
                entry("/api/search?q=alpha", 200, 100),
                entry("/api/search?q=beta&page=2", 200, 300));

        assertEquals(List.of(new PathLatency("/api/search", 200.0)), analyse(entries, 3).slowestPaths());
    }

    @Test
    void doesNotOverflowWhenSummingExtremeDurations() {
        List<LogEntry> entries = List.of(
                entry("/huge", 200, Long.MAX_VALUE),
                entry("/huge", 200, Long.MAX_VALUE),
                entry("/fast", 200, 10));

        List<PathLatency> slowest = analyse(entries, 2).slowestPaths();
        assertEquals("/huge", slowest.getFirst().path());
        assertTrue(slowest.getFirst().averageDurationMs() > 0, "Average duration overflowed to negative");
        assertEquals((double) Long.MAX_VALUE, slowest.getFirst().averageDurationMs(), 1e3);
    }

    @Test
    void declaresUnorderedCharacteristicAndValidatesReportRecords() {
        assertTrue(analyser.collector(3).characteristics().contains(Collector.Characteristics.UNORDERED));

        assertThrows(NullPointerException.class, () -> new PathLatency(null, 10.0));
        assertThrows(IllegalArgumentException.class, () -> new PathLatency("  ", 10.0));
        assertThrows(IllegalArgumentException.class, () -> new PathLatency("/a", -1.0));
        assertThrows(IllegalArgumentException.class, () -> new PathLatency("/a", Double.NaN));

        List<PathLatency> mutableSlowest = new ArrayList<>(List.of(new PathLatency("/a", 10.0)));
        SortedMap<Instant, Long> mutableTraffic = new TreeMap<>(Map.of(Instant.parse("2026-10-08T09:00:00Z"), 1L));
        LogAnalyser.Report report = new LogAnalyser.Report(1L, 0.0, mutableSlowest, mutableTraffic);

        mutableSlowest.clear();
        mutableTraffic.clear();
        assertEquals(1, report.slowestPaths().size());
        assertEquals(1, report.trafficByHour().size());

        List<PathLatency> reportSlowest = report.slowestPaths();
        PathLatency extraPath = new PathLatency("/b", 20.0);
        assertThrows(UnsupportedOperationException.class, () -> reportSlowest.add(extraPath));
        SortedMap<Instant, Long> reportTraffic = report.trafficByHour();
        Instant extraHour = Instant.parse("2026-10-08T10:00:00Z");
        assertThrows(UnsupportedOperationException.class, () -> reportTraffic.put(extraHour, 2L));

        List<PathLatency> noPaths = List.of();
        SortedMap<Instant, Long> noTraffic = new TreeMap<>();
        assertThrows(IllegalArgumentException.class, () -> new LogAnalyser.Report(-1L, 0.0, noPaths, noTraffic));
        assertThrows(IllegalArgumentException.class, () -> new LogAnalyser.Report(1L, 1.5, noPaths, noTraffic));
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
