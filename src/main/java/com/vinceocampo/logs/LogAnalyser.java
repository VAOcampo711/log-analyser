package com.vinceocampo.logs;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.stream.Collector;

public class LogAnalyser {

    public record PathLatency(String path, double averageDurationMs) {
        public PathLatency {
            Objects.requireNonNull(path, "path");
            if (path.isBlank()) {
                throw new IllegalArgumentException("path must not be blank");
            }
            if (Double.isNaN(averageDurationMs) || averageDurationMs < 0.0) {
                throw new IllegalArgumentException("averageDurationMs must be non-negative: " + averageDurationMs);
            }
        }
    }

    public record Report(
            long entries,
            double errorRate,
            List<PathLatency> slowestPaths,
            SortedMap<Instant, Long> trafficByHour) {
        public Report {
            if (entries < 0) {
                throw new IllegalArgumentException("entries must not be negative: " + entries);
            }
            if (Double.isNaN(errorRate) || errorRate < 0.0 || errorRate > 1.0) {
                throw new IllegalArgumentException("errorRate must be between 0.0 and 1.0: " + errorRate);
            }
            Objects.requireNonNull(slowestPaths, "slowestPaths");
            Objects.requireNonNull(trafficByHour, "trafficByHour");
            slowestPaths = List.copyOf(slowestPaths);
            trafficByHour = Collections.unmodifiableSortedMap(new TreeMap<>(trafficByHour));
        }
    }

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
                acc -> acc.finish(slowestLimit),
                Collector.Characteristics.UNORDERED);
    }

    private static final class PathStats {
        long count;
        double sum;
        double compensation;

        void add(long durationMs) {
            count++;
            addCompensated((double) durationMs);
        }

        void merge(PathStats other) {
            count += other.count;
            addCompensated(other.sum);
            addCompensated(other.compensation);
        }

        private void addCompensated(double value) {
            double y = value - compensation;
            double t = sum + y;
            compensation = (t - sum) - y;
            sum = t;
        }

        double average() {
            return (sum + compensation) / count;
        }
    }

    private static final class Counter {
        long value;

        void increment() {
            value++;
        }

        void add(long delta) {
            value += delta;
        }
    }

    private static final class Accumulator {
        long entries;
        long errors;
        final Map<String, PathStats> pathStats = new HashMap<>();
        final Map<Instant, Counter> hourlyCounts = new HashMap<>();

        void add(LogEntry entry) {
            entries++;
            if (entry.isError()) {
                errors++;
            }
            String rawPath = entry.path();
            int queryStart = rawPath.indexOf('?');
            String path = queryStart > 0 ? rawPath.substring(0, queryStart) : rawPath;
            pathStats.computeIfAbsent(path, _ -> new PathStats()).add(entry.durationMs());
            hourlyCounts.computeIfAbsent(entry.timestamp().truncatedTo(ChronoUnit.HOURS), _ -> new Counter())
                    .increment();
        }

        Accumulator merge(Accumulator other) {
            entries += other.entries;
            errors += other.errors;
            other.pathStats.forEach((path, stats) ->
                    pathStats.computeIfAbsent(path, _ -> new PathStats()).merge(stats));
            other.hourlyCounts.forEach((hour, count) ->
                    hourlyCounts.computeIfAbsent(hour, _ -> new Counter()).add(count.value));
            return this;
        }

        Report finish(int slowestLimit) {
            double errorRate = entries == 0 ? 0.0 : (double) errors / entries;
            List<PathLatency> slowest = pathStats.entrySet().stream()
                    .map(e -> new PathLatency(e.getKey(), e.getValue().average()))
                    .sorted(BY_LATENCY_DESC_THEN_PATH)
                    .limit(slowestLimit)
                    .toList();
            TreeMap<Instant, Long> traffic = new TreeMap<>();
            hourlyCounts.forEach((hour, count) -> traffic.put(hour, count.value));
            return new Report(entries, errorRate, slowest, traffic);
        }
    }
}
