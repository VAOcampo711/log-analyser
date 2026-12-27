package com.vinceocampo.logs;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

class LogReaderTest {

    @TempDir
    Path dir;

    private final LogReader reader = new LogReader();

    @Test
    void combinesFilesInTheOrderGiven() throws Exception {
        Path first = write("first.log", "2026-10-08T11:00:00Z INFO GET /first 200 10");
        Path second = write("second.log", "2026-10-08T09:00:00Z INFO GET /second 200 10");

        List<String> paths = readAll(List.of(first, second)).stream().map(LogEntry::path).toList();

        assertEquals(List.of("/first", "/second"), paths);
    }

    @Test
    void skipsMalformedLines() throws Exception {
        Path file = write("mixed.log", """
                not a log line
                2026-10-08T09:00:00Z INFO GET /a 200 10

                """);

        assertEquals(1, readAll(List.of(file)).size());
    }

    @Test
    void handlesEmptyFileListAndEmptyFile() throws Exception {
        Path empty = write("empty.log", "");

        assertEquals(List.of(), readAll(List.of()));
        assertEquals(List.of(), readAll(List.of(empty)));
    }

    @Test
    void namesTheFileItCouldNotRead() throws Exception {
        Path good = write("good.log", "2026-10-08T09:00:00Z INFO GET /a 200 10");
        Path missing = dir.resolve("missing.log");

        IOException e = assertThrows(IOException.class, () -> readAll(List.of(good, missing)));

        assertTrue(e.getMessage().contains("missing.log"), e.getMessage());
        assertFalse(e.getCause() instanceof IOException cause
                && cause.getMessage() != null
                && cause.getMessage().startsWith("Could not read"), "IOException should not be double-wrapped");
    }

    @Test
    void namesTheFileWhenItsContentIsNotText() throws Exception {
        Path binary = Files.write(dir.resolve("binary.log"), new byte[]{(byte) 0xff, (byte) 0xfe, '\n'});

        IOException e = assertThrows(IOException.class, () -> readAll(List.of(binary)));

        assertTrue(e.getMessage().contains("binary.log"), e.getMessage());
    }

    @Test
    void reportsClearDetailWhenPathIsADirectory() {
        IOException e = assertThrows(IOException.class, () -> readAll(List.of(dir)));

        assertTrue(e.getMessage().contains(dir.toString()), e.getMessage());
        assertTrue(e.getMessage().contains("Is a directory"), e.getMessage());
    }

    @Test
    void propagatesRuntimeExceptionsWithoutWrappingAsIOException() throws Exception {
        Path file = write("ok.log", "2026-10-08T09:00:00Z INFO GET /a 200 10");

        assertThrows(IllegalStateException.class, () ->
                reader.collect(List.of(file), _ -> {
                    throw new IllegalStateException("unexpected bug");
                }, Collectors.toList()));
    }

    @Test
    void streamsWithBoundedConcurrencyAndTracksParsedAndSkippedCounts() throws Exception {
        LogReader throttled = new LogReader(2);
        List<Path> files = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            files.add(write("part-" + i + ".log", """
                    2026-10-08T09:00:00Z INFO GET /info-%d 200 10
                    2026-10-08T09:01:00Z ERROR GET /err-%d 500 50
                    malformed line
                       
                    """.formatted(i, i)));
        }

        LogReader.CollectionResult<List<String>> collected = throttled.collect(
                files,
                entry -> entry.level().equals("ERROR"),
                Collectors.mapping(LogEntry::path, Collectors.toList()));

        assertEquals(12L, collected.parsedEntries());
        assertEquals(6L, collected.skippedLines());
        assertEquals(6, collected.skippedFiles().size());
        assertEquals(files.getFirst(), collected.skippedFiles().getFirst().file());
        assertEquals(1L, collected.skippedFiles().getFirst().skippedLines());
        assertEquals(List.of("/err-0", "/err-1", "/err-2", "/err-3", "/err-4", "/err-5"), collected.result());
    }

    @Test
    void validatesConstructorAndCollectArguments() {
        assertThrows(IllegalArgumentException.class, () -> new LogReader(0));
        assertThrows(IllegalArgumentException.class, () -> new LogReader(-5));
        assertThrows(NullPointerException.class, () -> reader.collect(null, _ -> true, Collectors.toList()));
        assertThrows(NullPointerException.class, () -> reader.collect(List.of(), null, Collectors.toList()));
        assertThrows(NullPointerException.class, () -> reader.collect(List.of(), _ -> true, null));
        assertThrows(NullPointerException.class,
                () -> reader.collect(Arrays.asList((Path) null), _ -> true, Collectors.toList()));
    }

    @Test
    void throwsInterruptedExceptionInsteadOfReturningPartialResults() throws Exception {
        Path file = write("two-lines.log", """
                2026-10-08T09:00:00Z INFO GET /first 200 10
                2026-10-08T09:01:00Z INFO GET /second 200 10
                """);

        assertThrows(InterruptedException.class, () ->
                reader.collect(List.of(file), _ -> {
                    Thread.currentThread().interrupt();
                    return true;
                }, Collectors.toList()));
    }

    @Test
    void cancelsInFlightSiblingWhenAnotherFileFails() throws Exception {
        Path slow = write("slow.log", """
                2026-10-08T09:00:00Z INFO GET /first 200 10
                2026-10-08T09:01:00Z INFO GET /second 200 10
                """);
        Path missing = dir.resolve("missing.log");
        CountDownLatch slowStarted = new CountDownLatch(1);
        CountDownLatch slowInterrupted = new CountDownLatch(1);
        AtomicBoolean sawInterrupt = new AtomicBoolean(false);

        IOException thrown = assertThrows(IOException.class, () ->
                reader.collect(List.of(slow, missing), _ -> {
                    slowStarted.countDown();
                    try {
                        Thread.sleep(10_000);
                    } catch (InterruptedException e) {
                        sawInterrupt.set(true);
                        Thread.currentThread().interrupt();
                        slowInterrupted.countDown();
                    }
                    return true;
                }, Collectors.toList()));

        assertTrue(thrown.getMessage().contains("missing.log"), thrown.getMessage());
        // If slow started before missing failed, it must have been interrupted promptly rather than sleeping 10s
        if (slowStarted.getCount() == 0) {
            assertTrue(slowInterrupted.await(2, TimeUnit.SECONDS));
            assertTrue(sawInterrupt.get());
        }
    }

    private List<LogEntry> readAll(List<Path> files) throws IOException, InterruptedException {
        return reader.collect(files, _ -> true, Collectors.toList()).result();
    }

    private Path write(String name, String content) throws IOException {
        return Files.writeString(dir.resolve(name), content);
    }
}
