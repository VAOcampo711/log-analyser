package com.vinceocampo.logs;

import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.IVersionProvider;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.ParameterException;
import picocli.CommandLine.Parameters;
import picocli.CommandLine.Spec;

import java.io.IOException;
import java.io.PrintWriter;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.function.Predicate;
import java.util.stream.Collectors;

@Command(name = "log-analyser", mixinStandardHelpOptions = true,
        versionProvider = Main.ManifestVersionProvider.class,
        description = "Reports the error rate, slowest paths and traffic by hour of log files.")
public class Main implements Callable<Integer> {

    @Parameters(arity = "1..*", paramLabel = "FILE", description = "Log files to analyse together.")
    private List<Path> files;

    @Option(names = "--top", paramLabel = "N", defaultValue = "3",
            description = "How many of the slowest paths to show (default: ${DEFAULT-VALUE}).")
    private int top;

    @Option(names = "--level", paramLabel = "LEVEL",
            description = "Only analyse entries with this level, such as ERROR.")
    private String level;

    @Spec
    private CommandSpec spec;

    private final LogReader reader;

    public Main() {
        this(new LogReader());
    }

    Main(LogReader reader) {
        this.reader = Objects.requireNonNull(reader, "reader");
    }

    public static void main(String[] args) {
        System.exit(new CommandLine(new Main()).execute(args));
    }

    @Override
    public Integer call() {
        if (top < 1) {
            throw new ParameterException(spec.commandLine(), "--top must be 1 or more");
        }
        if (level != null && level.isBlank()) {
            throw new ParameterException(spec.commandLine(), "--level must not be blank");
        }

        Predicate<LogEntry> filter = level == null
                ? _ -> true
                : entry -> entry.level().equalsIgnoreCase(level.trim());

        LogAnalyser analyser = new LogAnalyser();
        LogReader.CollectionResult<LogAnalyser.Report> readResult;
        try {
            readResult = reader.collect(files, filter, analyser.collector(top));
        } catch (IOException e) {
            spec.commandLine().getErr().println(e.getMessage());
            return 1;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            spec.commandLine().getErr().println("Interrupted while reading log files");
            return 130;
        }

        if (readResult.skippedLines() > 0) {
            String perFileDetail = files.size() > 1
                    ? " (" + readResult.skippedFiles().stream()
                            .map(sf -> sf.file() + ": " + sf.skippedLines())
                            .collect(Collectors.joining(", ")) + ")"
                    : "";
            String noValidDetail = readResult.parsedEntries() == 0 ? "; no valid log entries found" : "";
            spec.commandLine().getErr().printf(Locale.ROOT,
                    "Warning: skipped %d malformed line(s)%s%s%n",
                    readResult.skippedLines(), perFileDetail, noValidDetail);
        }

        printReport(readResult.result(), spec.commandLine().getOut());
        return 0;
    }

    private void printReport(LogAnalyser.Report report, PrintWriter out) {
        out.printf(Locale.ROOT, "Entries:    %d%n", report.entries());
        out.printf(Locale.ROOT, "Error rate: %.1f%%%n", report.errorRate() * 100);
        out.println("Slowest paths:");
        int maxPathLength = report.slowestPaths().stream()
                .mapToInt(p -> p.path().length())
                .max()
                .orElse(20);
        int pathWidth = Math.max(20, maxPathLength);
        String pathFormat = "  %-" + pathWidth + "s %.0f ms%n";
        report.slowestPaths().forEach(p ->
                out.printf(Locale.ROOT, pathFormat, p.path(), p.averageDurationMs()));
        out.println("Traffic by hour:");
        report.trafficByHour().forEach((hour, count) ->
                out.printf(Locale.ROOT, "  %-20s %d%n", hour, count));
    }

    static final class ManifestVersionProvider implements IVersionProvider {
        @Override
        public String[] getVersion() {
            String version = Main.class.getPackage().getImplementationVersion();
            return new String[]{"log-analyser " + (version != null ? version : "1.0-SNAPSHOT")};
        }
    }
}
