package com.vinceocampo.logs;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.stream.Collector;

public class LogAnalyser {

    public record PathLatency(String path, double averageDurationMs) {}

    public record Report(
            long entries,
            double errorRate,
            List<PathLatency> slowestPaths,
            SortedMap<Instant, Long> trafficByHour) {}

    private static final Comparator<PathLatency> BY_LATENCY_DESC_THEN_PATH =
            Comparator.comparingDouble(PathLatency::averageDurationMs).reversed()
                    .thenComparing(PathLatency::path);

    /**
     * Builds the full report in one pass without keeping the entries. Memory grows with the number of distinct paths
     * and hours, not with the number of entries.
     */
    public Collector<LogEntry, ?, Report> collector(int slowestLimit) {
        if (slowestLimit < 0) {
            throw new IllegalArgumentException("slowestLimit must not be negative: " + slowestLimit);
        }
        return Collector.of(
                Accumulator::new,
                Accumulator::add,
                Accumulator::merge,
                acc -> acc.finish(slowestLimit));
    }

    private static final class PathStats {
        long count;
        long totalDurationMs;

        void add(long durationMs) {
            count++;
            totalDurationMs += durationMs;
        }

        void merge(PathStats other) {
            count += other.count;
            totalDurationMs += other.totalDurationMs;
        }

        double average() {
            return (double) totalDurationMs / count;
        }
    }

    private static final class Accumulator {
        long entries;
        long errors;
        final Map<String, PathStats> pathStats = new HashMap<>();
        final Map<Instant, Long> hourlyCounts = new HashMap<>();

        void add(LogEntry entry) {
            entries++;
            if (entry.isError()) {
                errors++;
            }
            pathStats.computeIfAbsent(entry.path(), _ -> new PathStats()).add(entry.durationMs());
            hourlyCounts.merge(entry.timestamp().truncatedTo(ChronoUnit.HOURS), 1L, Long::sum);
        }

        Accumulator merge(Accumulator other) {
            entries += other.entries;
            errors += other.errors;
            other.pathStats.forEach((path, stats) ->
                    pathStats.computeIfAbsent(path, _ -> new PathStats()).merge(stats));
            other.hourlyCounts.forEach((hour, count) ->
                    hourlyCounts.merge(hour, count, Long::sum));
            return this;
        }

        Report finish(int slowestLimit) {
            double errorRate = entries == 0 ? 0.0 : (double) errors / entries;
            List<PathLatency> slowest = pathStats.entrySet().stream()
                    .map(e -> new PathLatency(e.getKey(), e.getValue().average()))
                    .sorted(BY_LATENCY_DESC_THEN_PATH)
                    .limit(slowestLimit)
                    .toList();
            SortedMap<Instant, Long> traffic = Collections.unmodifiableSortedMap(new TreeMap<>(hourlyCounts));
            return new Report(entries, errorRate, slowest, traffic);
        }
    }
}
