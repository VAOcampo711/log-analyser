# Log analyser

A command-line tool that reads a log file and reports its error rate and slowest endpoints. Plain Java 25, no framework.

## Log format

One request per line: timestamp, level, method, path, status code, duration in ms. Lines that don't match are skipped.

```text
2026-10-08T09:15:02Z INFO GET /api/companies 200 123
```

## Run it

Needs JDK 25 and Maven.

```bash
mvn package
java -cp target/classes com.vinceocampo.logs.Main sample.log
```

Output for `sample.log`:

```text
Entries:    6
Error rate: 16.7%
Slowest paths:
  /api/companies       532 ms
  /api/search          159 ms
  /api/companies/42    146 ms
```

## Test it

```bash
mvn test
```
