package com.vinceocampo.logs;

import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.ParameterException;
import picocli.CommandLine.Parameters;
import picocli.CommandLine.Spec;

import java.io.IOException;
import java.io.PrintWriter;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Callable;

@Command(name = "log-analyser", mixinStandardHelpOptions = true, version = "log-analyser 1.0",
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

    public static void main(String[] args) {
        System.exit(new CommandLine(new Main()).execute(args));
    }

    @Override
    public Integer call() throws InterruptedException {
        if (top < 1) {
            throw new ParameterException(spec.commandLine(), "--top must be 1 or more");
        }

        List<LogEntry> entries;
        try {
            entries = new LogReader().readAll(files);
        } catch (IOException e) {
            spec.commandLine().getErr().println(e.getMessage());
            return 1;
        }
        if (level != null) {
            entries = entries.stream().filter(entry -> entry.level().equalsIgnoreCase(level)).toList();
        }

        printReport(entries, spec.commandLine().getOut());
        return 0;
    }

    private void printReport(List<LogEntry> entries, PrintWriter out) {
        LogAnalyser analyser = new LogAnalyser();
        out.printf("Entries:    %d%n", entries.size());
        out.printf("Error rate: %.1f%%%n", analyser.errorRate(entries) * 100);
        out.println("Slowest paths:");
        analyser.slowestPaths(entries, top).forEach(e ->
                out.printf("  %-20s %.0f ms%n", e.getKey(), e.getValue()));
        out.println("Traffic by hour:");
        analyser.trafficByHour(entries).forEach((hour, count) ->
                out.printf("  %-20s %d%n", hour, count));
    }
}
