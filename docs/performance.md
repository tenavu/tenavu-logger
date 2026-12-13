# Performance

What one event costs, measured on 2026-12-04. Two measurements of it, because they answer different
questions: JMH says what the connector does for an event; the MUnit loop says what a flow pays in a
running Mule application, appender included. What a caller waits for is in
[Across three applications](#across-three-applications).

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

## Debug session

The criterion (SW-333): no measurable cost for each event of a request that matches nothing, with a
session on or off. `EventBenchmark` (same machine, forks and iterations as above, measured on
2026-12-06; the machine was quieter than in the table above, so the base case reads lower) takes the
`infoContextJson` event, a `server.start`, and puts in front of it what the operation does first. The
session is on with one value of each kind (a client id, a business key and a correlation id, `until`
12 hours ahead), the logger `tenavu.logger.debug` has `DEBUG` enabled, and 1,000 other executions hold a
client mark. The request has none of the values, and carries a `client_id` header the session does not hold.

| Case | What | us per event |
|---|---|---|
| `infoContextJson` | `server.start` at INFO, written (as above, measured again in this run) | 5.93 ± 0.04 |
| `infoContextJsonNoSession` | the same, behind the gate of an application with no session (`open()`: one read of a volatile field) | 5.82 ± 0.23 |
| `infoContextJsonSessionNoMatch` | the same, behind what a session that is on does for it: the gate, the read of the `client_id` header, the lookup of the key and the match | 5.90 ± 0.27 |
| `gateAndMatchNoMatch` | the gate, the key lookup and the match alone, with the session on | 0.027 ± 0.001 |
| `markClientNoMatch` | the read of the `client_id` header at a `server.start`, alone | 0.044 ± 0.001 |

Reading it: the three full cases are inside each other's interval, so the difference between a
session on and off is smaller than the noise of the whole event (about 0.25 us, 4%). What is added is
better read from the two cases that isolate it: about 0.027 us for the gate, the lookup and the match, and
0.044 us for the header read at a start, about 0.07 us together, 1.2% of the event; the second is paid
at a `server.start` only. A request that matches pays the extra line, which is one more event of the
kind above (about 85 us at `DEBUG` with a 4 KB payload), at most 1,000 times for each value. The cap
bounds this, and `tenavu.logger.debug` being below `DEBUG` stops it before anything is read.

What it does not measure: the clock and the logger check of a running application (the logger is the
stand-in of the other cases; the clock is read in `open()` only with a session on, and is inside the
cases with a session), the lookup of the key by an event that is not a start (the same `find` as
above, on a map of 1,000 other executions), contention of several threads on the counts of lines (a
matched request only: the counts are atomic and are not touched for a request that matches nothing),
and the memory of the marks, which are held in the entries of the business keys and share their bound
([Business keys held](#business-keys-held)).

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
registered object listens to nothing and intercepts only a `log-request` in a global error handler
([ADR 11](adr/0011-error-of-a-scope-in-a-shared-handler.md), not measured), and with flows off a hand-written
start or end costs one volatile read more.

**Once per application.** The first execution a flow's source starts reads the configuration, to
know which flows can log their own start, on that execution's thread; executions that start at the
same moment wait for it. For the application `automatic-flows` (about 30 flows, now in `tenavu/tenavu-tests`, `src/it/tenavu-logger`) it took
between 0.7 and 1.7 ms (Mule CE 4.9.0, same machine, a few runs). Not measured for a larger
application; it grows with the number of components.

## Across three applications

What a caller waits for, which none of the measurements above says: first on CloudHub 2.0, then on
Mule CE, where more could be looked at. Three APIs that call each other (the three of `layers/` in
[`tenavu-tests`](https://github.com/tenavu/tenavu-tests)), with `tenavu-logger`, `tenavu-errors` and
`tenavu-audit`, against copies without them, cut down to the order's path (13 flows in the three
applications against 30; the others are not called here): those write fixed messages with the core
`logger`, have no audit and leave a failure to Mule's default error handling. The events are at `INFO`, with the
automatic events and the execution summary on and no payload. The failure is a 401 of the backend,
which goes up through the three applications; the backend is a mock inside the system API, so these
times have no real system in them: compare the differences, not the percentages. Times are in
milliseconds, one call at a time.

### On CloudHub 2.0

Measured on 2026-12-13 in the shared space US East 2, Mule 4.9.17 LTS, Java 17, one replica of 0.1
vCore for each application. A fourth application, in the same region, makes the calls and writes how long each
took: the network of a laptop is not in the times, and CloudHub's own is, on every side (the
applications call each other by their public HTTPS address). The queue's broker is in memory, inside
the process API, and not the ActiveMQ container of `layers/`. The connectors are the SNAPSHOTs of 2026-12-10 (`tenavu-logger`) and 2026-12-09
(`tenavu-audit`), and two of `tenavu-errors`: the one of 2026-12-10, and the one of 2026-12-13, which
prepares its error path at the deployment
([its limits](https://github.com/tenavu/tenavu-errors/blob/main/docs/limits.md#how-it-behaves-at-the-edges)).

**Warm**: one run, 1,000 calls after 1,000 of warm-up, median / mean / 95th percentile.

| Call | without | with, `tenavu-errors` of 12-10 | with, `tenavu-errors` of 12-13 |
|---|---|---|---|
| success | 17 / 31 / 88 | 23 / 43 / 99 | 21 / 41 / 99 |
| failure | 20 / 28 / 80 | 26 / 39 / 98 | 24 / 38 / 99 |

**After a start**: the three applications stopped and started five times on each side; 30 s after
CloudHub reports them running, three successful requests and then two failures, 3 s apart. Median.

| Call | without | with, `tenavu-errors` of 12-10 | with, `tenavu-errors` of 12-13 |
|---|---|---|---|
| first request | 4,659 | 7,107 | 6,950 |
| third request | 130 | 173 | 196 |
| first failure | 155 (112 to 181) | 915 (769 to 1,469) | 544 (369 to 792) |
| second failure | 50 | 130 | 136 |

- **Warm, the three connectors added 4 to 6 ms to the median call and about 10 ms to the average one**,
  over the three applications together. The two columns with them differ only in what happens at the
  deployment, so the 2 ms between them is the noise of the run. All sides were still getting faster:
  in the last 500 calls the average difference was about 6 ms on success and 8 to 9 on failure.
- **The first request after a start pays 2.3 to 2.4 s more**, on 4.7 s. It is the largest cost here,
  and the change of `tenavu-errors` is not about it. The extra flows are not the likely
  reason. This was checked on Mule CE only, in a run of its own (0.5 CPU for each application, six
  starts, `tenavu-errors` of 12-13): the first request took 3,354 ms with the connectors and the same
  13 flows, 3,049 with the 30, and 1,492 without the connectors.
- **The first failure is the other slow call**, and the `tenavu-errors` of 12-13 makes it about 370 ms
  shorter at the median (the two ranges just touch). It still takes about 390 ms more than without the connectors.
- To compare two applications, warm them up with failing calls too.

Not measured: other sizes of vCore, concurrent calls, a private space, and `tenavu-logger` without the
other two.

### On Mule CE

Measured on 2026-12-13 on another machine (Apple M3, Docker with 8 CPUs, other containers running),
Mule CE 4.9.0, the same file appender on both sides. The connectors are the SNAPSHOTs of 2026-12-10
(`tenavu-logger`, `tenavu-errors`) and 2026-12-09 (`tenavu-audit`).

**Warm**: one run, 1,000 calls after 1,000 of warm-up, median / 95th percentile.

| CPU | Call | without | with the three connectors |
|---|---|---|---|
| no limit | success | 4.6 / 8.8 | 8.0 / 12.3 |
| | failure | 5.9 / 8.8 | 9.2 / 12.7 |
| 0.5 for each application | success | 5.4 / 67 | 8.7 / 72 |
| | failure | 6.7 / 45 | 11.2 / 69 |

- **The three connectors added about 3.3 ms to the median call**, over the three applications together
  (4.6 ms to a failure with 0.5 CPU). Both sides were still getting faster while they were measured
  (with no limit, a success went from 6.8 to 3.3 ms without them and from 10.4 to 6.3 with them, first
  to last 200 calls), so the absolute times are not those of an application that has run for hours.
- **They do more work in each call**: a success writes 20 log lines against 8. With no limit the CPU
  of the three applications went from 11.6 to 20.2 ms for a success, part of it after the caller has
  its answer (the queue consumer), and from 11.7 to 16.5 ms for a failure. The 3.3 ms is much more
  than the figures per event above, or the
  [cost per element in `tenavu-tests`](https://github.com/tenavu/tenavu-tests/tree/main/bench), add up
  to; where the rest goes was not found.
- **How much of it is the logger's is not settled.** With one part off at a time (automatic events,
  execution summary, audit, error handler) the call went from 1.2 ms slower to 3 ms faster, and the
  same applications moved between 7.9 and 12.7 ms on success from run to run, so no difference can be
  given to one part.
- **With little CPU the average call pays more than the median one**: the mean went from 11.8 to
  17.1 ms on success and from 10.8 to 17.9 on failure. A container that has spent its share of CPU
  stops until the next period of 100 ms. That happens without the connectors too, but they use more
  CPU: 255 stopped periods against 166 in 1,000 successes, and 186 against 103 in 1,000 failures.

**After a start**, with 0.5 CPU for each application, the median of five starts on each side:

| Call | without | with the three connectors |
|---|---|---|
| first request | 1,532 | 2,815 |
| third request | 29 | 55 |
| first failure | 59 | 686 |
| second failure | 23 | 63 |

- **The first request pays about 1.3 s more.** Most of the wait is the CPU limit: with none, in one
  start, it took 654 ms against 421, and the first failure 307 against 56.
- **Most of the first failure is the first use of the `tenavu-errors` handler** and of the event it
  has the logger write: without that handler it took 67 to 80 ms, against 269 to 402 with it (three
  starts each). The largest group of classes loaded in it is the JSON library's.
- **`tenavu-errors` now prepares part of that path at the deployment**, which the table does not have
  ([its limits](https://github.com/tenavu/tenavu-errors/blob/main/docs/limits.md#how-it-behaves-at-the-edges)).
  In another run the same day, six starts on each side and two successful requests before the failure
  in place of three, the first failure took 518 ms (288 to 765) without that change and 133 ms (92 to
  223) with it; the second one stayed at about 49 ms.

The runs with one part off used the same applications repackaged without Mule's pre-parsed
configuration (`artifact.ast`), which makes the first failure faster: compare them with each other and
not with the tables. Not measured: concurrent calls, and `tenavu-logger` without the other two. The
scripts, of CloudHub too, are in no repository. The setup on CE differs from `layers/` as published in
the broker (in memory), the log file, the start command (512 MB of heap, no wrapper) and the
architecture (native ARM).

### The first request, with the first event prepared at the deployment

The tables above are from before this. `tenavu-logger` and `tenavu-audit` now build one made-up
execution at the deployment and write none of it, as `tenavu-errors` does with a failure, so that the
first request does not wait for their classes to load. Measured on 2026-12-13, six starts on each side, the same
13 flows on every side, `tenavu-errors` of 12-13 on both sides with connectors; the CloudHub and CE setups are those above.
First request, median and range in milliseconds:

| Where | without | with, before | with, prepared |
|---|---|---|---|
| CloudHub 2.0, 0.1 vCore each | 4,753 (4,442 to 5,514) | 7,410 (6,483 to 7,935) | 6,400 (5,718 to 7,046) |
| Mule CE, 0.5 CPU each | 1,356 (1,245 to 1,545) | 3,326 (2,830 to 3,410) | 2,291 (2,035 to 2,558) |

- **The first request got about 1 s shorter in both places.** On CloudHub the two ranges with the
  connectors overlap.
- **It still pays about 1.6 s more than without the connectors on CloudHub**, 0.9 on CE. In one start on
  CE, the first request then loaded none of the JSON library's classes (79 to 142 in each application
  before) and about 10 of the connectors' own; what remains is probably mostly Mule's, which evaluates the
  parameters of the operations and runs them for the first time (its share was not timed).
- **The work moves to the start.** On CE the start used about 1 s more of CPU, over the three
  applications together (31.7 s to 32.8 at the median), less than the starts differ among themselves. On CloudHub no
  difference could be seen in the time until the applications were running (68 to 106 s before, 69 to
  103 prepared).

Not measured: other sizes of vCore, and each connector prepared without the other.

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

## Execution summary

Measured on 2026-12-05, same machine, forks and iterations as the JMH table above. The end
(`EventBenchmark`):

| Case | What | us |
|---|---|---|
| `endJson` | `server.end` with duration, status and outcome, no summary: built, masked, written to the logger | 4.09 ± 0.11 |
| `endSummaryJson` | the same with the summary of 3 stages and 3 HTTP calls, made from the record | 9.53 ± 0.13 |
| `endFullSummaryJson` | the same with 20 stages and 20 calls (about 5 KB, under the size limit) | 39.7 ± 0.7 |

So the summary of a small execution adds about 5 us to its end, mostly the masking of its strings,
and a full one about 35 us.

Recording (`FlowStartsBenchmark`). One map, with one lock, serves the application, so each case runs
on one thread and on 8 that do nothing else; the figures are the time of one pass of one thread:

| Case | What a pass does | 1 thread, us | 8 threads, us |
|---|---|---|---|
| `stageNoStartHeld` | a stage with no start held: returns before the lock | 0.003 ± 0.001 | 0.004 ± 0.001 |
| `stageNoStartOfItsOwn` | a stage of an execution with no start while another's is held: the lock and the look-up | 0.009 ± 0.001 | 0.321 ± 0.011 |
| `recordNothing` | a start and the end's take, nothing recorded | 0.083 ± 0.002 | 1.77 ± 0.33 |
| `recordSummary` | a start, 3 stages, 3 call entries (made in the pass) and the take: 8 turns of the lock | 0.534 ± 0.003 | 13.4 ± 2.0 |

So on one thread the summary of 3 stages and 3 calls costs about half a microsecond to record. With
8 threads that only record, they wait for the lock: about 13 us for each such execution, or some
600,000 executions a second between them. A flow does other work between its turns of the lock, so
it contends far less than this; that was not measured. With no start held (no `server.start` or
`consumer.start` and automatic flows off) a stage or a call does not touch the lock.

Not measured: the size drops of an end over 7168 bytes (each step serialises the event again), the
reading of an error and its location, the reading of a call's fields when its events are below the
level (see [fields per connector](#fields-per-connector-sw-335-spike) for those reads), and the
whole of it inside a running Mule application: no MUnit loop was run with the summary on and off,
under load or not.

## Execution summaries held

At most 20,000 stages and calls are held across executions, beside at most 10,000 starts.
`SummaryMemory` (`src/bench/java`) fills `FlowStarts` to that bound and reads the used heap after
`System.gc()`, less the same executions with their starts alone (Temurin 17.0.21, default heap
settings; measured on 2026-12-05). Every string is its own object, so these are upper figures: in
an application the paths, names and connectors mostly come from the configuration and are shared.
ASCII only: other text can take twice as much.

| Content | Executions | Heap of the summaries at 20,000 entries |
|---|---|---|
| 10 stages and 10 calls each, short names and paths | 1,000 | 8 MB (about 400 bytes an entry) |
| the same, every string at its limit | 1,000 | 15 MB |
| 2 calls each, short names and paths | 10,000 | 16 MB (the lists of each execution weigh more) |
| 2 calls each, every string at its limit | 10,000 | 29 MB |

So the bound is about 8 to 30 MB of heap. It is reached only with that much in progress, or with
ends that never come. The starts themselves, with what their execution shares, took 2 MB at 10,000.
Not measured: the heap of a running application, and the 1,000 ids of the closed executions,
remembered apart (an id each).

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
starts for each application), and the JMH run about five minutes.

```bash
# both, after the whole build (Java 17 form of the build)
(JAVA_HOME=$(mise where java@temurin-17) && export JAVA_HOME && mvn -Pbench verify)

# only the heap of the summaries
(JAVA_HOME=$(mise where java@temurin-17) && export JAVA_HOME && mvn -Pbench test-compile exec:exec@memory)

# only JMH
(JAVA_HOME=$(mise where java@temurin-17) && export JAVA_HOME && mvn -Pbench test-compile exec:exec@jmh)

# only the debug session cases: JMH takes a pattern, so run it from the classpath of the profile
(JAVA_HOME=$(mise where java@temurin-17) && export JAVA_HOME && mvn -Pbench test-compile dependency:build-classpath -Dmdep.outputFile=target/cp.txt -Dmdep.includeScope=test \
  && java -classpath "target/classes:target/test-classes:$(cat target/cp.txt)" org.openjdk.jmh.Main \
  -jvmArgsAppend -Dslf4j.provider=com.tenavu.logger.internal.policy.CapturingLogs 'EventBenchmark.(infoContextJson|infoContextJsonNoSession|infoContextJsonSessionNoMatch|gateAndMatchNoMatch|markClientNoMatch)$')

# only the loops, after a build that installed the connector
(JAVA_HOME=$(mise where java@temurin-17) && export JAVA_HOME && mvn -Pbench invoker:run@loops)
```

`-Dinvoker.test=<application>` runs one loop alone. The loops print lines that start with `LOOP`; the JMH table comes at the end of its run. JMH is in the
test scope of the profile `bench` only: it is not a dependency of the connector and is not shipped.
