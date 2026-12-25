package com.vinceocampo.logs;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class LogReaderTest {

    @TempDir
    Path dir;

    private final LogReader reader = new LogReader();

    @Test
    void combinesFilesInTheOrderGiven() throws Exception {
        Path first = write("first.log", "2026-10-08T11:00:00Z INFO GET /first 200 10");
        Path second = write("second.log", "2026-10-08T09:00:00Z INFO GET /second 200 10");

        List<String> paths = reader.readAll(List.of(first, second)).stream().map(LogEntry::path).toList();

        assertEquals(List.of("/first", "/second"), paths);
    }

    @Test
    void skipsMalformedLines() throws Exception {
        Path file = write("mixed.log", """
                not a log line
                2026-10-08T09:00:00Z INFO GET /a 200 10

                """);

        assertEquals(1, reader.readAll(List.of(file)).size());
    }

    @Test
    void namesTheFileItCouldNotRead() throws Exception {
        Path good = write("good.log", "2026-10-08T09:00:00Z INFO GET /a 200 10");
        Path missing = dir.resolve("missing.log");

        IOException e = assertThrows(IOException.class, () -> reader.readAll(List.of(good, missing)));

        assertTrue(e.getMessage().contains("missing.log"), e.getMessage());
    }

    @Test
    void namesTheFileWhenItsContentIsNotText() throws Exception {
        Path binary = Files.write(dir.resolve("binary.log"), new byte[]{(byte) 0xff, (byte) 0xfe, '\n'});

        IOException e = assertThrows(IOException.class, () -> reader.readAll(List.of(binary)));

        assertTrue(e.getMessage().contains("binary.log"), e.getMessage());
    }

    private Path write(String name, String content) throws IOException {
        return Files.writeString(dir.resolve(name), content);
    }
}
