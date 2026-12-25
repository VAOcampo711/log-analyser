package com.vinceocampo.logs;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

public class Main {

    public static void main(String[] args) throws IOException {
        if (args.length != 1) {
            System.err.println("Usage: log-analyser <path-to-log-file>");
            System.exit(1);
        }

        LogParser parser = new LogParser();
        List<LogEntry> entries;
        try (Stream<String> lines = Files.lines(Path.of(args[0]))) {
            entries = lines.map(parser::parse)
                    .flatMap(Optional::stream)
                    .toList();
        }

        LogAnalyser analyser = new LogAnalyser();
        System.out.printf("Entries:    %d%n", entries.size());
        System.out.printf("Error rate: %.1f%%%n", analyser.errorRate(entries) * 100);
        System.out.println("Slowest paths:");
        analyser.slowestPaths(entries, 3).forEach(e ->
                System.out.printf("  %-20s %.0f ms%n", e.getKey(), e.getValue()));
    }
}
