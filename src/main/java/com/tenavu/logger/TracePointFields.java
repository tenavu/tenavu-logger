/*
 * What each trace point fills by itself from the Mule event (contract section 1, "Trace points",
 * "Durations", "Outcome", "DEBUG", "Query"). Why: plain Java over references the operation
 * hands over, so every row of the table is tested without a runtime. Light by rule: a field is
 * read only when its trace point needs it, and the DEBUG extras only for an event written at
 * DEBUG or TRACE. What can go wrong: nothing is thrown; what cannot be read is left out, with
 * a warning that never holds a value (except a field the runtime simply does not hold).
 */
package com.tenavu.logger;

import com.tenavu.logger.internal.policy.DataPolicy;

import java.io.ByteArrayOutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.regex.Pattern;

import org.mule.runtime.api.component.Component;
import org.mule.runtime.api.component.location.ConfigurationComponentLocator;
import org.mule.runtime.api.component.location.Location;
import org.mule.runtime.api.message.Error;
import org.mule.runtime.api.message.ErrorType;
import org.mule.runtime.api.message.Message;

/** Derives the fields of a trace point. */
final class TracePointFields {

  /** What the runtime already holds of the payload; nothing here reads it. */
  record Held(OptionalLong byteLength, String mediaType) {
    static final Held NONE = new Held(OptionalLong.empty(), null);
  }

  /** The location of a component of the configuration. */
  record Place(String file, Integer line, String path) {
  }

  /** What one call gives a trace point; any reference may be null. */
  record Inputs(String tracePoint, Severity severity, Object messageAttributes, Held payload, Object error,
      Object status, Long durationMs, Triggers.Source source, List<String> headers,
      Function<String, Place> places, String outcomeCategory, String outcome, Object failedStatuses,
      Problem problem) {

    /** The inputs of a call that gives no outcome, failed statuses or problem. */
    Inputs(String tracePoint, Severity severity, Object messageAttributes, Held payload, Object error,
        Object status, Long durationMs, Triggers.Source source, List<String> headers,
        Function<String, Place> places, String outcomeCategory) {
      this(tracePoint, severity, messageAttributes, payload, error, status, durationMs, source, headers, places,
          outcomeCategory, null, null, null);
    }

    /** The inputs of a call that gives no outcomeCategory. */
    Inputs(String tracePoint, Severity severity, Object messageAttributes, Held payload, Object error,
        Object status, Long durationMs, Triggers.Source source, List<String> headers,
        Function<String, Place> places) {
      this(tracePoint, severity, messageAttributes, payload, error, status, durationMs, source, headers, places,
          null);
    }
  }

  /**
   * The business key of the execution at one event: null when it has none; {@code masked} when
   * this start was given or received a key the data policy would change.
   */
  record Trail(String businessKey, boolean masked) {
    static final Trail NONE = new Trail(null, false);
  }

  /**
   * The fields, the outcome to use when the application gives none, the keys the point owns, the
   * outcome category the application gave, when this point takes it, whether a failed part of a
   * partial is technical, and the response body of the error, not yet read.
   */
  record Derived(Map<String, Object> fields, String outcome, List<String> maskedPaths, Set<String> keys,
      String prefix, String category, boolean technicalParts, ContentReader.Source upstream) {
    static final Derived NONE = new Derived(Map.of(), null, List.of(), Set.of(), null, null);

    /** What is derived for an event that is neither an error nor a partial end. */
    Derived(Map<String, Object> fields, String outcome, List<String> maskedPaths, Set<String> keys,
        String prefix, String category) {
      this(fields, outcome, maskedPaths, keys, prefix, category, false, null);
    }

    boolean reserves(String key) {
      return keys.contains(key) || prefix != null && key.startsWith(prefix);
    }
  }

  static final int MESSAGE_LIMIT = 500;
  static final String PARTIAL = "partial";
  private static final String HEADER_PREFIX = "http.request.header.";
  private static final Pattern MEDIA_TYPE = Pattern.compile("[a-z0-9!#$&^_.+-]+/[a-z0-9!#$&^_.+-]+");
  private static final String CLIENT_ID_HEADER = "client_id";
  private static final String LENGTH_HEADER = "content-length";
  private static final Set<String> CATEGORIES = Set.of("business", "technical");
  /** The statuses from 400 to 499 that say access or load, not that the request was refused. */
  private static final Set<Integer> TECHNICAL_CLIENT_STATUSES = Set.of(401, 403, 407, 408, 429);

  private final ContextReader reader;

  TracePointFields(ContextReader reader) {
    this.reader = reader;
  }

  Derived derive(Inputs in, Warnings warnings) {
    String point = in.tracePoint();
    String category = givenCategory(in.outcomeCategory(), point, warnings);
    if (point == null || !TracePoints.ALL.contains(point) || TracePoints.isCall(point)) {
      return Derived.NONE;
    }
    Map<String, Object> fields = new LinkedHashMap<>();
    List<String> masked = new ArrayList<>();
    String outcome = null;
    Set<String> keys = Set.of();
    String prefix = null;
    boolean technicalParts = false;
    ContentReader.Source upstream = null;
    switch (point) {
      case TracePoints.SERVER_START -> {
        keys = Set.of("http.request.method", "http.route", "http.request.body.size", "url.query");
        prefix = HEADER_PREFIX;
        serverStart(in, fields, masked, warnings);
      }
      case TracePoints.SERVER_END -> {
        keys = Set.of("http.response.status_code", "http.response.body.size");
        Integer status = status(in.status(), warnings);
        put(fields, "http.response.status_code", status);
        in.payload().byteLength().ifPresent(size -> fields.put("http.response.body.size", size));
        outcome = outcome(point, status, in.error() != null);
      }
      case TracePoints.CONSUMER_START -> {
        keys = Set.of("messaging.system.name", "messaging.destination.name", "messaging.message.body.size");
        consumerStart(in, fields, warnings);
      }
      case TracePoints.CONSUMER_END -> outcome = outcome(point, null, in.error() != null);
      case TracePoints.ERROR -> {
        upstream = errorPoint(in, fields, warnings);
        if (in.problem() != null) {
          fields.putAll(in.problem().fields());
          put(fields, "http.response.status_code", status(in.status(), warnings));
        }
        Set<String> owned = new HashSet<>(Set.of("error.type", "exception.message", "code.file.path",
            "code.line.number", "exception.stacktrace"));
        // Only when filled: without them an attribute of the application passes as before.
        owned.addAll(fields.keySet());
        keys = owned;
      }
      default -> {
        // internal: nothing.
      }
    }
    if (TracePoints.endsFlow(point)) {
      put(fields, "tenavu.duration_ms", in.durationMs());
      if (PARTIAL.equals(in.outcome())) {
        outcome = PARTIAL;
        technicalParts = technical(in.failedStatuses(), warnings);
      }
    }
    if (TracePoints.isFlow(point) && !TracePoints.CONSUMER_END.equals(point)) {
      put(fields, "tenavu.media_type", mediaType(in.payload().mediaType()));
    }
    return new Derived(fields, outcome, masked, keys, prefix, category, technicalParts, upstream);
  }

  /**
   * Whether any of the statuses the failed parts of a partial answered is technical (contract
   * section 1, "Outcome category"). What is not a list, or not a status, is ignored with a warning.
   */
  private static boolean technical(Object statuses, Warnings warnings) {
    if (statuses == null) {
      return false;
    }
    boolean technical = false;
    boolean ignored = !(statuses instanceof List<?>);
    if (statuses instanceof List<?> list) {
      for (Object one : list) {
        Integer status = usable(one);
        ignored |= status == null;
        technical |= status != null && (status >= 500 || TECHNICAL_CLIENT_STATUSES.contains(status));
      }
    }
    if (ignored) {
      warnings.warn("failedStatuses", "value",
          "failedStatuses is ignored where it is not a list of statuses from 100 to 599");
    }
    return technical;
  }

  private static String givenCategory(String given, String point, Warnings warnings) {
    if (given == null || given.isEmpty()) {
      return null;
    }
    if (!TracePoints.endsFlow(point)) {
      warnings.warn("outcomeCategory", "point",
          "outcomeCategory is ignored: it is used only on server.end and consumer.end");
    } else if (!CATEGORIES.contains(given)) {
      warnings.warn("outcomeCategory", "value", "outcomeCategory is ignored: it is business or technical");
    } else {
      return given;
    }
    return null;
  }

  // The business key

  /**
   * The key of the execution at this event. A start takes the application's key, or else adopts
   * the one received when {@code adopt} is on and the execution holds none; a usable key replaces
   * what is held under its own event id, and a start without one removes nothing. An end counts
   * the key as ended. Run also for a
   * level that is not enabled: later events need the key. Nothing is thrown: what fails leaves
   * the key already held, or none.
   */
  Trail trail(String eventId, String tracePoint, ContentReader.Source given, Object messageAttributes,
      boolean adopt, BusinessKeys keys, DataPolicy policy, Warnings warnings) {
    try {
      return taken(eventId, tracePoint, given, messageAttributes, adopt, keys, policy, warnings);
    } catch (RuntimeException | StackOverflowError e) {
      // The class only: the message can quote the value.
      warnings.warn("businessKey", "failed",
          "the business key could not be taken (" + e.getClass().getName() + ")");
      String held = keys.find(eventId);
      return held == null ? Trail.NONE : new Trail(held, false);
    }
  }

  private Trail taken(String eventId, String tracePoint, ContentReader.Source given, Object messageAttributes,
      boolean adopt, BusinessKeys keys, DataPolicy policy, Warnings warnings) {
    if (!TracePoints.startsFlow(tracePoint)) {
      // Read only to say so: a null typed as JSON arrives as text, and is not a key given.
      if (BusinessKey.scalar(given) != null) {
        warnings.warn("businessKey", "point",
            "businessKey is ignored: it is used only on server.start and consumer.start");
      }
      String key = TracePoints.endsFlow(tracePoint) ? keys.end(eventId) : keys.find(eventId);
      return key == null ? Trail.NONE : new Trail(key, false);
    }
    String key = null;
    Object own = BusinessKey.scalar(given);
    if (own != null) {
      key = BusinessKey.value(own);
      if (key == null) {
        warnings.warn("businessKey", "value", "businessKey is left out: not a string, boolean or whole number "
            + "of 1 to " + BusinessKey.MAX_CODE_POINTS + " characters");
      }
    }
    if (key == null && adopt && keys.find(eventId) == null) {
      key = received(tracePoint, messageAttributes, warnings);
    }
    boolean masked = key != null && !BusinessKey.passes(policy, key);
    // Without a usable key what is held stays: every later event of the execution carries it.
    if (key != null && !masked) {
      keys.put(eventId, key, warnings);
    }
    // The one just taken, or the one the execution already held.
    String held = keys.find(eventId);
    if (masked && held != null) {
      // The event carries the held key, so masked_fields cannot say that this one was refused.
      warnings.warn("businessKey", "policy",
          "businessKey is left out: the data policy would change it; the key already held stays");
    }
    return new Trail(held, masked && held == null);
  }

  /** The key the caller sent: the request header, or the JMS user property; null when none. */
  private String received(String tracePoint, Object attributes, Warnings warnings) {
    Object value = null;
    try {
      if (TracePoints.SERVER_START.equals(tracePoint)) {
        if (reader.read(attributes, "getHeaders", BusinessKey.FIELD, warnings) instanceof Map<?, ?> headers) {
          List<String> values = ContextReader.header(headers, BusinessKey.HEADER);
          if (values.size() > 1) {
            warnings.warn(BusinessKey.FIELD, "twice", "the received business key is not adopted: "
                + "the header arrived more than once");
            return null;
          }
          value = values.isEmpty() ? null : values.get(0);
        }
      } else {
        Object properties = reader.read(attributes, "getProperties", BusinessKey.FIELD, warnings);
        if (reader.read(properties, "getUserProperties", BusinessKey.FIELD, warnings) instanceof Map<?, ?> user) {
          value = user.get(BusinessKey.PROPERTY);
        }
      }
    } catch (RuntimeException | LinkageError e) {
      warnings.warn(BusinessKey.FIELD, "context", "the received business key could not be read ("
          + e.getClass().getName() + ")");
      return null;
    }
    if (value == null) {
      return null;
    }
    String key = BusinessKey.received(value);
    if (key == null) {
      warnings.warn(BusinessKey.FIELD, "received", "the received business key is not adopted: "
          + "not a value of 1 to " + BusinessKey.MAX_CODE_POINTS + " characters without a comma");
    }
    return key;
  }

  // server.start

  private void serverStart(Inputs in, Map<String, Object> fields, List<String> masked, Warnings warnings) {
    Object attributes = in.messageAttributes();
    if (!reader.has(attributes, "getMethod")) {
      return;
    }
    put(fields, "http.request.method", reader.text(attributes, "getMethod", "http.request.method", warnings));
    put(fields, "http.route", reader.text(attributes, "getListenerPath", "http.route", warnings));
    Map<?, ?> headers = reader.read(attributes, "getHeaders", "tenavu.client.id", warnings) instanceof Map<?, ?> map
        ? map : null;
    if (headers != null) {
      List<String> clientId = ContextReader.header(headers, CLIENT_ID_HEADER);
      if (!clientId.isEmpty() && !clientId.get(0).isEmpty()) {
        fields.put("tenavu.client.id", clientId.get(0));
      }
    }
    OptionalLong size = in.payload().byteLength();
    if (size.isPresent()) {
      fields.put("http.request.body.size", size.getAsLong());
    } else if (headers != null) {
      Long length = length(ContextReader.header(headers, LENGTH_HEADER));
      put(fields, "http.request.body.size", length);
    }
    if (in.severity().isDiagnostic()) {
      if (headers != null) {
        for (String name : in.headers()) {
          // A floor name never goes through, even when the list names it.
          List<String> values = DataPolicy.isFloorName(name) ? List.of() : ContextReader.header(headers, name);
          if (!values.isEmpty()) {
            fields.put(HEADER_PREFIX + name, values);
          }
        }
      }
      String query = reader.text(attributes, "getQueryString", "url.query", warnings);
      if (query != null) {
        Query redacted = redact(query);
        fields.put("url.query", redacted.text());
        if (redacted.masked()) {
          masked.add("url.query");
        }
      }
    }
  }

  private static Long length(List<String> values) {
    if (values.isEmpty()) {
      return null;
    }
    try {
      long length = Long.parseLong(values.get(0).trim());
      return length >= 0 ? length : null;
    } catch (NumberFormatException e) {
      return null;
    }
  }

  // consumer.start

  private void consumerStart(Inputs in, Map<String, Object> fields, Warnings warnings) {
    Triggers.Source source = in.source() == null ? Triggers.OTHER : in.source();
    fields.put("tenavu.trigger", source.trigger());
    if (source.system() == null) {
      return;
    }
    fields.put("messaging.system.name", source.system());
    in.payload().byteLength().ifPresent(size -> fields.put("messaging.message.body.size", size));
    if (source.system().equals("vm")) {
      put(fields, "messaging.destination.name",
          reader.text(in.messageAttributes(), "getQueueName", "messaging.destination.name", warnings));
    }
  }

  // error

  /** Fills the fields of the error; returns the response body to log, or null. */
  private ContentReader.Source errorPoint(Inputs in, Map<String, Object> fields, Warnings warnings) {
    if (!(in.error() instanceof Error error)) {
      return null;
    }
    try {
      ErrorType type = error.getErrorType();
      if (type != null) {
        fields.put("error.type", type.getNamespace() + ":" + type.getIdentifier());
      }
      // A database's message repeats the row and the statement, a fault's is its reason, and a
      // stack trace prints every message of its causes (contract section 1, "The fields").
      boolean quiet = repeatsData(error, warnings);
      if (!quiet) {
        put(fields, "exception.message", error.getDescription());
      }
      place(error, in.places(), fields);
      if (!quiet && in.severity().isDiagnostic() && error.getCause() != null) {
        StringWriter text = new StringWriter();
        error.getCause().printStackTrace(new PrintWriter(text));
        fields.put("exception.stacktrace", text.toString());
      }
      SQLException sql = sql(error, 0, Collections.newSetFromMap(new IdentityHashMap<>()), warnings);
      if (sql != null) {
        CallFields.codes(sql, fields, warnings);
      }
      return quiet || in.problem() == null ? null : response(error, 0, warnings);
    } catch (RuntimeException | StackOverflowError | LinkageError e) {
      warnings.warn("error", "context", "the error could not be read (" + e.getClass().getName()
          + "): its fields are left out");
    }
    return null;
  }

  /**
   * The body of the error response the error carries: only an error with a response status has one,
   * so a composite has none; a retry that gave up carries that of the error it retried.
   */
  private ContentReader.Source response(Error error, int depth, Warnings warnings) {
    if (error.getChildErrors() != null && !error.getChildErrors().isEmpty()) {
      return null;
    }
    Message message = error.getErrorMessage();
    if (message != null && message.getAttributes() != null && reader.read(message.getAttributes().getValue(),
        "getStatusCode", UpstreamBody.FIELD, warnings) instanceof Integer) {
      return LogOperations.source(message.getPayload());
    }
    if (depth < MAX_CHILD_DEPTH) {
      for (Error one : suppressed(error, warnings)) {
        ContentReader.Source body = response(one, depth + 1, warnings);
        if (body != null) {
          return body;
        }
      }
    }
    return null;
  }

  private static List<Error> suppressed(Error error, Warnings warnings) {
    List<Error> errors = new ArrayList<>();
    if (RUNTIME_ERROR.has(error, "getSuppressedErrors")
        && RUNTIME_ERROR.read(error, "getSuppressedErrors", "exception.message", warnings) instanceof List<?> list) {
      for (Object one : list) {
        if (one instanceof Error other) {
          errors.add(other);
        }
      }
    }
    return errors;
  }

  /**
   * The first SQLException of the error: among its causes and their suppressed exceptions, then
   * the errors a retry gave up on, then its child errors in route order; null when none.
   */
  private static SQLException sql(Error error, int depth, Set<Error> seen, Warnings warnings) {
    Deque<Throwable> next = new ArrayDeque<>();
    Set<Throwable> looked = Collections.newSetFromMap(new IdentityHashMap<>());
    if (error.getCause() != null) {
      next.add(error.getCause());
    }
    while (!next.isEmpty() && looked.size() <= OutboundCall.CAUSE_LIMIT) {
      Throwable current = next.remove();
      if (!looked.add(current)) {
        continue;
      }
      if (current instanceof SQLException found) {
        return found;
      }
      if (current.getCause() != null) {
        next.add(current.getCause());
      }
      Collections.addAll(next, current.getSuppressed());
    }
    if (depth >= MAX_CHILD_DEPTH) {
      return null;
    }
    List<Error> nested = new ArrayList<>(suppressed(error, warnings));
    if (error.getChildErrors() != null) {
      nested.addAll(error.getChildErrors());
    }
    for (Error one : nested) {
      if (one != null && seen.add(one)) {
        SQLException found = sql(one, depth + 1, seen, warnings);
        if (found != null) {
          return found;
        }
      }
    }
    return null;
  }

  /** How deep the child and suppressed errors are followed; they nest a few levels at most. */
  private static final int MAX_CHILD_DEPTH = 32;
  /** The packages of the Database connector's own exceptions, its shaded ones included. */
  private static final List<String> DB_CONNECTOR_PACKAGES = List.of("org.mule.db.", "org.mule.extension.db.");
  /** Reads what only the runtime's own error class has: the public Error has no suppressed errors. */
  private static final ContextReader RUNTIME_ERROR = new ContextReader();

  /**
   * Whether the error's description and stack trace repeat data: a DB error or a SOAP fault, by
   * its type; a database exception among its causes, whatever type the application or a retry
   * gave it; or one of these among its child errors (a composite error repeats the message of
   * each route) or its suppressed errors (what a retry gave up on), at any depth. Each error is
   * looked at once, so a graph that shares them is not walked again; past a depth limit, or when
   * the suppressed errors cannot be read, it cannot tell, and it keeps the data out.
   */
  static boolean repeatsData(Error error, Warnings warnings) {
    return repeatsData(error, 0, Collections.newSetFromMap(new IdentityHashMap<>()), warnings);
  }

  private static boolean repeatsData(Error error, int depth, Set<Error> seen, Warnings warnings) {
    if (repeatsData(error.getErrorType()) || fromDatabase(error.getCause())) {
      return true;
    }
    List<Error> nested = new ArrayList<>();
    if (error.getChildErrors() != null) {
      nested.addAll(error.getChildErrors());
    }
    if (RUNTIME_ERROR.has(error, "getSuppressedErrors")) {
      // A failed read is warned: without it, every message would disappear with no sign why.
      if (!(RUNTIME_ERROR.read(error, "getSuppressedErrors", "exception.message", warnings)
          instanceof List<?> suppressed)) {
        return true;
      }
      for (Object one : suppressed) {
        if (one instanceof Error other) {
          nested.add(other);
        }
      }
    }
    if (nested.isEmpty()) {
      return false;
    }
    if (depth >= MAX_CHILD_DEPTH) {
      return true;
    }
    for (Error one : nested) {
      if (one != null && seen.add(one) && repeatsData(one, depth + 1, seen, warnings)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Whether a {@code SQLException} or an exception of the Database connector is among the causes
   * and the suppressed exceptions, which a stack trace prints too; true past the limit.
   */
  private static boolean fromDatabase(Throwable cause) {
    Deque<Throwable> next = new ArrayDeque<>();
    Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<>());
    if (cause != null) {
      next.add(cause);
    }
    while (!next.isEmpty()) {
      Throwable current = next.remove();
      if (!seen.add(current)) {
        continue;
      }
      String name = current.getClass().getName();
      if (current instanceof SQLException || DB_CONNECTOR_PACKAGES.stream().anyMatch(name::startsWith)
          || seen.size() > OutboundCall.CAUSE_LIMIT) {
        return true;
      }
      if (current.getCause() != null) {
        next.add(current.getCause());
      }
      Collections.addAll(next, current.getSuppressed());
    }
    return false;
  }

  /** Whether the type is a DB type or a SOAP fault. */
  static boolean repeatsData(ErrorType type) {
    return type != null && ("DB".equals(type.getNamespace())
        || ("WSC".equals(type.getNamespace()) && "SOAP_FAULT".equals(type.getIdentifier())));
  }

  /** The failing component names a location before its first " @ "; unknown ones leave no field. */
  static void place(Error error, Function<String, Place> places, Map<String, Object> fields) {
    String failing = error.getFailingComponent();
    if (failing == null || places == null) {
      return;
    }
    int at = failing.indexOf(" @ ");
    String path = (at < 0 ? failing : failing.substring(0, at)).trim();
    if (path.isEmpty()) {
      return;
    }
    Place place = places.apply(path);
    if (place == null) {
      return;
    }
    put(fields, "tenavu.component.path", place.path());
    put(fields, "code.file.path", place.file());
    put(fields, "code.line.number", place.line());
  }

  /**
   * The place of the component a failing-component text names, from the configuration, each path
   * looked up once; null when unknown.
   */
  static Function<String, Place> places(Supplier<ConfigurationComponentLocator> locator) {
    Map<String, Optional<Place>> found = new ConcurrentHashMap<>();
    return path -> {
      ConfigurationComponentLocator configuration = locator.get();
      if (configuration == null) {
        return null;
      }
      return found.computeIfAbsent(path, key -> {
        try {
          return configuration.find(Location.builderFromStringRepresentation(key).build())
              .map(Component::getLocation)
              .map(place -> new Place(place.getFileName().orElse(null), place.getLineInFile().orElse(null),
                  place.getLocation()));
        } catch (RuntimeException e) {
          return Optional.empty();
        }
      }).orElse(null);
    };
  }

  // Pure rules, pinned by the contract's trace point vectors.

  /** Contract section 1, "Outcome", for an application that gave none. */
  static String outcome(String tracePoint, Integer status, boolean error) {
    if (TracePoints.SERVER_END.equals(tracePoint) && status != null) {
      return status == 404 ? "not_found" : status >= 400 ? "failure" : "success";
    }
    return error ? "failure" : "success";
  }

  /**
   * Contract section 1, "Outcome category", for the outcome the event carries; null for a
   * success. {@code status} is null when the event has no usable one.
   */
  static String category(String tracePoint, String outcome, Integer status, String given) {
    return category(tracePoint, outcome, status, given, false);
  }

  /** As above; {@code technicalParts} is whether a failed part of a partial is technical. */
  static String category(String tracePoint, String outcome, Integer status, String given, boolean technicalParts) {
    if ("success".equals(outcome)) {
      return null;
    }
    if (given != null && CATEGORIES.contains(given)) {
      return given;
    }
    if (technicalParts && PARTIAL.equals(outcome)) {
      return "technical";
    }
    if (!"failure".equals(outcome)) {
      return "business";
    }
    boolean rejected = TracePoints.SERVER_END.equals(tracePoint) && status != null && status >= 400
        && status <= 499 && !TECHNICAL_CLIENT_STATUSES.contains(status);
    return rejected ? "business" : "technical";
  }

  /** The status when it is usable; else null, with a warning when a value was given. */
  private static Integer status(Object value, Warnings warnings) {
    if (value == null) {
      return null;
    }
    Integer status = usable(value);
    if (status == null) {
      warnings.warn("status", "value", "status is left out: not a whole number from 100 to 599");
    }
    return status;
  }

  /** The status when it is a whole number from 100 to 599, or a string of three digits in that range. */
  private static Integer usable(Object value) {
    Integer status = null;
    try {
      if (value instanceof Integer || value instanceof Long || value instanceof Short || value instanceof Byte
          || value instanceof BigInteger) {
        status = new BigInteger(value.toString()).bitLength() < 31 ? Integer.valueOf(value.toString()) : null;
      } else if ((value instanceof Double || value instanceof Float)
          && Double.isFinite(((Number) value).doubleValue())
          && ((Number) value).doubleValue() == Math.rint(((Number) value).doubleValue())
          && Math.abs(((Number) value).doubleValue()) < 100000) {
        status = (int) ((Number) value).doubleValue();
      } else if (value instanceof BigDecimal decimal) {
        status = decimal.stripTrailingZeros().scale() <= 0 && decimal.abs().compareTo(BigDecimal.valueOf(100000)) < 0
            ? decimal.intValue() : null;
      } else if (value instanceof CharSequence text && text.length() == 3
          && text.chars().allMatch(c -> c >= '0' && c <= '9')) {
        status = Integer.valueOf(text.toString());
      }
    } catch (NumberFormatException e) {
      status = null;
    }
    return status == null || status < 100 || status > 599 ? null : status;
  }

  /** The media type up to its first {@code ;}, trimmed, lowercase, as {@code type/subtype} with no wildcard. */
  static String mediaType(String raw) {
    if (raw == null) {
      return null;
    }
    int semicolon = raw.indexOf(';');
    String type = (semicolon < 0 ? raw : raw.substring(0, semicolon)).trim().toLowerCase(Locale.ROOT);
    return MEDIA_TYPE.matcher(type).matches() ? type : null;
  }

  /** A query as it is written, and whether a value was replaced. */
  record Query(String text, boolean masked) {
  }

  /** Replaces the value of every parameter whose decoded name is a floor name with REDACTED. */
  static Query redact(String query) {
    StringBuilder out = new StringBuilder(query.length());
    boolean masked = false;
    for (String piece : query.split("&", -1)) {
      int equals = piece.indexOf('=');
      if (equals >= 0 && DataPolicy.isFloorName(decode(piece.substring(0, equals)))) {
        piece = piece.substring(0, equals + 1) + "REDACTED";
        masked = true;
      }
      out.append(piece).append('&');
    }
    out.setLength(out.length() - 1);
    return new Query(out.toString(), masked);
  }

  /** Percent-decoding as UTF-8; a malformed escape stays as written. */
  private static String decode(String name) {
    if (name.indexOf('%') < 0) {
      return name;
    }
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    StringBuilder out = new StringBuilder();
    for (int i = 0; i < name.length(); i++) {
      char c = name.charAt(i);
      int high = c == '%' && i + 2 < name.length() ? Character.digit(name.charAt(i + 1), 16) : -1;
      int low = high >= 0 ? Character.digit(name.charAt(i + 2), 16) : -1;
      if (high >= 0 && low >= 0) {
        bytes.write(high * 16 + low);
        i += 2;
      } else {
        flush(bytes, out);
        out.append(c);
      }
    }
    flush(bytes, out);
    return out.toString();
  }

  private static void flush(ByteArrayOutputStream bytes, StringBuilder out) {
    if (bytes.size() > 0) {
      out.append(new String(bytes.toByteArray(), StandardCharsets.UTF_8));
      bytes.reset();
    }
  }

  /** The first 500 code points and "..." when the text is longer than 500 code points. */
  static String cut(String text) {
    if (text.codePointCount(0, text.length()) <= MESSAGE_LIMIT) {
      return text;
    }
    return text.substring(0, text.offsetByCodePoints(0, MESSAGE_LIMIT)) + "...";
  }

  private static void put(Map<String, Object> fields, String key, Object value) {
    if (value != null) {
      fields.put(key, value);
    }
  }
}
