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

    public record SkippedFile(Path file, long skippedLines) {
        public SkippedFile {
            Objects.requireNonNull(file, "file");
            if (skippedLines < 1) {
                throw new IllegalArgumentException("skippedLines must be positive: " + skippedLines);
            }
        }
    }

    public record CollectionResult<R>(
            R result,
            long parsedEntries,
            long skippedLines,
            List<SkippedFile> skippedFiles) {
        public CollectionResult {
            Objects.requireNonNull(skippedFiles, "skippedFiles");
            skippedFiles = List.copyOf(skippedFiles);
        }
    }

    private record IndexedChunk<A>(int index, Path file, A accumulator, long parsedEntries, long skippedLines) {}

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
        List<Path> inputFiles = List.copyOf(files);

        Semaphore permits = new Semaphore(maxConcurrentFiles);
        List<IndexedChunk<A>> chunks = new ArrayList<>(Collections.nCopies(inputFiles.size(), null));

        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            ExecutorCompletionService<IndexedChunk<A>> completion = new ExecutorCompletionService<>(executor);
            List<Future<IndexedChunk<A>>> futures = new ArrayList<>(inputFiles.size());
            try {
                for (int i = 0; i < inputFiles.size(); i++) {
                    int index = i;
                    Path file = inputFiles.get(i);
                    futures.add(completion.submit(() -> readAndAccumulate(index, file, filter, collector, permits)));
                }
                for (int i = 0; i < inputFiles.size(); i++) {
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
                if (cause instanceof InterruptedException ie) {
                    throw ie;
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

        return combine(chunks, collector);
    }

    private static <A, R> CollectionResult<R> combine(
            List<IndexedChunk<A>> chunks, Collector<LogEntry, A, R> collector) {
        A combined;
        long parsedEntries = 0;
        long skippedLines = 0;
        List<SkippedFile> skippedFiles = new ArrayList<>();
        if (chunks.isEmpty()) {
            combined = collector.supplier().get();
        } else {
            IndexedChunk<A> first = chunks.getFirst();
            combined = first.accumulator();
            parsedEntries = first.parsedEntries();
            skippedLines = first.skippedLines();
            if (first.skippedLines() > 0) {
                skippedFiles.add(new SkippedFile(first.file(), first.skippedLines()));
            }
            var combiner = collector.combiner();
            for (int i = 1; i < chunks.size(); i++) {
                IndexedChunk<A> chunk = chunks.get(i);
                combined = combiner.apply(combined, chunk.accumulator());
                parsedEntries += chunk.parsedEntries();
                skippedLines += chunk.skippedLines();
                if (chunk.skippedLines() > 0) {
                    skippedFiles.add(new SkippedFile(chunk.file(), chunk.skippedLines()));
                }
            }
        }
        R result = collector.characteristics().contains(Collector.Characteristics.IDENTITY_FINISH)
                ? castIdentity(combined)
                : collector.finisher().apply(combined);
        return new CollectionResult<>(result, parsedEntries, skippedLines, skippedFiles);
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
                    if (Thread.interrupted()) {
                        throw new InterruptedException("Interrupted while reading " + file);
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
                return new IndexedChunk<>(index, file, acc, parsed, skipped);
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
