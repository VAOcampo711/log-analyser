# log-analyser

Give it some request logs and it reports the error rate, which endpoints are slowest and when the traffic came in. It's plain Java 25, with [picocli](https://picocli.info/) handling the command line.

```console
$ java -jar target/log-analyser.jar sample.log
Entries:    28
Error rate: 10.7%
Slowest paths:
  /api/reports/monthly 3154 ms
  /api/search          250 ms
  /api/companies       241 ms
Traffic by hour:
  2026-10-08T07:00:00Z 3
  2026-10-08T08:00:00Z 7
  2026-10-08T09:00:00Z 11
  2026-10-08T10:00:00Z 5
  2026-10-08T11:00:00Z 2
```

`mvn package` runs the tests and builds the JAR (JDK 25). `sample.log` is made-up data.

It takes any number of files and reports on them together. `--top N` changes how many slow paths are listed, and `--level ERROR` narrows the report to one log level.

## What it reads

One request per line: timestamp, level, method, path, status and duration in milliseconds.

```text
2026-10-08T09:15:02Z INFO GET /api/search?q=timber 200 297
```

Query strings are dropped, so every search counts as `/api/search`. Lines that don't fit the format are skipped, and a warning on stderr says how many and, with several files, which files they came from.

Only 5xx responses count as errors. A 404 or 429 is usually the client's doing, so it doesn't affect the error rate. Hours are in UTC.

## How it works

Each file is read on its own virtual thread, with at most 64 open at once. Lines are counted as they stream past and never held on to, so memory use depends on how many distinct paths and hours there are, not on the size of the logs. The per-file totals are merged at the end.

If one file can't be read, the whole run stops with an error, because a report that quietly left a file out would be misleading.

## Speed

On a 4-core Linux VM (Intel Xeon, 2.3 GHz), with a million lines (49 MB) per file:

| | Time |
| --- | --- |
| One file, including JVM startup | 1.3 s |
| Four files in parallel | 2.4 s |
| Four files on a single thread | 3.6 s |

The test files came from `LogGenerator`, which writes the same log every time for a given line count:

```bash
java src/test/java/com/vinceocampo/logs/LogGenerator.java target/large.log 1000000
```

## Limits

- It only understands the format above, not nginx or Apache logs.
- "Slowest" means the highest average, so one very slow request can push up a path that is normally quick. There are no percentiles.
