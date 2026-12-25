package com.vinceocampo.logs;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

public class LogAnalyser {

    public double errorRate(List<LogEntry> entries) {
        if (entries.isEmpty()) {
            return 0.0;
        }
        long errors = entries.stream().filter(LogEntry::isError).count();
        return (double) errors / entries.size();
    }

    public Map<String, Double> averageDurationByPath(List<LogEntry> entries) {
        return entries.stream()
                .collect(Collectors.groupingBy(LogEntry::path,
                        Collectors.averagingLong(LogEntry::durationMs)));
    }

    public List<Map.Entry<String, Double>> slowestPaths(List<LogEntry> entries, int limit) {
        return averageDurationByPath(entries).entrySet().stream()
                .sorted(Map.Entry.<String, Double>comparingByValue().reversed())
                .limit(limit)
                .toList();
    }
}
