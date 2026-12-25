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
    }

    @Test
    void rejectsBadUsage() {
        assertEquals(2, run());
        assertEquals(2, run("--top", "0", log));
        assertEquals(2, run("--top", "lots", log));
    }

    @Test
    void reportsAnUnreadableFileWithoutAStackTrace() {
        assertEquals(1, run(dir.resolve("missing.log").toString()));

        assertEquals(1, err.toString().lines().count(), err.toString());
        assertTrue(err.toString().contains("missing.log"), err.toString());
        assertEquals("", out.toString());
    }

    private int run(String... args) {
        return new CommandLine(new Main())
                .setOut(new PrintWriter(out, true))
                .setErr(new PrintWriter(err, true))
                .execute(args);
    }
}
