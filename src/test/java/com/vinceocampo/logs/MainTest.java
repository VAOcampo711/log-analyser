package com.vinceocampo.logs;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import picocli.CommandLine;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;
import java.util.stream.Collector;

import static org.junit.jupiter.api.Assertions.*;

class MainTest {

    @TempDir
    Path dir;

    private final StringWriter out = new StringWriter();
    private final StringWriter err = new StringWriter();
    private String log;

    @BeforeEach
    void writeLog() throws IOException {
        log = Files.writeString(dir.resolve("app.log"), """
                2026-10-08T09:00:00Z INFO GET /fast 200 10
                2026-10-08T09:30:00Z INFO GET /medium 200 100
                2026-10-08T10:00:00Z ERROR GET /slow 500 900
                """).toString();
    }

    @Test
    void printsCompleteFormattedReport() {
        assertEquals(0, run(log));

        String expected = String.join(System.lineSeparator(),
                "Entries:    3",
                "Error rate: 33.3%",
                "Slowest paths:",
                "  /slow                900 ms",
                "  /medium              100 ms",
                "  /fast                10 ms",
                "Traffic by hour:",
                "  2026-10-08T09:00:00Z 2",
                "  2026-10-08T10:00:00Z 1") + System.lineSeparator();
        assertEquals(expected, out.toString());
        assertEquals("", err.toString());
    }

    @Test
    void reportsOnEveryFileTogether() {
        assertEquals(0, run(log, log));

        assertTrue(out.toString().contains("Entries:    6"), out.toString());
    }

    @Test
    void topLimitsTheSlowestPaths() {
        assertEquals(0, run("--top", "1", log));

        assertTrue(out.toString().contains("/slow"), out.toString());
        assertFalse(out.toString().contains("/medium"), out.toString());
    }

    @Test
    void levelKeepsOnlyMatchingEntriesInAnyCase() {
        assertEquals(0, run("--level", "error", log));

        assertTrue(out.toString().contains("Entries:    1"), out.toString());
        assertFalse(out.toString().contains("/fast"), out.toString());
        assertEquals("", err.toString());
    }

    @Test
    void formatsDecimalDotRegardlessOfDefaultLocale() {
        Locale previous = Locale.getDefault();
        try {
            Locale.setDefault(Locale.GERMANY);
            assertEquals(0, run(log));
            assertTrue(out.toString().contains("Error rate: 33.3%"), out.toString());
        } finally {
            Locale.setDefault(previous);
        }
    }

    @Test
    void alignsSlowestPathColumnForPathsLongerThanTwentyCharacters() throws IOException {
        Path longPaths = Files.writeString(dir.resolve("long.log"), """
                2026-10-08T09:00:00Z INFO GET /api/v1/organizations/42/members 200 250
                2026-10-08T09:01:00Z INFO GET /short 200 50
                """);

        assertEquals(0, run(longPaths.toString()));

        assertTrue(out.toString().contains("  /api/v1/organizations/42/members 250 ms"), out.toString());
        assertTrue(out.toString().contains("  /short                           50 ms"), out.toString());
    }

    @Test
    void warnsOnStderrWhenNonEmptyFileContainsNoValidEntries() throws IOException {
        Path wrongFormat = Files.writeString(dir.resolve("wrong.log"), """
                {"msg": "json log line 1"}
                {"msg": "json log line 2"}

                """);

        assertEquals(0, run(wrongFormat.toString()));
        assertTrue(out.toString().contains("Entries:    0"), out.toString());
        assertTrue(err.toString().contains("Warning: skipped 2 malformed line(s)"), err.toString());

        // No format warning when valid entries exist in the file, even if --level matches none
        assertEquals(0, run("--level", "FATAL", log));
        assertTrue(out.toString().contains("Entries:    0"), out.toString());
        assertEquals("", err.toString());
    }

    @Test
    void warnsOnStderrWhenOnlySomeLinesAreSkipped() throws IOException {
        Path mixed = Files.writeString(dir.resolve("mixed.log"), """
                not a log line
                2026-10-08T09:00:00Z INFO GET /a 200 10

                another bad line
                """);

        assertEquals(0, run(mixed.toString()));
        assertTrue(out.toString().contains("Entries:    1"), out.toString());
        assertEquals("Warning: skipped 2 malformed line(s)" + System.lineSeparator(), err.toString());
    }

    @Test
    void breaksDownSkippedLinesByFileWhenAnalysingMultipleFiles() throws IOException {
        Path badOne = Files.writeString(dir.resolve("bad1.log"), """
                bad line 1
                bad line 2
                2026-10-08T09:00:00Z INFO GET /ok 200 10
                """);
        Path badTwo = Files.writeString(dir.resolve("bad2.log"), """
                bad line 3
                """);

        assertEquals(0, run(log, badOne.toString(), badTwo.toString()));
        assertTrue(out.toString().contains("Entries:    4"), out.toString());
        assertEquals(
                "Warning: skipped 3 malformed line(s) (" + badOne + ": 2, " + badTwo + ": 1)" + System.lineSeparator(),
                err.toString());
    }

    @Test
    void handlesInterruptionCleanlyAndRestoresInterruptFlag() {
        LogReader interruptingReader = new LogReader() {
            @Override
            public <A, R> CollectionResult<R> collect(
                    List<Path> files, Predicate<LogEntry> filter, Collector<LogEntry, A, R> collector)
                    throws InterruptedException {
                throw new InterruptedException("simulated interrupt");
            }
        };

        out.getBuffer().setLength(0);
        err.getBuffer().setLength(0);
        try {
            int exitCode = new CommandLine(new Main(interruptingReader))
                    .setOut(new PrintWriter(out, true))
                    .setErr(new PrintWriter(err, true))
                    .execute(log);

            assertEquals(130, exitCode);
            assertTrue(Thread.currentThread().isInterrupted());
            assertEquals("Interrupted while reading log files" + System.lineSeparator(), err.toString());
            assertEquals("", out.toString());
        } finally {
            Thread.interrupted(); // Clear interrupt flag for subsequent JUnit tests
        }
    }

    @Test
    void supportsHelpAndVersionOptions() {
        assertEquals(0, run("--help"));
        assertTrue(out.toString().contains("Usage: log-analyser"), out.toString());
        assertEquals("", err.toString());

        assertEquals(0, run("--version"));
        assertTrue(out.toString().startsWith("log-analyser "), out.toString());
        assertEquals("", err.toString());
    }

    @Test
    void rejectsBadUsage() {
        assertEquals(2, run());
        assertTrue(err.toString().contains("Missing required parameter"), err.toString());

        assertEquals(2, run("--top", "0", log));
        assertTrue(err.toString().contains("--top must be 1 or more"), err.toString());

        assertEquals(2, run("--top", "lots", log));
        assertTrue(err.toString().contains("'lots' is not an int"), err.toString());

        assertEquals(2, run("--level", "   ", log));
        assertTrue(err.toString().contains("--level must not be blank"), err.toString());
    }

    @Test
    void reportsAnUnreadableFileWithoutAStackTrace() {
        assertEquals(1, run(dir.resolve("missing.log").toString()));

        assertEquals(1, err.toString().lines().count(), err.toString());
        assertTrue(err.toString().contains("missing.log"), err.toString());
        assertEquals("", out.toString());
    }

    private int run(String... args) {
        out.getBuffer().setLength(0);
        err.getBuffer().setLength(0);
        return new CommandLine(new Main())
                .setOut(new PrintWriter(out, true))
                .setErr(new PrintWriter(err, true))
                .execute(args);
    }
}
