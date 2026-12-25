package com.vinceocampo.logs;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;
import java.util.function.BiConsumer;
import java.util.function.Predicate;
import java.util.stream.Collector;
import java.util.stream.Stream;

public class LogReader {

    private static final int DEFAULT_MAX_CONCURRENT_FILES = 64;

    public record CollectionResult<R>(R result, long parsedEntries, long skippedLines) {}

    private record IndexedChunk<A>(int index, A accumulator, long parsedEntries, long skippedLines) {}

    private final LogParser parser = new LogParser();
    private final int maxConcurrentFiles;

    public LogReader() {
        this(DEFAULT_MAX_CONCURRENT_FILES);
    }

    LogReader(int maxConcurrentFiles) {
        if (maxConcurrentFiles < 1) {
            throw new IllegalArgumentException("maxConcurrentFiles must be at least 1: " + maxConcurrentFiles);
        }
        this.maxConcurrentFiles = maxConcurrentFiles;
    }

    /** Reads each file on its own virtual thread. Entries come back in the order the files were given. */
    public List<LogEntry> readAll(List<Path> files) throws IOException, InterruptedException {
        Collector<LogEntry, List<LogEntry>, List<LogEntry>> toUnmodifiableList = Collector.of(
                ArrayList::new,
                List::add,
                (left, right) -> {
                    left.addAll(right);
                    return left;
                },
                Collections::unmodifiableList);
        return collect(files, _ -> true, toUnmodifiableList).result();
    }

    /**
     * Streams each file on a virtual thread (bounded by {@code maxConcurrentFiles}), filtering and accumulating
     * entries on the fly without retaining all lines in memory. Chunks are combined in the order {@code files} were given.
     */
    public <A, R> CollectionResult<R> collect(
            List<Path> files,
            Predicate<LogEntry> filter,
            Collector<LogEntry, A, R> collector) throws IOException, InterruptedException {
        Objects.requireNonNull(files, "files");
        Objects.requireNonNull(filter, "filter");
        Objects.requireNonNull(collector, "collector");

        Semaphore permits = new Semaphore(maxConcurrentFiles);
        List<IndexedChunk<A>> chunks = new ArrayList<>(Collections.nCopies(files.size(), null));

        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            ExecutorCompletionService<IndexedChunk<A>> completion = new ExecutorCompletionService<>(executor);
            List<Future<IndexedChunk<A>>> futures = new ArrayList<>(files.size());
            try {
                for (int i = 0; i < files.size(); i++) {
                    int index = i;
                    Path file = files.get(i);
                    futures.add(completion.submit(() -> readAndAccumulate(index, file, filter, collector, permits)));
                }
                for (int i = 0; i < files.size(); i++) {
                    IndexedChunk<A> chunk = completion.take().get();
                    chunks.set(chunk.index(), chunk);
                }
            } catch (InterruptedException e) {
                futures.forEach(f -> f.cancel(true));
                throw e;
            } catch (ExecutionException e) {
                futures.forEach(f -> f.cancel(true));
                Throwable cause = e.getCause();
                if (cause instanceof IOException io) {
                    throw io;
                }
                if (cause instanceof RuntimeException re) {
                    throw re;
                }
                if (cause instanceof Error err) {
                    throw err;
                }
                throw new IOException(cause);
            }
        }

        A combined = collector.supplier().get();
        var combiner = collector.combiner();
        long parsedEntries = 0;
        long skippedLines = 0;
        for (IndexedChunk<A> chunk : chunks) {
            combined = combiner.apply(combined, chunk.accumulator());
            parsedEntries += chunk.parsedEntries();
            skippedLines += chunk.skippedLines();
        }
        R result = collector.characteristics().contains(Collector.Characteristics.IDENTITY_FINISH)
                ? castIdentity(combined)
                : collector.finisher().apply(combined);
        return new CollectionResult<>(result, parsedEntries, skippedLines);
    }

    @SuppressWarnings("unchecked")
    private static <A, R> R castIdentity(A value) {
        return (R) value;
    }

    private <A, R> IndexedChunk<A> readAndAccumulate(
            int index,
            Path file,
            Predicate<LogEntry> filter,
            Collector<LogEntry, A, R> collector,
            Semaphore permits) throws IOException, InterruptedException {
        permits.acquire();
        try {
            if (Files.isDirectory(file)) {
                throw new IOException("Is a directory");
            }
            try (Stream<String> lines = Files.lines(file)) {
                A acc = collector.supplier().get();
                BiConsumer<A, LogEntry> accumulator = collector.accumulator();
                long parsed = 0;
                long skipped = 0;
                Iterator<String> iterator = lines.iterator();
                while (iterator.hasNext()) {
                    if (Thread.currentThread().isInterrupted()) {
                        return new IndexedChunk<>(index, acc, parsed, skipped);
                    }
                    String line = iterator.next();
                    if (line.isBlank()) {
                        continue;
                    }
                    Optional<LogEntry> entry = parser.parse(line);
                    if (entry.isEmpty()) {
                        skipped++;
                    } else {
                        parsed++;
                        if (filter.test(entry.get())) {
                            accumulator.accept(acc, entry.get());
                        }
                    }
                }
                return new IndexedChunk<>(index, acc, parsed, skipped);
            }
        } catch (UncheckedIOException e) {
            // Files.lines reads lazily, so an error partway through a file arrives unchecked
            throw readFailure(file, e.getCause());
        } catch (IOException e) {
            throw readFailure(file, e);
        } finally {
            permits.release();
        }
    }

    private static IOException readFailure(Path file, IOException cause) {
        String detail = cause.getClass() == IOException.class
                && cause.getMessage() != null
                && !cause.getMessage().isBlank()
                ? cause.getMessage().replaceAll("\\R", " ")
                : cause.getClass().getSimpleName();
        return new IOException("Could not read " + file + " (" + detail + ")", cause);
    }
}
