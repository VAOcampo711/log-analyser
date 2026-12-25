package com.vinceocampo.logs;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Random;

/** Writes a large log file covering one day, for timing the analyser. Not part of the tool itself. */
public class LogGenerator {

    private static final String[] METHODS = {"GET", "GET", "GET", "POST", "PUT"};
    private static final String[] PATHS = {"/api/companies", "/api/companies/42", "/api/search", "/api/users", "/api/reports"};

    public static void main(String[] args) throws IOException {
        if (args.length != 2) {
            System.err.println("Usage: LogGenerator <output-file> <line-count>");
            System.exit(1);
        }
        Path file = Path.of(args[0]);
        int lineCount;
        try {
            lineCount = Integer.parseInt(args[1]);
        } catch (NumberFormatException e) {
            System.err.println("Line count must be a positive integer: " + args[1]);
            System.exit(1);
            return;
        }
        if (lineCount < 1) {
            System.err.println("Line count must be 1 or more: " + lineCount);
            System.exit(1);
        }

        Path parent = file.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }

        Random random = new Random(42); // Fixed seed, so every run writes the same file
        Instant start = Instant.parse("2026-10-08T00:00:00Z");
        try (BufferedWriter writer = Files.newBufferedWriter(file)) {
            for (int i = 0; i < lineCount; i++) {
                Instant timestamp = start.plusSeconds(i * 86_400L / lineCount);
                int status = randomStatus(random);
                String level = status >= 500 ? "ERROR" : status >= 400 ? "WARN" : "INFO";
                String method = METHODS[random.nextInt(METHODS.length)];
                String path = PATHS[random.nextInt(PATHS.length)];
                int durationMs = 5 + random.nextInt(500);
                writer.write(timestamp + " " + level + " " + method + " " + path + " " + status + " " + durationMs + "\n");
            }
        }
        System.out.println("Wrote " + lineCount + " lines to " + file);
    }

    private static int randomStatus(Random random) {
        int roll = random.nextInt(100);
        if (roll < 2) {
            return 500;
        }
        return roll < 7 ? 404 : 200;
    }
}
