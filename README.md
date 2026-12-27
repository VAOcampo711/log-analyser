# Log analyser

A command-line tool that reads one or more log files and reports their error rate, slowest endpoints and traffic by hour. Plain Java 25 with [picocli](https://picocli.info/) for the command-line options, no framework.

## Log format

One request per line (UTF-8): timestamp, level, method, path, status code, duration in ms. Query strings (such as `?page=2`) are stripped so requests to the same path are grouped together. Lines that don't match are skipped, with a warning that says how many.

```text
2026-10-08T09:15:02Z INFO GET /api/companies 200 123
```

## Run it

Needs JDK 25 and Maven.

```bash
mvn package
java -jar target/log-analyser-1.0-SNAPSHOT.jar sample.log
```

Output:

```text
Entries:    6
Error rate: 16.7%
Slowest paths:
  /api/companies       532 ms
  /api/search          159 ms
  /api/companies/42    146 ms
Traffic by hour:
  2026-10-08T09:00:00Z 6
```

The error rate is the share of requests with a 5xx status (500–599). Hours are in UTC.

### Options

| Option | What it does |
| --- | --- |
| `FILE...` | One or more log files, analysed together and read in parallel on virtual threads |
| `--top N` | How many of the slowest paths to show (default 3) |
| `--level LEVEL` | Only analyse entries with this level, such as `ERROR` |
| `--help`, `--version` | Show all options or the version |

## Test it

```bash
mvn test
```

## Performance

Measured on a 4-core Linux VM (Intel Xeon, 2.3 GHz) with generated files of a million lines (49 MB) each:

- One file takes about 1.3 seconds, including JVM startup.
- Four files take about 2.4 seconds in parallel, compared with 3.6 seconds on a single thread.

To generate a file and time it yourself:

```bash
java src/test/java/com/vinceocampo/logs/LogGenerator.java target/large.log 1000000
time java -jar target/log-analyser-1.0-SNAPSHOT.jar target/large.log
```
