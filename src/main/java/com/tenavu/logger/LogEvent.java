/*
 * Builds one log event of the tenavu contract (section 1) as one line of JSON. Why: it is
 * plain Java, so every rule of the event is tested without a runtime. The order matters:
 * attribute keys are checked before masking; after it the process stage is normalised and the
 * values are checked against the schema; the size is measured last, on the line. The summary of an
 * end goes through the same masking pass, with rules of its own (contract section 2). What can go
 * wrong: nothing is thrown; what fails becomes "[REDACTED]", and a summary is left out.
 */
package com.tenavu.logger;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.core.StreamWriteFeature;
import com.fasterxml.jackson.core.util.JsonRecyclerPools;

import com.tenavu.logger.internal.policy.DataPolicy;
import com.tenavu.logger.internal.policy.Masked;
import com.tenavu.logger.internal.policy.Section;

import java.io.IOException;
import java.io.StringWriter;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** The builder of the event of one operation call. */
final class LogEvent {

  /** Contract section 1, "Size": the default limit of the line, in UTF-8 bytes. */
  static final int MAX_BYTES = 7168;

  private static final String CONTRACT_VERSION = "1.0";
  private static final String BODY = "body";
  private static final String FLOW_NAME = "tenavu.flow.name";
  private static final String EVENT_NAME = "otel.event.name";
  private static final String TRACE_POINT = "tenavu.trace_point";
  private static final String PROCESS_STAGE = "tenavu.process.stage";
  private static final String OUTCOME = "tenavu.outcome";
  private static final String OUTCOME_CATEGORY = "tenavu.outcome_category";
  private static final String API_LAYER = "tenavu.api.layer";
  private static final String DURATION = "tenavu.duration_ms";
  private static final String ERROR_TYPE_KEY = "error.type";
  private static final String STACK_TRACE = "exception.stacktrace";
  private static final String TRUNCATED = "tenavu.truncated";
  private static final String DEBUG_SESSION = "tenavu.debug_session";
  /** Dropped in this order when the line is too long. */
  private static final List<String> DROPPABLE =
      List.of("tenavu.payload", "tenavu.content", STACK_TRACE, UpstreamBody.FIELD, Problem.CAUSES);
  private static final int MAX_MASKED_FIELDS = 50;

  /** What a call's fields never carry (contract section 1): a statement at any level. */
  private static final String QUERY_TEXT = "db.query.text";
  /** ...and a file's path, name or directory at INFO or above. */
  private static final Set<String> FILE_NAMES = Set.of("file.path", "file.name", "file.directory");

  /** The envelope fields an attribute cannot take (tenavu.* and otel.* are rejected by prefix). */
  private static final Set<String> FILLED = Set.of("timestamp", "severity_text", "severity_number",
      BODY, "service.name", "service.version", "deployment.environment.name");
  private static final Set<String> TRIGGERS = Set.of("messaging", "timer", "email", "file", "other");
  private static final Pattern MEDIA_TYPE = Pattern.compile("[a-z0-9!#$&^_.+-]+/[a-z0-9!#$&^_.+-]+");
  private static final Pattern CONNECTOR = Pattern.compile("[a-z][a-z0-9-]*");
  private static final Pattern OUTCOME_VALUE = Pattern.compile("[a-z][a-z0-9_]*");
  private static final Pattern ERROR_TYPE = Pattern.compile("[A-Z][A-Z0-9_-]*:[A-Z][A-Z0-9_]*");
  private static final Pattern FIRST_SEGMENT = Pattern.compile("[a-z][a-z0-9_]*");
  private static final Pattern KEY_SEGMENT = Pattern.compile("[a-z0-9_-]+");
  private static final Pattern NAME_SEGMENT = Pattern.compile("[a-z0-9_]+");
  private static final DateTimeFormatter TIMESTAMP =
      DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC);
  // No buffer recycling: Jackson's default keeps buffers on the runtime's shared threads,
  // which would hold this application's classes after a redeploy.
  private static final JsonFactory JSON = JsonFactory.builder()
      .enable(StreamWriteFeature.WRITE_BIGDECIMAL_AS_PLAIN)
      .recyclerPool(JsonRecyclerPools.nonRecyclingPool())
      .build();

  /**
   * What the application and the Mule event say, whatever the parameters are: {@code apiLayer}
   * may be null, and {@code trail} holds the business key, already checked by the data policy.
   */
  record Context(String serviceName, String serviceVersion, String environment,
      String correlationId, String flowName, boolean payloadEnabled, String apiLayer,
      TracePointFields.Trail trail, TraceContext trace) {

    Context {
      trail = trail == null ? TracePointFields.Trail.NONE : trail;
      trace = trace == null ? TraceContext.NONE : trace;
    }

    /** A context with no trace: the runtime gives one to an operation only. */
    Context(String serviceName, String serviceVersion, String environment, String correlationId,
        String flowName, boolean payloadEnabled, String apiLayer, TracePointFields.Trail trail) {
      this(serviceName, serviceVersion, environment, correlationId, flowName, payloadEnabled, apiLayer, trail, null);
    }

    Context with(TraceContext given) {
      return new Context(serviceName, serviceVersion, environment, correlationId, flowName, payloadEnabled, apiLayer,
          trail, given);
    }

    /** An application with no layer and an execution with no business key. */
    Context(String serviceName, String serviceVersion, String environment,
        String correlationId, String flowName, boolean payloadEnabled) {
      this(serviceName, serviceVersion, environment, correlationId, flowName, payloadEnabled, null, null);
    }
  }

  /**
   * What only the scope around an outbound call fills. Its events never take error.type from a
   * caller, whether or not the call failed; the duration is a tenavu.* key, which no caller can
   * send anyway. Either value is null when the event has none.
   */
  record Call(Long durationMs, String errorType) {
  }

  /**
   * The parameters of the operation or scope; any of them may be null, and {@code derived} is
   * what the trace point fills by itself.
   */
  record Fields(String message, String eventName, String tracePoint, String processStage,
      String outcome, ContentReader.Source content, ContentReader.Source payload,
      Map<?, ?> attributes, Call call, TracePointFields.Derived derived, Map<String, Object> summary) {

    Fields {
      derived = derived == null ? TracePointFields.Derived.NONE : derived;
    }

    /** The fields of an event with no summary. */
    Fields(String message, String eventName, String tracePoint, String processStage,
        String outcome, ContentReader.Source content, ContentReader.Source payload,
        Map<?, ?> attributes, Call call, TracePointFields.Derived derived) {
      this(message, eventName, tracePoint, processStage, outcome, content, payload, attributes, call, derived, null);
    }

    /** The same fields with the summary of an end, as recorded; null for none. */
    Fields with(Map<String, Object> recorded) {
      return new Fields(message, eventName, tracePoint, processStage, outcome, content, payload, attributes, call,
          derived, recorded);
    }

    /** The fields of an operation, which has no call of its own and no derived fields. */
    Fields(String message, String eventName, String tracePoint, String processStage,
        String outcome, ContentReader.Source content, ContentReader.Source payload,
        Map<?, ?> attributes) {
      this(message, eventName, tracePoint, processStage, outcome, content, payload, attributes, null, null);
    }

    /** The fields of a scope's event. */
    Fields(String message, String eventName, String tracePoint, String processStage,
        String outcome, ContentReader.Source content, ContentReader.Source payload,
        Map<?, ?> attributes, Call call) {
      this(message, eventName, tracePoint, processStage, outcome, content, payload, attributes, call, null);
    }
  }

  /** The finished event: its fields and its JSON, which the limit was measured on. */
  record Built(Map<String, Object> fields, String json) {
  }

  private final DataPolicy policy;
  private final Warnings warnings;

  LogEvent(DataPolicy policy, Warnings warnings) {
    this.policy = policy;
    this.warnings = warnings;
  }

  /** The JSON line of the event. */
  String line(Context context, Severity severity, Fields fields, Instant now) {
    return build(context, severity, fields, now).json();
  }

  /** The event, masked and limited. */
  Built build(Context context, Severity severity, Fields fields, Instant now) {
    try {
      return limited(event(context, severity, severity, fields, now).event());
    } catch (RuntimeException | StackOverflowError e) {
      // Logging never fails the flow: the envelope is written and the rest is given up.
      warnings.warn("event", "failed",
          "the event could not be built (" + e.getClass().getName() + "): body is " + ContentReader.REDACTED);
      Map<String, Object> event = envelope(context, severity, now);
      event.put(BODY, ContentReader.REDACTED);
      return new Built(event, json(event));
    }
  }

  private static Map<String, Object> envelope(Context context, Severity severity, Instant now) {
    Map<String, Object> event = new LinkedHashMap<>();
    event.put("timestamp", TIMESTAMP.format(now));
    event.put("severity_text", severity.name());
    event.put("severity_number", severity.number());
    event.put(BODY, "");
    if (context.trace().traceId() != null) {
      event.put("trace_id", context.trace().traceId());
      event.put("span_id", context.trace().spanId());
    }
    event.put("service.name", context.serviceName());
    if (context.serviceVersion() != null && !context.serviceVersion().isEmpty()) {
      event.put("service.version", context.serviceVersion());
    }
    event.put("deployment.environment.name", context.environment());
    event.put("tenavu.contract.version", CONTRACT_VERSION);
    // Not masked, as the contract says.
    event.put("tenavu.correlation_id", context.correlationId());
    if (context.apiLayer() != null) {
      event.put(API_LAYER, context.apiLayer());
    }
    // Not masked again: a key the data policy would change is never held.
    if (context.trail().businessKey() != null) {
      event.put(BusinessKey.FIELD, context.trail().businessKey());
    }
    return event;
  }

  /**
   * The extra line of a debug session (contract section 1, "Debug session"): the event as the
   * original has it, with {@code fields} read for severity DEBUG, so that it carries what DEBUG
   * adds, and {@code tenavu.debug_session}. {@code original} is the severity of the original, which
   * still decides what an attribute of the application may carry. Null when DEBUG adds no field
   * (no empty line) and when it cannot be built, with a warning that names only the class.
   */
  Built extra(Context context, Severity original, Fields fields, Instant now) {
    try {
      Draft draft = event(context, Severity.DEBUG, original, fields, now);
      if (!DebugSession.line(original, false, draft.added())) {
        return null;
      }
      draft.event().put(DEBUG_SESSION, Boolean.TRUE);
      return limited(draft.event());
    } catch (RuntimeException | StackOverflowError e) {
      warnings.warn("debug", "failed",
          "an extra line of the debug session could not be built (" + e.getClass().getName() + ")");
      return null;
    }
  }

  /** The event before the size limit, and whether it carries a field that only DEBUG adds. */
  private record Draft(Map<String, Object> event, TracePointFields.Derived derived, boolean payload) {

    boolean added() {
      return payload || derived.fields().keySet().stream().anyMatch(LogEvent::addedByDebug);
    }
  }

  /** What DEBUG adds besides the payload: the headers, the query and the stack trace. */
  private static boolean addedByDebug(String key) {
    return key.startsWith("http.request.header.") || key.startsWith("http.response.header.")
        || key.equals("url.query") || key.equals(STACK_TRACE);
  }

  private Draft event(Context context, Severity severity, Severity gate, Fields fields, Instant now) {
    Map<String, Object> event = envelope(context, severity, now);

    // One masking pass over everything that is not content or payload.
    Map<String, Object> top = new LinkedHashMap<>();
    top.put(BODY, fields.message() == null ? "" : fields.message());
    putText(top, FLOW_NAME, context.flowName());
    putText(top, EVENT_NAME, fields.eventName());
    String tracePoint = fields.tracePoint();
    if (fields.call() == null && TracePoints.isCall(tracePoint)) {
      warnings.warn("tracePoint", "call-point",
          "tracePoint is left out: client.start, client.end and producer.send are written by log-request");
      tracePoint = null;
    }
    putText(top, TRACE_POINT, tracePoint);
    putText(top, PROCESS_STAGE, fields.processStage());
    putText(top, OUTCOME, fields.outcome());
    Call call = fields.call();
    if (call != null) {
      if (call.durationMs() != null) {
        top.put(DURATION, call.durationMs());
      }
      putText(top, ERROR_TYPE_KEY, call.errorType());
    }
    TracePointFields.Derived derived = fields.derived();
    derived.fields().forEach(top::put);
    attributes(fields.attributes(), gate, call != null, derived, top);
    if (fields.summary() != null && TracePoints.endsFlow(tracePoint)) {
      top.put(Summary.FIELD, fields.summary());
    }

    Masked others = policy.maskAttributes(top);
    Set<String> paths = new LinkedHashSet<>(others.paths());
    if (others.value() instanceof Map<?, ?> masked) {
      masked.forEach((key, value) -> accept(event, (String) key, value));
    } else {
      warnings.warn("attributes", "failed", "the top-level values could not be masked and are left out");
      event.put(BODY, ContentReader.REDACTED);
      paths.add(BODY);
    }

    Masked content = ContentReader.read(policy, Section.CONTENT, fields.content(), warnings);
    // The payload is not even read unless the level and the environment allow it.
    boolean payloadPoint = call != null || TracePoints.isFlow(tracePoint);
    Masked payload = severity.isDiagnostic() && context.payloadEnabled() && payloadPoint
        ? ContentReader.read(policy, Section.PAYLOAD, fields.payload(), warnings)
        : null;
    if (content != null) {
      paths.addAll(content.paths());
    }
    if (payload != null) {
      paths.addAll(payload.paths());
    }
    for (String path : derived.maskedPaths()) {
      if (event.containsKey(path)) {
        paths.add(path);
      }
    }
    if (context.trail().masked()) {
      paths.add(BusinessKey.FIELD);
    }
    // Masked by its own rules, so after the one pass: masking is not idempotent.
    UpstreamBody upstream = UpstreamBody.read(policy, derived.upstream(), warnings);
    if (upstream != null) {
      event.put(UpstreamBody.FIELD, upstream.text());
      if (upstream.masked()) {
        paths.add(UpstreamBody.FIELD);
      }
    }
    if (!event.containsKey(OUTCOME) && derived.outcome() != null) {
      event.put(OUTCOME, derived.outcome());
    }
    // After the outcome: the category is the one of what the event really carries.
    if (TracePoints.endsFlow(tracePoint) && event.get(OUTCOME) instanceof String written) {
      Integer status = derived.fields().get("http.response.status_code") instanceof Integer code ? code : null;
      putText(event, OUTCOME_CATEGORY, TracePointFields.category(tracePoint, written, status, derived.category(),
          derived.technicalParts()));
    }
    if (!paths.isEmpty()) {
      event.put("tenavu.masked_fields", paths.stream().limit(MAX_MASKED_FIELDS).toList());
    }
    if (content != null) {
      event.put("tenavu.content", content.value());
    }
    if (payload != null) {
      event.put("tenavu.payload", payload.value());
    }
    return new Draft(event, derived, payload != null);
  }

  private static void putText(Map<String, Object> top, String key, String value) {
    if (value != null && !value.isEmpty()) {
      top.put(key, value);
    }
  }

  /** Adds the entries whose key may become a top-level field of the event. */
  private void attributes(Map<?, ?> attributes, Severity severity, boolean scope,
      TracePointFields.Derived derived, Map<String, Object> top) {
    if (attributes == null) {
      return;
    }
    try {
      for (Map.Entry<?, ?> entry : attributes.entrySet()) {
        Object value = entry.getValue();
        if (value == null) {
          continue;
        }
        String key = String.valueOf(entry.getKey());
        if (key.startsWith("tenavu.") || key.startsWith("otel.")) {
          leftOut(key, "reserved", "its key starts with tenavu. or otel.");
        } else if (key.equals("trace_id") || key.equals("span_id")) {
          leftOut(key, "trace", "trace_id and span_id are never taken from a caller");
        } else if (FILLED.contains(key)) {
          leftOut(key, "filled", "the operation fills that field");
        } else if (derived.reserves(key)) {
          leftOut(key, "filled", "the trace point fills that field");
        } else if (scope && key.equals(ERROR_TYPE_KEY)) {
          leftOut(key, "scope", "the scope fills that field");
        } else if (!isDotted(key, KEY_SEGMENT)) {
          leftOut(key, "key", "the event schema rejects its key");
        } else if (key.equals(STACK_TRACE) && !severity.isDiagnostic()) {
          leftOut(key, "stacktrace", "a stack trace is only written at TRACE or DEBUG");
        } else if (key.equals(QUERY_TEXT)) {
          leftOut(key, "never-statement", "the event schema rejects a statement's text at any level");
        } else if (FILE_NAMES.contains(key) && !severity.isDiagnostic()) {
          leftOut(key, "never-file", "the event schema rejects a file's path, name or directory at INFO or above");
        } else {
          top.put(key, value);
        }
      }
    } catch (RuntimeException e) {
      warnings.warn("attributes", "unreadable",
          "attributes could not be read (" + e.getClass().getName() + "): the rest is left out");
    }
  }

  /**
   * The process stage in lowercase snake_case (contract section 1, "Process stage"): only A-Z are
   * folded, whatever the locale, every run of other characters than a-z and 0-9 becomes one _, and
   * a _ at either end goes. Null when nothing is left: the field is then left out.
   */
  static String processStage(String value) {
    return DataPolicy.processStage(value);
  }

  /** Puts a masked top-level value into the event, unless the schema rejects it. */
  private void accept(Map<String, Object> event, String key, Object value) {
    if (key.equals(PROCESS_STAGE) && value instanceof String stage) {
      value = processStage(stage);
      if (value == null) {
        warnings.warn("processStage", "value", "processStage is left out: nothing is left after normalising");
        return;
      }
    }
    boolean accepted = switch (key) {
      case BODY, FLOW_NAME, PROCESS_STAGE, "http.request.method", "http.route", "url.path",
          STACK_TRACE, "user.id" -> value instanceof String;
      case "exception.message", "tenavu.problem.type" -> value instanceof String;
      case "tenavu.problem.code", "tenavu.problem.origin" -> value instanceof String text && !text.isEmpty();
      // Checked against the schema when the problem was read; masking keeps their shape.
      case Problem.CAUSES -> value instanceof List<?>;
      case Problem.OMITTED -> isWhole(value) && ((BigDecimal) value).signum() > 0;
      case "tenavu.client.id", "tenavu.component.path" -> value instanceof String text && !text.isEmpty();
      case "tenavu.trigger" -> value instanceof String trigger && TRIGGERS.contains(trigger);
      case "tenavu.connector" -> value instanceof String name && CONNECTOR.matcher(name).matches();
      case "tenavu.media_type" -> value instanceof String type && MEDIA_TYPE.matcher(type).matches();
      case "http.request.body.size", "http.response.body.size", "messaging.message.body.size" -> isWhole(value);
      case "code.line.number" -> isWhole(value) && ((BigDecimal) value).signum() > 0;
      case EVENT_NAME -> value instanceof String name && isDotted(name, NAME_SEGMENT)
          && !name.equals("tenavu.audit");
      case TRACE_POINT -> value instanceof String point && TracePoints.ALL.contains(point);
      case OUTCOME -> value instanceof String outcome && OUTCOME_VALUE.matcher(outcome).matches();
      case "http.response.status_code" -> isStatus(value);
      case "rpc.system.name", "rpc.status_code", "tenavu.soap.fault.subcode", "db.operation.name",
          "db.response.status_code", "messaging.destination.name", "messaging.message.id" ->
          value instanceof String text && !text.isEmpty();
      case "tenavu.db.affected_rows", "file.size" -> isWhole(value);
      case "tenavu.messaging.delivery_count" -> isWhole(value) && ((BigDecimal) value).signum() > 0;
      case "tenavu.db.vendor_code" -> isInteger(value) && ((BigDecimal) value).signum() != 0;
      case "tenavu.messaging.redelivered" -> value instanceof Boolean;
      case ERROR_TYPE_KEY -> value instanceof String type && ERROR_TYPE.matcher(type).matches();
      case DURATION -> isWhole(value);
      // The data policy returns it already checked against the schema.
      case Summary.FIELD -> value instanceof Map<?, ?>;
      default -> isScalar(value) || isUniformArray(value);
    };
    if (accepted) {
      event.put(key, key.equals("exception.message") ? TracePointFields.cut((String) value) : value);
      return;
    }
    switch (key) {
      case EVENT_NAME -> warnings.warn("eventName", "value", "eventName is left out: not an accepted event name");
      case TRACE_POINT -> warnings.warn("tracePoint", "value", "tracePoint is left out: not a trace point of the contract");
      case OUTCOME -> warnings.warn("outcome", "value", "outcome is left out: not lowercase snake_case");
      case PROCESS_STAGE -> warnings.warn("processStage", "value", "processStage is left out: not a string");
      default -> leftOut(key, "schema", "the event schema rejects its value");
    }
  }

  private static boolean isWhole(Object value) {
    return value instanceof BigDecimal number && number.signum() >= 0 && number.stripTrailingZeros().scale() <= 0;
  }

  private static boolean isInteger(Object value) {
    return value instanceof BigDecimal number && number.stripTrailingZeros().scale() <= 0;
  }

  private static boolean isStatus(Object value) {
    return value instanceof BigDecimal number && number.stripTrailingZeros().scale() <= 0
        && number.compareTo(BigDecimal.valueOf(100)) >= 0 && number.compareTo(BigDecimal.valueOf(599)) <= 0;
  }

  private static boolean isScalar(Object value) {
    return value instanceof String || value instanceof Number || value instanceof Boolean;
  }

  /** An empty array is rejected too: the schema's oneOf matches it three times. */
  private static boolean isUniformArray(Object value) {
    return value instanceof List<?> list && !list.isEmpty()
        && (list.stream().allMatch(String.class::isInstance)
            || list.stream().allMatch(Number.class::isInstance)
            || list.stream().allMatch(Boolean.class::isInstance));
  }

  /** Two or more segments; split by hand so that no key can overflow a regular expression. */
  private static boolean isDotted(String key, Pattern segment) {
    String[] parts = key.split("\\.", -1);
    if (parts.length < 2 || !FIRST_SEGMENT.matcher(parts[0]).matches()) {
      return false;
    }
    for (int i = 1; i < parts.length; i++) {
      if (!segment.matcher(parts[i]).matches()) {
        return false;
      }
    }
    return true;
  }

  /**
   * Warns once per rule about an attribute. A key is data too (it can be a card number), so it
   * is named only when masking it as a message leaves it as it is.
   */
  private void leftOut(String key, String rule, String reason) {
    Object masked = policy.maskAttributes(Map.of(BODY, key)).value();
    boolean safe = masked instanceof Map<?, ?> map && key.equals(map.get(BODY));
    String name = safe ? "the attribute " + key : "an attribute";
    warnings.warn("attributes", rule, name + " is left out: " + reason);
  }

  private static Built limited(Map<String, Object> event) {
    String line = json(event);
    if (size(line) <= MAX_BYTES) {
      return new Built(event, line);
    }
    event.put(TRUNCATED, Boolean.TRUE);
    line = json(event);
    for (String field : DROPPABLE) {
      if (size(line) <= MAX_BYTES) {
        break;
      }
      if (event.containsKey(field)) {
        if (event.remove(field) instanceof List<?> causes && field.equals(Problem.CAUSES)) {
          int before = event.get(Problem.OMITTED) instanceof Number number ? number.intValue() : 0;
          event.put(Problem.OMITTED, before + causes.size());
        }
        line = json(event);
      }
    }
    // Last the summary, as masked, a group at a time (contract section 1, "Size").
    for (int step = 1; step <= Summary.DROPS && size(line) > MAX_BYTES
        && event.get(Summary.FIELD) instanceof Map<?, ?>; step++) {
      @SuppressWarnings("unchecked")
      Map<String, Object> summary = (Map<String, Object>) event.get(Summary.FIELD);
      Map<String, Object> smaller = Summary.drop(summary, step);
      if (smaller == null) {
        event.remove(Summary.FIELD);
      } else {
        event.put(Summary.FIELD, smaller);
      }
      line = json(event);
    }
    return new Built(event, line);
  }

  private static int size(String line) {
    return line.getBytes(StandardCharsets.UTF_8).length;
  }

  /** Line breaks inside strings are escaped, so an event is always one line. */
  static String json(Object event) {
    StringWriter out = new StringWriter();
    try (JsonGenerator generator = JSON.createGenerator(out)) {
      write(generator, event);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    return out.toString();
  }

  /** The types the engine returns, plus the envelope's own. */
  private static void write(JsonGenerator generator, Object value) throws IOException {
    if (value == null) {
      generator.writeNull();
    } else if (value instanceof Map<?, ?> map) {
      generator.writeStartObject();
      for (Map.Entry<?, ?> entry : map.entrySet()) {
        generator.writeFieldName((String) entry.getKey());
        write(generator, entry.getValue());
      }
      generator.writeEndObject();
    } else if (value instanceof List<?> list) {
      generator.writeStartArray();
      for (Object item : list) {
        write(generator, item);
      }
      generator.writeEndArray();
    } else if (value instanceof Boolean bool) {
      generator.writeBoolean(bool);
    } else if (value instanceof BigDecimal decimal) {
      generator.writeNumber(decimal);
    } else if (value instanceof Integer integer) {
      generator.writeNumber(integer);
    } else {
      generator.writeString((String) value);
    }
  }
}
