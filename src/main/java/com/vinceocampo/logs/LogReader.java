package com.vinceocampo.logs;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Stream;

public class LogReader {

    private final LogParser parser = new LogParser();

    /** Reads each file on its own virtual thread. Entries come back in the order the files were given. */
    public List<LogEntry> readAll(List<Path> files) throws IOException, InterruptedException {
        List<Callable<List<LogEntry>>> tasks = new ArrayList<>();
        for (Path file : files) {
            tasks.add(() -> read(file));
        }

        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            List<LogEntry> entries = new ArrayList<>();
            for (Future<List<LogEntry>> result : executor.invokeAll(tasks)) {
                entries.addAll(result.get());
            }
            return entries;
        } catch (ExecutionException e) {
            throw new IOException(e.getCause().getMessage(), e.getCause());
        }
    }

    private List<LogEntry> read(Path file) throws IOException {
        try (Stream<String> lines = Files.lines(file)) {
            return lines.map(parser::parse)
                    .flatMap(Optional::stream)
                    .toList();
        } catch (UncheckedIOException e) {
            // Files.lines reads lazily, so an error partway through a file arrives unchecked
            throw readFailure(file, e.getCause());
        } catch (IOException e) {
            throw readFailure(file, e);
        }
    }

    private static IOException readFailure(Path file, IOException cause) {
        return new IOException("Could not read " + file + " (" + cause.getClass().getSimpleName() + ")", cause);
    }
}
