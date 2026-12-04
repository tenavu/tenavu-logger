# Performance

What one event costs, measured on 2026-12-04. Two measurements, because they answer different
questions: JMH says what the connector does for an event; the MUnit loop says what a flow pays in a
running Mule application, appender included.

## Machine

| | |
|---|---|
| CPU | Apple M5, 10 cores (4 performance, 6 efficiency) |
| Memory | 32 GiB |
| OS | macOS 27.0.1 |
| JDK | Temurin 17.0.21+9 |
| Runtime of the loops | Mule CE 4.9.0, MUnit 3.6.3 |
| JMH | 1.37 |

A laptop with other work on it: read the figures as an order of magnitude, not as a guarantee.

## Per event (JMH)

`EventBenchmark` (`src/bench/java`) does what the operation does after Mule has evaluated its
parameters: derives the fields of the trace point, builds and masks the event, renders it and writes
it to a logger that drops the message. Average time per event, 2 forks of 3 warm-up and 5 measured
iterations of 1 s; the error is JMH's 99.9% interval.

| Case | Event | us per event |
|---|---|---|
| `infoNoContext` | INFO, trace point `internal` (fills nothing), event only | 3.17 ± 0.02 |
| `infoNoContextJson` | the same, written as `json` | 3.16 ± 0.04 |
| `infoContext` | INFO, `server.start` with method, route, client id, size and media type, event only | 6.49 ± 0.15 |
| `infoContextJson` | the same, written as `json` | 6.27 ± 0.25 |
| `infoContextTextLineOnly` | the same, as the `text` line, no MDC | 6.80 ± 0.18 |
| `infoContextTextMdc` | the same, as `text` with the MDC set and restored | 7.04 ± 0.15 |
| `debugHeadersPayloadJson` | DEBUG, `server.start` with the listed headers, the query and a masked 4 KB JSON payload, `json` | 85.6 ± 1.6 |
| `debugHeadersPayloadTextMdc` | the same, `text` with the MDC and the nested lines | 118.5 ± 2.1 |

Reading it: the context of a trace point at INFO costs about 3 us more than an event with none; the
`text` rendering about 0.5 to 0.8 us more than `json`, MDC included (slf4j's `BasicMDCAdapter` in these forks, not log4j2's thread context that Mule uses: the `loop-text` figures below include the runtime's own MDC); most of DEBUG is the masking of
the 4 KB payload, and `text` adds the second line and the larger MDC. A level that is not enabled
costs none of this: `log` returns before building anything (only the start map is touched).

What it does not measure: the appender (the application's `log4j2.xml`), the evaluation of the
default expressions by the runtime, and the thread that Mule runs the operation on.

## In a flow (MUnit loop)

The applications `src/bench/loop-json` and `src/bench/loop-text` (the format is the application's, so
the two renderings are two applications) run a flow 10,000 times in `foreach` + `flow-ref`, after a
warm-up of 20,000, five times each, and print the fastest and the median. The three flows differ only
in what they log: nothing; the core `logger` with `Order received`; `tenavu-logger:log` with
`tracePoint="internal"`, a message and an `eventName`. Both loggers write to the same file appender
(`%m%n`, flushed on every line) and nothing goes to the console.

| Logger | `json`, fastest (median) | `text`, fastest (median) |
|---|---|---|
| none | 601 (698) ms | 614 (648) ms |
| core `logger` | 808 (1177) ms | 801 (1104) ms |
| `tenavu-logger:log` | 977 (1301) ms | 1021 (1314) ms |

Per call, from the fastest runs: the flow itself is about 60 us, the core `logger` adds about 20 us
and `tenavu-logger:log` about 40 us, in either rendering. The medians move by several hundred
milliseconds between rounds (the five rounds of each case are in the build log), so the difference
between `json` and `text` is inside the noise here; JMH is the instrument for that. About 20 us of the
connector's 40 us is the appender, which the core `logger` pays too; the JMH table says the connector's
own work is a few microseconds of the rest.

## Rerun

Neither is part of `mvn clean verify` or of CI. The loops alone take about a minute (a Mule runtime
starts for each application), and the JMH run about two minutes.

```bash
# both, after the whole build (Java 17 form of the build)
(JAVA_HOME=$(mise where java@temurin-17) && export JAVA_HOME && mvn -Pbench verify)

# only JMH
(JAVA_HOME=$(mise where java@temurin-17) && export JAVA_HOME && mvn -Pbench test-compile exec:exec@jmh)

# only the loops, after a build that installed the connector
(JAVA_HOME=$(mise where java@temurin-17) && export JAVA_HOME && mvn -Pbench invoker:run@loops)
```

The loops print lines that start with `LOOP`; the JMH table comes at the end of its run. JMH is in the
test scope of the profile `bench` only: it is not a dependency of the connector and is not shipped.
