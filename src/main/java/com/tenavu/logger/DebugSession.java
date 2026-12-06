/*
 * The debug session (contract section 1, "Debug session"; openspec change add-debug-session): the
 * detail of DEBUG for the executions of one client, one record or one request, for a limited time.
 * Two halves. The properties (Config, parsed and checked at deployment, plain Java) and the state
 * of a running application (this class): the values, the gate, the match, and the cap of extra
 * lines for each value. Why a class of its own: one place holds the order the contract fixes (the
 * gate, whether the event matches, whether a matched value is below its cap, only then what DEBUG
 * adds), and every rule of it is tested with an injected clock and a logger that says whether DEBUG
 * is enabled. Cost: with no session on, the gate is the read of one volatile field. What can go
 * wrong: a wrong property throws IllegalArgumentException naming the property, which fails the
 * deployment; no message and no warning of this class holds a configured value.
 */
package com.tenavu.logger;

import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.slf4j.Logger;

/** The debug session of one application. */
final class DebugSession {

  static final String CLIENT_IDS = "tenavu.debug.client_ids";
  static final String BUSINESS_KEYS = "tenavu.debug.business_keys";
  static final String CORRELATION_IDS = "tenavu.debug.correlation_ids";
  static final String UNTIL = "tenavu.debug.until";
  /** The category the extra line goes to, a child of tenavu.logger. */
  static final String CATEGORY = "debug";
  /** At most this many extra lines for each configured value in each running instance. */
  static final int CAP = 1_000;
  /** At most this many values in the three lists together. */
  static final int MAX_VALUES = 10;
  static final Duration MAX_AHEAD = Duration.ofHours(24);
  /** The header the client is read from. */
  static final String CLIENT_ID_HEADER = "client_id";

  private static final Pattern INSTANT = Pattern.compile("([0-9]{4})-([0-9]{2})-([0-9]{2})T([0-9]{2}):([0-9]{2}):"
      + "([0-9]{2})(?:\\.([0-9]{1,9}))?(?:Z|([+-])([0-9]{2}):([0-9]{2}))");

  /**
   * The parsed properties: each list without empty entries or repeats, the end, whether the
   * session is on now, and whether a past end with a value left it off.
   */
  record Config(List<String> clientIds, List<String> businessKeys, List<String> correlationIds, Instant until,
      boolean on, boolean past) {

    static final Config OFF = new Config(List.of(), List.of(), List.of(), null, false, false);

    int count() {
      return clientIds.size() + businessKeys.size() + correlationIds.size();
    }
  }

  /**
   * Reads and checks the properties at the moment {@code now} of the deployment. Throws
   * IllegalArgumentException, naming the properties and never a value, for a value with no end, an
   * end that does not follow the contract's grammar or is more than 24 hours ahead (checked also
   * with no value), or more than 10 values.
   */
  static Config parse(Function<String, Optional<String>> property, Instant now) {
    List<String> clients = list(property.apply(CLIENT_IDS).orElse(""));
    List<String> keys = list(property.apply(BUSINESS_KEYS).orElse(""));
    List<String> correlations = list(property.apply(CORRELATION_IDS).orElse(""));
    String text = trim(property.apply(UNTIL).orElse(""));
    Instant until = text.isEmpty() ? null : instant(text);
    int count = clients.size() + keys.size() + correlations.size();
    if (count > MAX_VALUES) {
      throw new IllegalArgumentException(CLIENT_IDS + ", " + BUSINESS_KEYS + " and " + CORRELATION_IDS
          + " hold more than " + MAX_VALUES + " values in all");
    }
    if (count > 0 && until == null) {
      throw new IllegalArgumentException(UNTIL + " is required when " + CLIENT_IDS + ", " + BUSINESS_KEYS
          + " or " + CORRELATION_IDS + " has a value");
    }
    if (until != null && until.compareTo(now.plus(MAX_AHEAD)) > 0) {
      throw new IllegalArgumentException(UNTIL + " is more than 24 hours ahead");
    }
    boolean live = count > 0 && until.isAfter(now);
    return new Config(clients, keys, correlations, until, live, count > 0 && !live);
  }

  /** The end as {@code YYYY-MM-DDThh:mm:ss[.f1-9](Z|+hh:mm|-hh:mm)}, checked here, not by a lenient parser. */
  private static Instant instant(String text) {
    Matcher match = INSTANT.matcher(text);
    if (!match.matches()) {
      throw new IllegalArgumentException(UNTIL + " must be an instant as 2026-12-06T18:00:00Z or "
          + "2026-12-06T15:00:00-03:00");
    }
    try {
      int year = Integer.parseInt(match.group(1));
      if (year < 1) {
        throw new IllegalArgumentException(UNTIL + " must have a year from 0001 to 9999");
      }
      LocalDate date = LocalDate.of(year, Integer.parseInt(match.group(2)), Integer.parseInt(match.group(3)));
      String fraction = match.group(7) == null ? "" : (match.group(7) + "000000000").substring(0, 9);
      LocalDateTime time = date.atTime(Integer.parseInt(match.group(4)), Integer.parseInt(match.group(5)),
          Integer.parseInt(match.group(6)), fraction.isEmpty() ? 0 : Integer.parseInt(fraction));
      ZoneOffset offset = ZoneOffset.UTC;
      if (match.group(8) != null) {
        int hours = Integer.parseInt(match.group(9));
        int minutes = Integer.parseInt(match.group(10));
        if (minutes > 59 || hours > 18 || hours == 18 && minutes > 0) {
          throw new IllegalArgumentException(UNTIL + " must have an offset within 18:00");
        }
        int seconds = hours * 3600 + minutes * 60;
        offset = ZoneOffset.ofTotalSeconds("-".equals(match.group(8)) ? -seconds : seconds);
      }
      return time.toInstant(offset);
    } catch (DateTimeException e) {
      throw new IllegalArgumentException(UNTIL + " must be a valid date and time");
    }
  }

  /** The values of one list: trimmed, empty ones dropped, a repeat counted once. */
  private static List<String> list(String value) {
    Set<String> values = new LinkedHashSet<>();
    for (String entry : value.split(",", -1)) {
      String trimmed = trim(entry);
      if (!trimmed.isEmpty()) {
        values.add(trimmed);
      }
    }
    return List.copyOf(values);
  }

  /**
   * Whether an original has an extra line (contract section 1, "No empty line"): none for one written
   * at DEBUG or TRACE, whose line is the one there is, and none when DEBUG adds no field; an original
   * at DEBUG or TRACE that is not written has its extra line.
   */
  static boolean line(Severity original, boolean written, boolean adds) {
    return adds && !(written && original.isDiagnostic());
  }

  /** Trims U+0009, U+000A, U+000C, U+000D and U+0020 only, as a business key is. */
  static String trim(String text) {
    int start = 0;
    int end = text.length();
    while (start < end && blank(text.charAt(start))) {
      start++;
    }
    while (end > start && blank(text.charAt(end - 1))) {
      end--;
    }
    return text.substring(start, end);
  }

  private static boolean blank(char c) {
    return c == '\t' || c == '\n' || c == '\f' || c == '\r' || c == ' ';
  }

  // The running session

  /** The three kinds of value, each with the property it comes from. */
  private enum Kind {
    CLIENT(CLIENT_IDS), BUSINESS_KEY(BUSINESS_KEYS), CORRELATION_ID(CORRELATION_IDS);

    private final String property;

    Kind(String property) {
      this.property = property;
    }
  }

  /** One configured value, with the lines it has had and whether its cap was said. */
  private static final class Value {
    private final String text;
    private final Kind kind;
    private final AtomicInteger lines = new AtomicInteger();
    private final AtomicBoolean said = new AtomicBoolean();

    private Value(String text, Kind kind) {
      this.text = text;
      this.kind = kind;
    }

    /** Counts one line unless the value is at its cap; the count never passes it. */
    private boolean count() {
      int now;
      do {
        now = lines.get();
        if (now >= CAP) {
          return false;
        }
      } while (!lines.compareAndSet(now, now + 1));
      return true;
    }

    private boolean stopped() {
      return lines.get() >= CAP;
    }
  }

  /** The values an event matched. */
  static final class Match {
    private final Value[] values;

    private Match(Value[] values) {
      this.values = values;
    }
  }

  /** A match below its cap, asked for: counting it is a second step, when the line is handed over. */
  final class Ticket {
    private final Match match;

    private Ticket(Match match) {
      this.match = match;
    }

    /**
     * Counts the line for each matched value below its cap and says whether any was: false when
     * every matched value is stopped by now (another thread took the last line).
     */
    boolean commit() {
      boolean counted = false;
      for (Value value : match.values) {
        if (value.count()) {
          counted = true;
        } else {
          stopped(value);
        }
      }
      return counted;
    }
  }

  /** What the session holds once configured; replaced whole, so a reader sees one or the other. */
  private static final class State {
    static final State OFF = new State(Config.OFF, null);

    private final Config config;
    private final Logger logger;
    private final boolean on;
    private final Instant until;
    private final Map<String, Value> clients;
    private final Map<String, Value> keys;
    private final Map<String, Value> correlations;

    private State(Config config, Logger logger) {
      this.config = config;
      this.logger = logger;
      this.on = config.on();
      this.until = config.until();
      this.clients = values(config.clientIds(), Kind.CLIENT);
      this.keys = values(config.businessKeys(), Kind.BUSINESS_KEY);
      this.correlations = values(config.correlationIds(), Kind.CORRELATION_ID);
    }

    private static Map<String, Value> values(List<String> texts, Kind kind) {
      Map<String, Value> map = new java.util.HashMap<>();
      if (kind != null) {
        texts.forEach(text -> map.put(text, new Value(text, kind)));
      }
      return Map.copyOf(map);
    }
  }

  /** A session never configured, for what runs without one. */
  static final DebugSession NONE = new DebugSession(Instant::now, message -> { });

  private final Supplier<Instant> clock;
  private final Consumer<String> warnings;
  private volatile State state = State.OFF;

  /** {@code warnings} receives the text of each warning: it never holds a configured value. */
  DebugSession(Supplier<Instant> clock, Consumer<String> warnings) {
    this.clock = clock;
    this.warnings = warnings;
  }

  /**
   * Sets the session from the properties, at deployment, and says what the deployment must say:
   * a session that is on (how many values and until when, never the values), one with a past end,
   * and one whose category {@code logger} does not have DEBUG enabled. The runtime makes one
   * instance of each component and each loads the properties, so the same properties again change
   * nothing and warn again of nothing, and the counts go on.
   */
  synchronized void configure(Config config, Logger logger) {
    State held = state;
    if (held.config.equals(config)) {
      return;
    }
    state = new State(config, logger);
    if (config.past()) {
      warnings.accept("the debug session is off: " + UNTIL + " has passed, and writes no extra line");
    } else if (config.on()) {
      warnings.accept("a debug session is on for " + config.count() + " value" + (config.count() == 1 ? "" : "s")
          + " until " + config.until() + " (at most " + CAP + " extra lines for each value in each instance)");
      if (!logger.isDebugEnabled()) {
        warnings.accept("the debug session is on but the logger " + Categories.ROOT + "." + CATEGORY
            + " does not have DEBUG enabled: no extra line is written until it does");
      }
    }
  }

  /** Whether a session was set and is not past: one volatile read, the whole cost of an event with none. */
  boolean active() {
    return state.on;
  }

  /**
   * The gate (contract section 1, "Order"): a session is on, {@code tenavu.logger.debug} has DEBUG
   * enabled and the end has not passed, at this moment. Asked before anything is read, matched or counted.
   */
  boolean open() {
    State now = state;
    return now.on && now.logger.isDebugEnabled() && clock.get().isBefore(now.until);
  }

  /**
   * Whether matching needs the business key of an event before it can match: the session holds keys.
   * A session of client ids or correlation ids matches without it, and looks it up only for a line it
   * is going to write.
   */
  boolean trailNeeded() {
    return !state.keys.isEmpty();
  }

  /** Whether the session holds a client id to read at a start. */
  boolean hasClients() {
    return !state.clients.isEmpty();
  }

  /** The kinds of a match, in the contract's words and in the order of its list. */
  List<String> kindsOf(Match match) {
    List<String> kinds = new ArrayList<>();
    for (Value value : match.values) {
      kinds.add(switch (value.kind) {
        case CORRELATION_ID -> "correlation_id";
        case BUSINESS_KEY -> "business_key";
        case CLIENT -> "client_id";
      });
    }
    return kinds;
  }

  /** The logger of the extra lines; null before the session is configured. */
  Logger logger() {
    return state.logger;
  }

  /**
   * The values this event matches, by exact comparison: the correlation id, the business key it
   * carries (null when it has none), and the client id the execution was marked with at its start.
   * Null when none matches. Nothing is looked up for a kind with no value.
   */
  Match match(String correlationId, String businessKey, BusinessKeys marks, String eventId) {
    State now = state;
    Value correlation = correlationId == null || now.correlations.isEmpty() ? null : now.correlations.get(correlationId);
    Value key = businessKey == null || now.keys.isEmpty() ? null : now.keys.get(businessKey);
    String mark = now.clients.isEmpty() || eventId == null ? null : marks.client(eventId);
    Value client = mark == null ? null : now.clients.get(mark);
    int count = (correlation == null ? 0 : 1) + (key == null ? 0 : 1) + (client == null ? 0 : 1);
    if (count == 0) {
      return null;
    }
    Value[] matched = new Value[count];
    int next = 0;
    if (correlation != null) {
      matched[next++] = correlation;
    }
    if (key != null) {
      matched[next++] = key;
    }
    if (client != null) {
      matched[next] = client;
    }
    return new Match(matched);
  }

  /**
   * Asks the cap: a ticket when at least one matched value is below it, null when every one is
   * stopped. The first match of a stopped value warns, naming the property, once for each value.
   */
  Ticket ask(Match match) {
    boolean below = false;
    for (Value value : match.values) {
      if (value.stopped()) {
        stopped(value);
      } else {
        below = true;
      }
    }
    return below ? new Ticket(match) : null;
  }

  private void stopped(Value value) {
    if (value.said.compareAndSet(false, true)) {
      warnings.accept("a value of " + value.kind.property + " reached " + CAP + " extra lines: no more are written "
          + "for it in this instance until the application restarts");
    }
  }

  /**
   * Counts and writes a line that was asked for: handed to {@code tenavu.logger.debug} at DEBUG,
   * after the gate and the cap passed. A filter that drops it later does not give the count back.
   */
  void emit(Ticket ticket, LogEvent.Built line, Warnings sink) {
    if (ticket.commit()) {
      EventWriter.write(state.logger, Severity.DEBUG, line, sink);
    }
  }

  /** A line held with its start: the gate and the cap are asked again, now it is written. */
  void emitHeld(Match match, LogEvent.Built line, Warnings sink) {
    if (!open()) {
      return;
    }
    Ticket ticket = ask(match);
    if (ticket != null) {
      emit(ticket, line, sink);
    }
  }

  /**
   * Reads {@code client_id} at a start and marks the execution when the one header is a configured
   * value. A header that arrives more than once gives no match. The caller asked the gate. The
   * mark is made whether or not the start is written, and held beside the business key.
   */
  void markClient(String eventId, Object messageAttributes, ContextReader reader, BusinessKeys marks,
      Warnings sink) {
    State now = state;
    if (now.clients.isEmpty() || eventId == null) {
      return;
    }
    if (reader.read(messageAttributes, "getHeaders", CLIENT_IDS, sink) instanceof Map<?, ?> headers) {
      List<String> values = ContextReader.header(headers, CLIENT_ID_HEADER);
      if (values.size() == 1 && now.clients.containsKey(values.get(0))) {
        marks.mark(eventId, values.get(0), sink);
      }
    }
  }

  /** What an event asks of the session: bound to its correlation id, key and execution. */
  Probe probe(String correlationId, String businessKey, BusinessKeys marks, String eventId) {
    return state.on ? new Probe(this, correlationId, businessKey, marks, eventId) : Probe.OFF;
  }

  /** The session as one event sees it. */
  static final class Probe {

    /** No session: it asks nothing and writes nothing. */
    static final Probe OFF = new Probe(null, null, null, null, null);

    private final DebugSession session;
    private final String correlationId;
    private final String businessKey;
    private final BusinessKeys marks;
    private final String eventId;

    private Probe(DebugSession session, String correlationId, String businessKey, BusinessKeys marks,
        String eventId) {
      this.session = session;
      this.correlationId = correlationId;
      this.businessKey = businessKey;
      this.marks = marks;
      this.eventId = eventId;
    }

    /** The gate. */
    boolean on() {
      return session != null && session.open();
    }

    /** A ticket when the event matches a value below its cap; null otherwise. */
    Ticket ask() {
      Match match = session.match(correlationId, businessKey, marks, eventId);
      return match == null ? null : session.ask(match);
    }

    void write(Ticket ticket, LogEvent.Built line, Warnings sink) {
      session.emit(ticket, line, sink);
    }
  }

  // For tests

  /** The lines counted for a value, whatever its kind. */
  int lines(String text) {
    State now = state;
    for (Map<String, Value> map : List.of(now.clients, now.keys, now.correlations)) {
      if (map.containsKey(text)) {
        return map.get(text).lines.get();
      }
    }
    return -1;
  }

  /** Sets the lines counted for a value, as if they had been written. */
  void preset(String text, int lines) {
    State now = state;
    for (Map<String, Value> map : List.of(now.clients, now.keys, now.correlations)) {
      if (map.containsKey(text)) {
        map.get(text).lines.set(lines);
      }
    }
  }

  /** The texts of the matched values that are at their cap. */
  List<String> stoppedOf(Match match) {
    List<String> stopped = new ArrayList<>();
    for (Value value : match.values) {
      if (value.stopped()) {
        stopped.add(value.text);
      }
    }
    return stopped;
  }
}
