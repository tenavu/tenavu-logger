/*
 * The two operations and the scope. Why two operations: an operation that returns a value
 * replaces the payload when it has no target, so "log" returns nothing and "log-to-target"
 * returns the event. "log-request" wraps an outbound call (OutboundCall); it lives here to
 * share the properties, the policy and the warnings (ADR 5).
 *
 * How to use: <tenavu-logger:log message="#['Order received']"/>. The application sets
 * tenavu.environment.name, and may set tenavu.service.version, tenavu.payload.enabled and the
 * data policy (tenavu/policy.yaml), tenavu.api.layer and tenavu.business_key.adopt. What can
 * go wrong: a missing or wrong property or a policy that cannot load fails the deployment; after
 * the parameters are evaluated, logging does not fail the flow.
 *
 * "message" is a TypedValue although only its text is used: Mule rejects a required String that
 * resolves to null before the operation runs, and a null message must give an empty body.
 *
 * Every public method of this class is an operation or the scope: helpers stay private.
 */
package com.tenavu.logger;

import com.tenavu.logger.policy.DataPolicy;
import com.tenavu.logger.policy.PolicyException;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import javax.inject.Inject;

import org.mule.runtime.api.component.Component;
import org.mule.runtime.api.component.ConfigurationProperties;
import org.mule.runtime.api.component.location.ComponentLocation;
import org.mule.runtime.api.component.location.ConfigurationComponentLocator;
import org.mule.runtime.api.component.location.Location;
import org.mule.runtime.api.i18n.I18nMessageFactory;
import org.mule.runtime.api.lifecycle.Initialisable;
import org.mule.runtime.api.lifecycle.InitialisationException;
import org.mule.runtime.api.meta.ExpressionSupport;
import org.mule.runtime.api.metadata.TypedValue;
import org.mule.runtime.core.api.MuleContext;
import org.mule.runtime.extension.api.annotation.Expression;
import org.mule.runtime.extension.api.annotation.dsl.xml.ParameterDsl;
import org.mule.runtime.extension.api.annotation.param.MediaType;
import org.mule.runtime.extension.api.annotation.param.Optional;
import org.mule.runtime.extension.api.annotation.param.display.Placement;
import org.mule.runtime.extension.api.runtime.parameter.CorrelationInfo;
import org.mule.runtime.extension.api.runtime.process.CompletionCallback;
import org.mule.runtime.extension.api.runtime.route.Chain;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Operations and scope that write structured log events. */
public class LogOperations implements Initialisable {

  /**
   * Static: one map of the loggers used, whatever the number of processors. A lambda, not a method
   * reference: log4j picks the logging context from the class that calls getLogger, which must be
   * one of this extension.
   */
  private static final Categories CATEGORIES = new Categories(name -> LoggerFactory.getLogger(name));
  private static final Logger LOG = LoggerFactory.getLogger("com.tenavu.logger");

  private static final String ENVIRONMENT = "tenavu.environment.name";
  private static final String VERSION = "tenavu.service.version";
  private static final String PAYLOAD_ENABLED = "tenavu.payload.enabled";

  @Inject
  private ConfigurationProperties properties;

  /** For the source of a flow and the location of a failing component (design.md). */
  @Inject
  private ConfigurationComponentLocator locator;

  /** Only for the application's class loader (ADR 1). */
  @Inject
  private MuleContext muleContext;

  /** Element, field and rule already warned about; none of the three comes from the data. */
  private final Set<String> warned = ConcurrentHashMap.newKeySet();

  private final ContextReader reader = new ContextReader();
  private final TracePointFields context = new TracePointFields(reader);
  /**
   * Static: the runtime makes one instance of this class for each processor (measured on CE 4.9.0),
   * and a start written by one must be found by the end written by another. The extension's class
   * loader is the application's own, so this is one map for each application.
   */
  private static final FlowStarts STARTS = new FlowStarts(System::nanoTime);
  /** Static for the same reason: the key one processor takes, the others write. */
  private static final BusinessKeys KEYS = new BusinessKeys();
  /** The source of each flow that wrote consumer.start, read once. */
  /** The trace points whose row has a size or media type of the payload. */
  private static final Set<String> PAYLOAD_SIZE_POINTS =
      Set.of(TracePoints.SERVER_START, TracePoints.SERVER_END, TracePoints.CONSUMER_START);
  private final Map<String, Triggers.Source> sources = new ConcurrentHashMap<>();
  private final Map<String, java.util.Optional<TracePointFields.Place>> places = new ConcurrentHashMap<>();
  /** The operation each scope wraps and how its attributes are read, found at its first execution. */
  private final Targets targets = new Targets(() -> locator.findAllLocations(), this::extensions);
  private final CallFields callFields = new CallFields(reader);

  private DataPolicy policy;
  private Settings settings;
  private String serviceName;
  private String serviceVersion;
  private String environment;
  private boolean payloadEnabled;

  @Override
  public void initialise() throws InitialisationException {
    environment = required(ENVIRONMENT);
    serviceName = required("app.name");
    serviceVersion = nonEmpty(VERSION).orElse(null);
    // Not nonEmpty: an empty value is neither true nor false.
    String enabled = properties.resolveStringProperty(PAYLOAD_ENABLED).orElse("false");
    if (!enabled.equals("true") && !enabled.equals("false")) {
      throw failure(PAYLOAD_ENABLED + " must be true or false", null);
    }
    payloadEnabled = enabled.equals("true");
    try {
      settings = Settings.of(properties::resolveStringProperty);
    } catch (IllegalArgumentException e) {
      throw failure("tenavu-logger: " + e.getMessage(), e);
    }
    try {
      // The application's loader: the extension's own does not see the files of a company jar.
      policy = Policies.of(muleContext.getExecutionClassLoader(),
          Policies.lookup(properties::resolveStringProperty));
    } catch (PolicyException e) {
      throw failure("tenavu-logger cannot load the data policy. " + e.getMessage(), e);
    }
  }

  /**
   * Writes one log event to the logger of its category, a child of tenavu.logger. The Mule
   * message is not changed. The trace point fills its own fields from the Mule event (contract
   * section 1).
   *
   * @param level TRACE, DEBUG, INFO, WARN or ERROR
   * @param message the event's body
   * @param eventName a fixed, lowercase, dotted name of the event
   * @param tracePoint server.start, server.end, consumer.start, consumer.end, internal or error
   * @param processStage the business process stage, written in lowercase snake_case (contract §1
   *     "Process stage"); left out, with a warning, when nothing is left
   * @param outcome the outcome, in lowercase snake_case; server.end and consumer.end compute it
   * @param outcomeCategory business or technical, for a server.end or consumer.end that did not
   *     succeed; without it the connector computes it
   * @param loggerCategory the logger of the event, tenavu.logger.&lt;loggerCategory&gt;, in place
   *     of the one of its trace point; a text or a property, never an expression
   * @param businessKey the record the execution is about, used on server.start and consumer.start
   * @param content what the application chooses to log, masked
   * @param payload the message payload: its size and media type, and at DEBUG on server.* and
   *     consumer.* its masked value where the environment enables it
   * @param attributes further top-level fields, with dotted keys
   * @param messageAttributes the message attributes, read for the trace point's fields
   * @param error the error of an error handler, read for the error and outcome fields
   * @param status the HTTP status the flow answers with, for server.end
   */
  public void log(CorrelationInfo correlation, ComponentLocation location,
      @Optional(defaultValue = "INFO") String level,
      TypedValue<String> message,
      @Optional String eventName,
      @Optional String tracePoint,
      @Optional String processStage,
      @Optional String outcome,
      @Optional String outcomeCategory,
      // No expression: log patterns write the logger name, which no masking reaches.
      @Optional @Expression(ExpressionSupport.NOT_SUPPORTED) String loggerCategory,
      // No references: a literal (businessKey="ORD-1") is the key, not the name of an element.
      @Optional @ParameterDsl(allowReferences = false) TypedValue<Object> businessKey,
      @Optional TypedValue<Object> content,
      @Optional(defaultValue = "#[payload]") @Placement(tab = Placement.ADVANCED_TAB) TypedValue<Object> payload,
      @Optional Map<String, Object> attributes,
      @Optional(defaultValue = "#[attributes]") @Placement(tab = Placement.ADVANCED_TAB) Object messageAttributes,
      @Optional(defaultValue = "#[error]") @Placement(tab = Placement.ADVANCED_TAB) Object error,
      @Optional(defaultValue = "#[vars.httpStatus]") @Placement(tab = Placement.ADVANCED_TAB) Object status) {
    Warnings warnings = warnings(location);
    Severity severity = Severity.of(level, warnings);
    // Before the level check: a disabled end still forgets its start, and a disabled start
    // still takes the business key.
    Long duration = flowDuration(tracePoint, correlation, warnings);
    boolean boundary = TracePoints.startsFlow(tracePoint) || TracePoints.endsFlow(tracePoint);
    TracePointFields.Trail taken = boundary
        ? trail(tracePoint, businessKey, messageAttributes, correlation, warnings)
        : null;
    Logger events = CATEGORIES.operation(tracePoint, loggerCategory, warnings);
    // Checked first: a disabled level costs no masking and reads nothing.
    if (severity.isEnabled(events)) {
      // Any other point only looks the key up, and only for an event that is written.
      TracePointFields.Trail trail = boundary
          ? taken
          : trail(tracePoint, businessKey, messageAttributes, correlation, warnings);
      LogEvent.Fields fields = fields(location, severity, warnings, message, eventName, tracePoint,
          processStage, outcome, outcomeCategory, content, payload, attributes, messageAttributes, error, status,
          duration);
      EventWriter.write(events, severity, build(correlation, location, severity, trail, fields, warnings), warnings);
    }
  }

  /**
   * Writes the same event as log and returns its JSON, also when the level is not enabled. Use it
   * with a target: without one the event replaces the payload.
   *
   * @param level TRACE, DEBUG, INFO, WARN or ERROR
   * @param message the event's body
   * @param eventName a fixed, lowercase, dotted name of the event
   * @param tracePoint server.start, server.end, consumer.start, consumer.end, internal or error
   * @param processStage the business process stage, written in lowercase snake_case (contract §1
   *     "Process stage"); left out, with a warning, when nothing is left
   * @param outcome the outcome, in lowercase snake_case; server.end and consumer.end compute it
   * @param outcomeCategory business or technical, for a server.end or consumer.end that did not
   *     succeed; without it the connector computes it
   * @param loggerCategory the logger of the event, as in log
   * @param businessKey the record the execution is about, used on server.start and consumer.start
   * @param content what the application chooses to log, masked
   * @param payload the message payload, as in log
   * @param attributes further top-level fields, with dotted keys
   * @param messageAttributes the message attributes, read for the trace point's fields
   * @param error the error of an error handler, read for the error and outcome fields
   * @param status the HTTP status the flow answers with, for server.end
   */
  // A String with a strict media type: Mule then adds no parameter besides target and
  // targetValue (no outputMimeType, no streamingStrategy).
  @MediaType(MediaType.APPLICATION_JSON)
  public String logToTarget(CorrelationInfo correlation, ComponentLocation location,
      @Optional(defaultValue = "INFO") String level,
      TypedValue<String> message,
      @Optional String eventName,
      @Optional String tracePoint,
      @Optional String processStage,
      @Optional String outcome,
      @Optional String outcomeCategory,
      // No expression: log patterns write the logger name, which no masking reaches.
      @Optional @Expression(ExpressionSupport.NOT_SUPPORTED) String loggerCategory,
      // No references: a literal (businessKey="ORD-1") is the key, not the name of an element.
      @Optional @ParameterDsl(allowReferences = false) TypedValue<Object> businessKey,
      @Optional TypedValue<Object> content,
      @Optional(defaultValue = "#[payload]") @Placement(tab = Placement.ADVANCED_TAB) TypedValue<Object> payload,
      @Optional Map<String, Object> attributes,
      @Optional(defaultValue = "#[attributes]") @Placement(tab = Placement.ADVANCED_TAB) Object messageAttributes,
      @Optional(defaultValue = "#[error]") @Placement(tab = Placement.ADVANCED_TAB) Object error,
      @Optional(defaultValue = "#[vars.httpStatus]") @Placement(tab = Placement.ADVANCED_TAB) Object status) {
    Warnings warnings = warnings(location);
    Severity severity = Severity.of(level, warnings);
    Long duration = flowDuration(tracePoint, correlation, warnings);
    TracePointFields.Trail trail = trail(tracePoint, businessKey, messageAttributes, correlation, warnings);
    LogEvent.Fields fields = fields(location, severity, warnings, message, eventName, tracePoint,
        processStage, outcome, outcomeCategory, content, payload, attributes, messageAttributes, error, status,
        duration);
    LogEvent.Built event = build(correlation, location, severity, trail, fields, warnings);
    Logger events = CATEGORIES.operation(tracePoint, loggerCategory, warnings);
    if (severity.isEnabled(events)) {
      EventWriter.write(events, severity, event, warnings);
    }
    return event.json();
  }

  /**
   * Logs the start and the end of the outbound call it wraps, with the time it took and the
   * fields of its connector, or one producer.send when it wraps a publish. When the call fails, the end is written at ERROR and
   * the same error goes on to the flow.
   *
   * @param level the level of the events of a call that succeeds: TRACE, DEBUG, INFO, WARN or ERROR
   * @param loggerCategory the logger of both events, tenavu.logger.&lt;loggerCategory&gt;, in place
   *     of the one of the connector; a text or a property, never an expression
   * @param message the body of the events; without it they say how the call went
   * @param eventName a fixed, lowercase, dotted name of the events
   * @param processStage the business process stage, written in lowercase snake_case (contract §1
   *     "Process stage"); left out, with a warning, when nothing is left
   * @param peer the logical name of what is called, written as server.service.name
   * @param payload what the call sends, for its size and media type and, at DEBUG, its masked value
   * @param attributes further top-level fields, with dotted keys, read before the call
   * @param messageAttributes the message attributes before the call, to tell whether those after it
   *     are the call's own when its operation declares no class
   * @param operations the processors of the outbound call
   */
  // A strict media type: the result is the chain's, so no outputMimeType parameters.
  @MediaType(value = "*/*", strict = true)
  public void logRequest(CorrelationInfo correlation, ComponentLocation location,
      @Optional(defaultValue = "INFO") String level,
      @Optional @Expression(ExpressionSupport.NOT_SUPPORTED) String loggerCategory,
      @Optional String message,
      @Optional String eventName,
      @Optional String processStage,
      @Optional String peer,
      // A scope accepts no parameter written as a child element.
      @Optional(defaultValue = "#[payload]") @ParameterDsl(allowInlineDefinition = false)
      @Placement(tab = Placement.ADVANCED_TAB) TypedValue<Object> payload,
      @Optional @ParameterDsl(allowInlineDefinition = false) Map<String, Object> attributes,
      @Optional(defaultValue = "#[attributes]") @ParameterDsl(allowInlineDefinition = false)
      @Placement(tab = Placement.ADVANCED_TAB) Object messageAttributes,
      Chain operations,
      CompletionCallback<Object, Object> callback) {
    Warnings warnings = warnings(location);
    Severity severity = Severity.of(level, warnings);
    CallFields.Target target = targets.of(location.getLocation(), warnings);
    // One logger for both events of this execution, known once the wrapped connector is.
    Logger events = CATEGORIES.call(target.publish(), target.connector(), loggerCategory, warnings);
    // The key the execution holds before the call, for both events.
    new OutboundCall(new LogEvent(policy, warnings),
        context(correlation, location, trail(null, null, null, correlation, warnings)), warnings,
        new OutboundCall.Sink() {
          @Override
          public boolean isEnabled(Severity severity) {
            return severity.isEnabled(events);
          }

          @Override
          public void write(Severity severity, LogEvent.Built event) {
            EventWriter.write(events, severity, event, warnings);
          }
        },
        severity,
        // The payload's size is read only for a client.start that will be written.
        new OutboundCall.Parameters(message, eventName, processStage, attributes, peer, source(payload),
            severity.isEnabled(events) ? held(payload) : TracePointFields.Held.NONE,
            target, settings.headers(), messageAttributes),
        callFields)
        .run(operations, callback);
  }

  /**
   * The extensions the runtime holds, for the declared attributes type of the wrapped operation:
   * internal API (ADR 9), read once per scope; a failure gives AttributesRule.HTTP_ONLY.
   */
  @SuppressWarnings("deprecation")
  private Iterable<org.mule.runtime.api.meta.model.ExtensionModel> extensions() {
    return muleContext.getExtensionManager().getExtensions();
  }

  private LogEvent.Context context(CorrelationInfo correlation, ComponentLocation location,
      TracePointFields.Trail trail) {
    return new LogEvent.Context(serviceName, serviceVersion, environment, correlation.getCorrelationId(),
        location.getRootContainerName(), payloadEnabled, settings.apiLayer(), trail);
  }

  private LogEvent.Built build(CorrelationInfo correlation, ComponentLocation location, Severity severity,
      TracePointFields.Trail trail, LogEvent.Fields fields, Warnings warnings) {
    return new LogEvent(policy, warnings).build(context(correlation, location, trail), severity, fields,
        Instant.now());
  }

  /** The business key of the execution at this event; a start takes it, an end ends it. */
  private TracePointFields.Trail trail(String tracePoint, TypedValue<Object> businessKey, Object messageAttributes,
      CorrelationInfo correlation, Warnings warnings) {
    return context.trail(correlation.getEventId(), tracePoint, source(businessKey), messageAttributes,
        settings.adopt(), KEYS, policy, warnings);
  }

  /**
   * Records the start of a flow, or takes it for the end; the duration is null for every other
   * trace point and for an end whose start is not held.
   */
  private Long flowDuration(String tracePoint, CorrelationInfo correlation, Warnings warnings) {
    if (TracePoints.startsFlow(tracePoint)) {
      STARTS.start(correlation.getEventId(), warnings);
    } else if (TracePoints.endsFlow(tracePoint)) {
      return STARTS.end(correlation.getEventId());
    }
    return null;
  }

  private LogEvent.Fields fields(ComponentLocation location, Severity severity, Warnings warnings,
      TypedValue<String> message, String eventName, String tracePoint, String processStage, String outcome,
      String outcomeCategory, TypedValue<Object> content, TypedValue<Object> payload, Map<String, Object> attributes,
      Object messageAttributes, Object error, Object status, Long duration) {
    TracePointFields.Derived derived = context.derive(new TracePointFields.Inputs(tracePoint, severity,
        messageAttributes, tracePoint != null && PAYLOAD_SIZE_POINTS.contains(tracePoint) ? held(payload) : TracePointFields.Held.NONE,
        error, status, duration, sourceOf(tracePoint, location),
        settings.headers(), this::placeOf, outcomeCategory), warnings);
    return new LogEvent.Fields(message.getValue(), eventName, tracePoint, processStage, outcome,
        source(content), source(payload), attributes, null, derived);
  }

  /** What the runtime holds of the payload, without reading it. */
  static TracePointFields.Held held(TypedValue<Object> typed) {
    if (typed == null) {
      return TracePointFields.Held.NONE;
    }
    return new TracePointFields.Held(typed.getByteLength(), typed.getDataType().getMediaType().toRfcString());
  }

  /** The source of the flow that writes consumer.start, read once per flow. */
  private Triggers.Source sourceOf(String tracePoint, ComponentLocation location) {
    if (!TracePoints.CONSUMER_START.equals(tracePoint) || locator == null) {
      return null;
    }
    return sources.computeIfAbsent(location.getRootContainerName(), flow -> {
      try {
        return locator.find(Location.builder().globalName(flow).addSourcePart().build())
            .map(Component::getIdentifier)
            .map(identifier -> Triggers.of(identifier.getNamespace(), identifier.getName()))
            .orElse(Triggers.OTHER);
      } catch (RuntimeException e) {
        return Triggers.OTHER;
      }
    });
  }

  /** The place of the component a failing-component text names; null when unknown. */
  private TracePointFields.Place placeOf(String path) {
    if (locator == null) {
      return null;
    }
    return places.computeIfAbsent(path, key -> {
      try {
        return locator.find(Location.builderFromStringRepresentation(key).build())
            .map(Component::getLocation)
            .map(place -> new TracePointFields.Place(place.getFileName().orElse(null),
                place.getLineInFile().orElse(null), place.getLocation()));
      } catch (RuntimeException e) {
        return java.util.Optional.empty();
      }
    }).orElse(null);
  }

  private static ContentReader.Source source(TypedValue<Object> typed) {
    if (typed == null) {
      return null;
    }
    org.mule.runtime.api.metadata.MediaType type = typed.getDataType().getMediaType();
    return new ContentReader.Source(typed.getValue(), type.getPrimaryType() + "/" + type.getSubType(),
        type.getCharset().orElse(StandardCharsets.UTF_8));
  }

  private Warnings warnings(ComponentLocation location) {
    return (field, rule, message) -> {
      if (warned.add(location.getLocation() + '|' + field + '|' + rule)) {
        LOG.warn("tenavu-logger: {}", message);
      }
    };
  }

  private java.util.Optional<String> nonEmpty(String name) {
    return properties.resolveStringProperty(name).filter(text -> !text.isEmpty());
  }

  private String required(String name) throws InitialisationException {
    java.util.Optional<String> value = nonEmpty(name);
    if (value.isEmpty()) {
      throw failure("tenavu-logger needs the property " + name + ", which is absent or empty", null);
    }
    return value.get();
  }

  private InitialisationException failure(String message, Throwable cause) {
    return new InitialisationException(I18nMessageFactory.createStaticMessage(message), cause, this);
  }
}
