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
parameters: derives the fields of the trace point, builds and masks the event and writes its JSON
line to a logger that drops the message. Average time per event, 2 forks of 3 warm-up and 5 measured
iterations of 1 s; the error is JMH's 99.9% interval.

| Case | Event | us per event |
|---|---|---|
| `infoNoContext` | INFO, trace point `internal` (fills nothing), event only | 3.17 ± 0.02 |
| `infoNoContextJson` | the same, written to the logger | 3.16 ± 0.04 |
| `infoContext` | INFO, `server.start` with method, route, client id, size and media type, event only | 6.49 ± 0.15 |
| `infoContextJson` | the same, written to the logger | 6.27 ± 0.25 |
| `debugHeadersPayloadJson` | DEBUG, `server.start` with the listed headers, the query and a masked 4 KB JSON payload, written to the logger | 85.6 ± 1.6 |

Reading it: the context of a trace point at INFO costs about 3 us more than an event with none;
most of DEBUG is the masking of the 4 KB payload. A level that is not enabled
costs none of this: `log` returns before building anything. The exception is a trace point that starts
or ends a flow: the start map and the business keys are touched whatever the level, and a start still
reads the received key and checks the one it takes.

What it does not measure: the appender (the application's `log4j2.xml`), the evaluation of the
default expressions by the runtime, and the thread that Mule runs the operation on.

**The logger of the category** (measured on 2026-12-05, same machine, forks and iterations; the
logger is a stand-in, so log4j2's own level check is not in it). Before it knows whether to write,
each call finds the event's logger and checks its level:

| Case | What | us per call |
|---|---|---|
| `loggerOfTheCategory` | the logger of a trace point, from the map | 0.020 ± 0.001 |
| `loggerOfTheApplication` | the same with a `loggerCategory`, checked against its rule | 0.122 ± 0.026 |

The figures of the table above are from before the categories and were not measured again.

## In a flow (MUnit loop)

The application `src/bench/loop-json` runs a flow 10,000 times in `foreach` + `flow-ref`, after a
warm-up of 20,000, five times each, and print the fastest and the median. The three flows differ only
in what they log: nothing; the core `logger` with `Order received`; `tenavu-logger:log` with
`tracePoint="internal"`, a message and an `eventName`. Both loggers write to the same file appender
(`%m%n`, flushed on every line) and nothing goes to the console.

| Logger | fastest (median) |
|---|---|
| none | 601 (698) ms |
| core `logger` | 808 (1177) ms |
| `tenavu-logger:log` | 977 (1301) ms |

Per call, from the fastest runs: the flow itself is about 60 us, the core `logger` adds about 20 us
and `tenavu-logger:log` about 40 us. The medians move by several hundred milliseconds between rounds
(the five rounds of each case are in the build log); JMH is the instrument for the connector's own
cost. About 20 us of the
connector's 40 us is the appender, which the core `logger` pays too; the JMH table says the connector's
own work is a few microseconds of the rest.

## Automatic events

The application `src/bench/loop-automatic` makes 2,000 requests in `foreach` to a flow of its own,
after a warm-up of 4,000, five times, once with no property and once with both switches on
(measured on 2026-12-05, same machine, Mule CE 4.9.0, a file appender flushed on every line). With
the switches on each request writes four events (`server.start`, `server.end`, `client.start`,
`client.end`: 56,000 lines in a run). Three runs, in milliseconds for 2,000 requests:

| Run | off, fastest (median) | on, fastest (median) |
|---|---|---|
| 1 | 376 (469) | 409 (514) |
| 2 | 268 (431) | 397 (488) |
| 3 | 278 (473) | 432 (621) |

So the four events, with their notifications, interception and appender, added between about 20
and 80 us to a request. The spread between runs is as large as the difference: read it as an order
of magnitude. Not measured apart: the cost of the notifications and of the interception alone, the
holding of a start, calls other than HTTP, concurrent load and CloudHub. With both switches off the
registered object listens to nothing and intercepts nothing, and with flows off a hand-written
start or end costs one volatile read more.

**Once per application.** The first execution a flow's source starts reads the configuration, to
know which flows can log their own start, on that execution's thread; executions that start at the
same moment wait for it. For the application of `src/it/automatic-flows` (about 30 flows) it took
between 0.7 and 1.7 ms (Mule CE 4.9.0, same machine, a few runs). Not measured for a larger
application; it grows with the number of components.

## Business keys held

`BusinessKeys` keeps the key of an execution by its Mule event id, in two bounded maps:

| Map | Limit | Past it |
|---|---|---|
| executions with no end | 10,000 | the least recently used key is dropped, with one warning; its later events have none |
| ended executions | 1,000 | the oldest ended one is dropped, silently |

An entry is an event id and a key of at most 128 code points, so both full maps are expected to take a
few megabytes at most (estimated, not measured). Each event that is written, and each start and end of
a flow, looks its id up, then its ancestors', under one lock per application (the scope also looks up
when its level is not enabled); until the application takes a first key, the look-up returns at once. The
data policy runs once on a key, when a start takes it. The cost of the business trail was not
measured: the figures above are from before it.

## Fields per connector (SW-335 spike)

What `log-request` adds to a call to fill the fields per connector, measured on CE 4.9.0 on
2026-12-05 in the SW-335 spike (brain vault
`10-personal/projects/mulesoft/tenavu/evidence/spike-campos-por-conector-2026-12-05.md`). Not JMH:
orders of magnitude.

| Read | Cost |
|---|---|
| the declared attributes type, from the extension model | 8 to 238 us, once per scope |
| identity check of the attributes | 2 to 4 ns per call |
| declared class check (cached per class) | 4 to 5 ns per call |
| a getter by name (`getStatusCode`) | 7 to 12 ns per call |
| a status or SQLSTATE from a failure's causes | 3 to 14 ns per call |

In a loop of 3,000 `db:update` per round, the scope cost about 50 us per call over the bare
operation, spent in its two INFO events and the `Chain`; with these reads on or off the difference
was below the noise (about 30%).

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

`-Dinvoker.test=<application>` runs one loop alone. The loops print lines that start with `LOOP`; the JMH table comes at the end of its run. JMH is in the
test scope of the profile `bench` only: it is not a dependency of the connector and is not shipped.
