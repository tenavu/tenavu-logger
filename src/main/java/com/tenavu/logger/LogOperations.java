/*
 * The two operations and the scope. Why two operations: an operation that returns a value
 * replaces the payload when it has no target, so "log" returns nothing and "log-json"
 * returns the event. "log-request" wraps an outbound call (OutboundCall); it lives here to
 * share the properties, the policy and the warnings (ADR 5).
 *
 * How to use: <tenavu-logger:log message="#['Order received']"/>. The application sets
 * tenavu.environment.name, and may set tenavu.service.version, tenavu.payload.enabled and the
 * data policy (tenavu/policy.yaml), tenavu.api.layer, tenavu.business_key.adopt and
 * tenavu.summary.enabled: the stages and calls recorded here are what an end summarises. What can
 * go wrong: a missing or wrong property or a policy that cannot load fails the deployment; after
 * the parameters are evaluated, logging does not fail the flow.
 *
 * "message" is a TypedValue although only its text is used: Mule rejects a required String that
 * resolves to null before the operation runs, and a null message must give an empty body.
 *
 * Every public method of this class is an operation or the scope: helpers stay private.
 */
package com.tenavu.logger;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.Supplier;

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
import org.mule.runtime.extension.api.annotation.param.display.Example;
import org.mule.runtime.extension.api.annotation.values.OfValues;
import org.mule.runtime.extension.api.annotation.param.display.Placement;
import org.mule.runtime.extension.api.runtime.parameter.CorrelationInfo;
import org.mule.runtime.extension.api.runtime.process.CompletionCallback;
import org.mule.runtime.extension.api.runtime.route.Chain;
import org.mule.sdk.api.runtime.source.DistributedTraceContextManager;
import org.slf4j.Logger;

import com.tenavu.logger.internal.LevelValues;
import com.tenavu.logger.internal.OutcomeCategoryValues;
import com.tenavu.logger.internal.TracePointValues;

/** Operations and scope that write structured log events. */
public class LogOperations implements Initialisable {

  private static final Categories CATEGORIES = Shared.CATEGORIES;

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
  private final DebugLines debugLines = new DebugLines(DEBUG, KEYS, reader);
  /** Shared with every other component of the application (Shared). */
  private static final FlowStarts STARTS = Shared.STARTS;
  private static final BusinessKeys KEYS = Shared.KEYS;
  private static final DebugSession DEBUG = Shared.DEBUG;
  /** The source of each flow that wrote consumer.start, read once. */
  /** The trace points whose row has a size or media type of the payload. */
  private static final Set<String> PAYLOAD_SIZE_POINTS =
      Set.of(TracePoints.SERVER_START, TracePoints.SERVER_END, TracePoints.CONSUMER_START);
  private final Map<String, Triggers.Source> sources = new ConcurrentHashMap<>();
  /** For the location of a failing component, on an error event and in a summary. */
  private final Function<String, TracePointFields.Place> places = TracePointFields.places(() -> locator);
  /** Whether a global name is a flow or a sub-flow, for the flow name in a global handler. */
  private final java.util.function.Predicate<String> flows = HandlerFlow.flows(() -> locator);
  /** The operation each scope wraps and how its attributes are read, found at its first execution. */
  private final Targets targets = new Targets(() -> locator.findAllLocations(), this::extensions);
  private final CallFields callFields = new CallFields(reader);
  /** Whether the call of each scope builds what it sends. */
  private final Map<String, Boolean> ownBodies = new ConcurrentHashMap<>();

  private Shared.Loaded loaded;

  @Override
  public void initialise() throws InitialisationException {
    try {
      // The application's loader: the extension's own does not see the files of a company jar.
      loaded = Shared.of(properties::resolveStringProperty, muleContext, locator);
    } catch (IllegalStateException e) {
      throw new InitialisationException(I18nMessageFactory.createStaticMessage(e.getMessage()), e, this);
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
   * @param status the HTTP status the flow answers with, for server.end, and for an error with a
   *     problem
   * @param problem the error body the flow answers with (contract section 3), for tracePoint error:
   *     JSON text or an object; its status decides the severity
   * @param failedStatuses the statuses the failed parts of a partial answered, for server.end and
   *     consumer.end
   */
  public void log(CorrelationInfo correlation, ComponentLocation location,
      // Injected by the runtime, no element or attribute of the XML.
      DistributedTraceContextManager tracing,
      @Optional(defaultValue = "INFO") @OfValues(LevelValues.class) @Example("INFO") @org.mule.runtime.extension.api.annotation.param.display.Summary("How serious the event is. Pick one of the list; any other value is written as INFO, with a warning.") String level,
      @Example("Order received") @org.mule.runtime.extension.api.annotation.param.display.Summary("The text of the event, its body.") TypedValue<String> message,
      @Optional @Example("order.received") @org.mule.runtime.extension.api.annotation.param.display.Summary("A fixed, lowercase, dotted name that tells what happened, to search the logs by.") String eventName,
      @Optional @OfValues(TracePointValues.class) @Example("server.start") @org.mule.runtime.extension.api.annotation.param.display.Summary("Where in the flow the event is written. Pick one of the list; the automatic events and the scope write the others.") String tracePoint,
      @Optional @Example("payment_authorisation") @org.mule.runtime.extension.api.annotation.param.display.Summary("The business step the event belongs to, in lowercase snake_case.") String processStage,
      @Optional @Example("payment_declined") @org.mule.runtime.extension.api.annotation.param.display.Summary("What happened, in lowercase snake_case. server.end and consumer.end compute it when it is empty.") String outcome,
      @Optional @OfValues(OutcomeCategoryValues.class) @Example("business") @org.mule.runtime.extension.api.annotation.param.display.Summary("Whether a failed end is a business or a technical failure. Computed when it is empty.") String outcomeCategory,
      // No expression: log patterns write the logger name, which no masking reaches.
      @Optional @Expression(ExpressionSupport.NOT_SUPPORTED) @Example("orders.payment") @org.mule.runtime.extension.api.annotation.param.display.Summary("A name written under tenavu.logger, to give these events their own logger. A text or a property, never an expression.") String loggerCategory,
      // No references: a literal (businessKey="ORD-1") is the key, not the name of an element.
      @Optional @ParameterDsl(allowReferences = false) @Example("#[payload.orderId]") @org.mule.runtime.extension.api.annotation.param.display.Summary("The record this execution is about, for example an order number. Read on server.start and consumer.start.") TypedValue<Object> businessKey,
      @Optional @Example("#[{orderId: payload.orderId}]") @org.mule.runtime.extension.api.annotation.param.display.Summary("What you choose to log besides the message; the data policy masks it.") TypedValue<Object> content,
      @Optional(defaultValue = "#[payload]") @Placement(tab = Placement.ADVANCED_TAB) @org.mule.runtime.extension.api.annotation.param.display.Summary("The message payload: its size and media type and, at DEBUG on a flow's start and end, its masked value. The default is the current payload.") TypedValue<Object> payload,
      @Optional @Example("#[{'order.channel': 'web'}]") @org.mule.runtime.extension.api.annotation.param.display.Summary("Further fields of the event, with dotted keys.") Map<String, Object> attributes,
      @Optional(defaultValue = "#[attributes]") @Placement(tab = Placement.ADVANCED_TAB) @org.mule.runtime.extension.api.annotation.param.display.Summary("The message attributes, read for the fields of the trace point. The default is the current attributes.") Object messageAttributes,
      @Optional(defaultValue = "#[error]") @Placement(tab = Placement.ADVANCED_TAB) @org.mule.runtime.extension.api.annotation.param.display.Summary("The error of an error handler, read for the error and outcome fields. The default is the current error.") Object error,
      @Optional(defaultValue = "#[vars.httpStatus]") @Placement(tab = Placement.ADVANCED_TAB) @org.mule.runtime.extension.api.annotation.param.display.Summary("The HTTP status the flow answers with, for server.end and for an error with a problem. The default is vars.httpStatus.") Object status,
      // No references: a literal is the problem, not the name of an element.
      @Optional @ParameterDsl(allowReferences = false) @Example("#[vars.problem]") @org.mule.runtime.extension.api.annotation.param.display.Summary("The error body the flow answers with, for tracePoint error: JSON text or an object. Its status decides the severity.") TypedValue<Object> problem,
      @Optional(defaultValue = "#[vars.tenavuFailedStatuses]") @ParameterDsl(allowReferences = false) @Placement(tab = Placement.ADVANCED_TAB) @org.mule.runtime.extension.api.annotation.param.display.Summary("The statuses the failed parts of a partial answered, for server.end and consumer.end. The default is vars.tenavuFailedStatuses.") TypedValue<Object> failedStatuses) {
    // The element and the properties give no usable settings: one warning was written, nothing is.
    if (!loaded.usable()) {
      return;
    }
    Warnings warnings = warnings(location);
    // Before the level check: the status of a problem decides the severity.
    Problem body = Problem.of(tracePoint, source(problem), warnings);
    Severity severity = severity(level, body, warnings);
    // Asked first: with no session on this is one read, and nothing below looks at it.
    boolean debug = DEBUG.open();
    // Before the level check: a disabled end still forgets its start, a disabled start still takes
    // the business key, and either replaces the automatic one.
    String execution = byHand(tracePoint, correlation.getEventId());
    FlowStarts.Ended ended = flowStart(tracePoint, execution, warnings);
    stage(tracePoint, processStage, correlation.getEventId(), warnings);
    logged(tracePoint, error, correlation.getEventId(), warnings);
    boolean boundary = TracePoints.startsFlow(tracePoint) || TracePoints.endsFlow(tracePoint);
    TracePointFields.Trail taken = boundary
        ? trail(tracePoint, businessKey, messageAttributes, execution, warnings)
        : null;
    if (debug) {
      debugLines.markClient(tracePoint, execution, messageAttributes, warnings);
    }
    Logger events = CATEGORIES.operation(tracePoint, loggerCategory, warnings);
    // Checked first: a disabled level costs no masking and reads nothing.
    boolean written = severity.isEnabled(events);
    Instant now = written || debug ? Instant.now() : null;
    // Read once: the extra line takes the original's ids.
    TraceContext trace = written || debug ? TraceContext.of(tracing) : TraceContext.NONE;
    TracePointFields.Trail known = taken;
    if (written) {
      // Any other point only looks the key up, and only for an event that is written.
      TracePointFields.Trail trail = boundary
          ? taken
          : trail(tracePoint, businessKey, messageAttributes, execution, warnings);
      known = trail;
      LogEvent.Fields fields = fields(location, severity, warnings, message, eventName, tracePoint,
          processStage, outcome, outcomeCategory, content, payload, attributes, messageAttributes, error, status,
          ended.durationMs(), body, failedStatuses).with(summary(ended, error, warnings));
      EventWriter.write(events, severity,
          build(correlation, location, trace, error, severity, trail, fields, now, warnings),
          warnings);
    }
    if (debug) {
      debugLines.line(correlation.getCorrelationId(), correlation.getEventId(), severity, written, now, known,
          () -> trail(tracePoint, businessKey, messageAttributes, execution, warnings),
          trail -> context(correlation, location, trace, trail, error),
          () -> fields(location, Severity.DEBUG, warnings, message, eventName, tracePoint, processStage, outcome,
              outcomeCategory, content, payload, attributes, messageAttributes, error, status, ended.durationMs(), body,
              failedStatuses),
          new LogEvent(loaded.policy(), warnings), warnings);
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
   * @param status the HTTP status the flow answers with, as in log
   * @param problem the error body, as in log
   * @param failedStatuses the statuses of the failed parts of a partial, as in log
   */
  // A String with a strict media type: Mule then adds no parameter besides target and
  // targetValue (no outputMimeType, no streamingStrategy).
  @MediaType(MediaType.APPLICATION_JSON)
  public String logJson(CorrelationInfo correlation, ComponentLocation location,
      // Injected by the runtime, no element or attribute of the XML.
      DistributedTraceContextManager tracing,
      @Optional(defaultValue = "INFO") @OfValues(LevelValues.class) @Example("INFO") @org.mule.runtime.extension.api.annotation.param.display.Summary("How serious the event is. Pick one of the list; any other value is written as INFO, with a warning.") String level,
      @Example("Order received") @org.mule.runtime.extension.api.annotation.param.display.Summary("The text of the event, its body.") TypedValue<String> message,
      @Optional @Example("order.received") @org.mule.runtime.extension.api.annotation.param.display.Summary("A fixed, lowercase, dotted name that tells what happened, to search the logs by.") String eventName,
      @Optional @OfValues(TracePointValues.class) @Example("server.start") @org.mule.runtime.extension.api.annotation.param.display.Summary("Where in the flow the event is written. Pick one of the list; the automatic events and the scope write the others.") String tracePoint,
      @Optional @Example("payment_authorisation") @org.mule.runtime.extension.api.annotation.param.display.Summary("The business step the event belongs to, in lowercase snake_case.") String processStage,
      @Optional @Example("payment_declined") @org.mule.runtime.extension.api.annotation.param.display.Summary("What happened, in lowercase snake_case. server.end and consumer.end compute it when it is empty.") String outcome,
      @Optional @OfValues(OutcomeCategoryValues.class) @Example("business") @org.mule.runtime.extension.api.annotation.param.display.Summary("Whether a failed end is a business or a technical failure. Computed when it is empty.") String outcomeCategory,
      // No expression: log patterns write the logger name, which no masking reaches.
      @Optional @Expression(ExpressionSupport.NOT_SUPPORTED) @Example("orders.payment") @org.mule.runtime.extension.api.annotation.param.display.Summary("A name written under tenavu.logger, to give these events their own logger. A text or a property, never an expression.") String loggerCategory,
      // No references: a literal (businessKey="ORD-1") is the key, not the name of an element.
      @Optional @ParameterDsl(allowReferences = false) @Example("#[payload.orderId]") @org.mule.runtime.extension.api.annotation.param.display.Summary("The record this execution is about, for example an order number. Read on server.start and consumer.start.") TypedValue<Object> businessKey,
      @Optional @Example("#[{orderId: payload.orderId}]") @org.mule.runtime.extension.api.annotation.param.display.Summary("What you choose to log besides the message; the data policy masks it.") TypedValue<Object> content,
      @Optional(defaultValue = "#[payload]") @Placement(tab = Placement.ADVANCED_TAB) @org.mule.runtime.extension.api.annotation.param.display.Summary("The message payload: its size and media type and, at DEBUG on a flow's start and end, its masked value. The default is the current payload.") TypedValue<Object> payload,
      @Optional @Example("#[{'order.channel': 'web'}]") @org.mule.runtime.extension.api.annotation.param.display.Summary("Further fields of the event, with dotted keys.") Map<String, Object> attributes,
      @Optional(defaultValue = "#[attributes]") @Placement(tab = Placement.ADVANCED_TAB) @org.mule.runtime.extension.api.annotation.param.display.Summary("The message attributes, read for the fields of the trace point. The default is the current attributes.") Object messageAttributes,
      @Optional(defaultValue = "#[error]") @Placement(tab = Placement.ADVANCED_TAB) @org.mule.runtime.extension.api.annotation.param.display.Summary("The error of an error handler, read for the error and outcome fields. The default is the current error.") Object error,
      @Optional(defaultValue = "#[vars.httpStatus]") @Placement(tab = Placement.ADVANCED_TAB) @org.mule.runtime.extension.api.annotation.param.display.Summary("The HTTP status the flow answers with, for server.end and for an error with a problem. The default is vars.httpStatus.") Object status,
      // No references: a literal is the problem, not the name of an element.
      @Optional @ParameterDsl(allowReferences = false) @Example("#[vars.problem]") @org.mule.runtime.extension.api.annotation.param.display.Summary("The error body the flow answers with, for tracePoint error: JSON text or an object. Its status decides the severity.") TypedValue<Object> problem,
      @Optional(defaultValue = "#[vars.tenavuFailedStatuses]") @ParameterDsl(allowReferences = false) @Placement(tab = Placement.ADVANCED_TAB) @org.mule.runtime.extension.api.annotation.param.display.Summary("The statuses the failed parts of a partial answered, for server.end and consumer.end. The default is vars.tenavuFailedStatuses.") TypedValue<Object> failedStatuses) {
    if (!loaded.usable()) {
      return null;
    }
    Warnings warnings = warnings(location);
    Problem body = Problem.of(tracePoint, source(problem), warnings);
    Severity severity = severity(level, body, warnings);
    boolean debug = DEBUG.open();
    String execution = byHand(tracePoint, correlation.getEventId());
    FlowStarts.Ended ended = flowStart(tracePoint, execution, warnings);
    stage(tracePoint, processStage, correlation.getEventId(), warnings);
    logged(tracePoint, error, correlation.getEventId(), warnings);
    TracePointFields.Trail trail = trail(tracePoint, businessKey, messageAttributes, execution, warnings);
    if (debug) {
      debugLines.markClient(tracePoint, execution, messageAttributes, warnings);
    }
    LogEvent.Fields fields = fields(location, severity, warnings, message, eventName, tracePoint,
        processStage, outcome, outcomeCategory, content, payload, attributes, messageAttributes, error, status,
        ended.durationMs(), body, failedStatuses).with(summary(ended, error, warnings));
    Instant now = Instant.now();
    TraceContext trace = TraceContext.of(tracing);
    LogEvent.Built event = build(correlation, location, trace, error, severity, trail, fields, now, warnings);
    Logger events = CATEGORIES.operation(tracePoint, loggerCategory, warnings);
    boolean written = severity.isEnabled(events);
    if (written) {
      EventWriter.write(events, severity, event, warnings);
    }
    if (debug) {
      // The extra line goes to the logger only: the target holds the original.
      debugLines.line(correlation.getCorrelationId(), correlation.getEventId(), severity, written, now, trail, null,
          known -> context(correlation, location, trace, known, error),
          () -> fields(location, Severity.DEBUG, warnings, message, eventName, tracePoint, processStage, outcome,
              outcomeCategory, content, payload, attributes, messageAttributes, error, status, ended.durationMs(), body,
              failedStatuses),
          new LogEvent(loaded.policy(), warnings), warnings);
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
      // Injected by the runtime, no element or attribute of the XML.
      DistributedTraceContextManager tracing,
      @Optional(defaultValue = "INFO") @OfValues(LevelValues.class) @Example("INFO") @org.mule.runtime.extension.api.annotation.param.display.Summary("How serious the event is. Pick one of the list; any other value is written as INFO, with a warning.") String level,
      @Optional @Expression(ExpressionSupport.NOT_SUPPORTED) @Example("orders.payment") @org.mule.runtime.extension.api.annotation.param.display.Summary("A name written under tenavu.logger, to give these events their own logger. A text or a property, never an expression.") String loggerCategory,
      @Optional @Example("Calling the payments API") @org.mule.runtime.extension.api.annotation.param.display.Summary("The text of the event, its body.") String message,
      @Optional @Example("order.received") @org.mule.runtime.extension.api.annotation.param.display.Summary("A fixed, lowercase, dotted name that tells what happened, to search the logs by.") String eventName,
      @Optional @Example("payment_authorisation") @org.mule.runtime.extension.api.annotation.param.display.Summary("The business step the event belongs to, in lowercase snake_case.") String processStage,
      @Optional @Example("payments-api") @org.mule.runtime.extension.api.annotation.param.display.Summary("The logical name of what is called, written as server.service.name.") String peer,
      // A scope accepts no parameter written as a child element.
      @Optional(defaultValue = "#[payload]") @ParameterDsl(allowInlineDefinition = false)
      @Placement(tab = Placement.ADVANCED_TAB) @org.mule.runtime.extension.api.annotation.param.display.Summary("The message payload: its size and media type and, at DEBUG on a flow's start and end, its masked value. The default is the current payload.") TypedValue<Object> payload,
      @Optional @ParameterDsl(allowInlineDefinition = false) @Example("#[{'order.channel': 'web'}]") @org.mule.runtime.extension.api.annotation.param.display.Summary("Further fields of the event, with dotted keys.") Map<String, Object> attributes,
      @Optional(defaultValue = "#[attributes]") @ParameterDsl(allowInlineDefinition = false)
      @Placement(tab = Placement.ADVANCED_TAB) @org.mule.runtime.extension.api.annotation.param.display.Summary("The message attributes, read for the fields of the trace point. The default is the current attributes.") Object messageAttributes,
      Chain operations,
      CompletionCallback<Object, Object> callback) {
    if (!loaded.usable()) {
      operations.process(callback::success, (error, previous) -> callback.error(error));
      return;
    }
    Warnings warnings = warnings(location);
    Severity severity = Severity.of(level, warnings);
    // Once for the scope, whatever its events.
    stage(null, processStage, correlation.getEventId(), warnings);
    CallFields.Target target = targets.of(location.getLocation(), warnings);
    // One logger for both events of this execution, known once the wrapped connector is.
    Logger events = CATEGORIES.call(target.publish(), target.connector(), loggerCategory, warnings);
    // The key the execution holds before the call, for both events.
    TracePointFields.Trail held = trail(null, null, null, correlation.getEventId(), warnings);
    // A scope has no error parameter: in a global handler its flow name needs the error.
    Object handled = HandlerFlow.inHandler(location) ? HandlerFlow.handed(correlation.getEventId(), warnings) : null;
    new OutboundCall(new LogEvent(loaded.policy(), warnings), context(correlation, location, TraceContext.of(tracing), held, handled), warnings,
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
            target, loaded.settings().headers(), messageAttributes),
        callFields,
        loaded.settings().summary()
            ? OutboundCall.Calls.of(STARTS, correlation.getEventId(), warnings)
            : OutboundCall.Calls.NONE,
        DEBUG.probe(correlation.getCorrelationId(), held.businessKey(), KEYS, correlation.getEventId()))
        .ownBody(buildsBody(location.getLocation(), target))
        .run(operations, callback);
  }

  /** Read from the configuration once per scope (OutboundCall.buildsBody). */
  private boolean buildsBody(String scope, CallFields.Target target) {
    return ownBodies.computeIfAbsent(scope, path -> {
      if (target.place() == null) {
        return false;
      }
      try {
        return OutboundCall.buildsBody(target, FlowModel.written(locator, path),
            FlowModel.parameters(locator, target.place().path()));
      } catch (RuntimeException | LinkageError e) {
        return false;
      }
    });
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
      TraceContext trace, TracePointFields.Trail trail, Object error) {
    return loaded.context(correlation.getCorrelationId(), HandlerFlow.name(location, () -> error, flows), trail)
        .with(trace);
  }

  private static Severity severity(String level, Problem problem, Warnings warnings) {
    Severity given = Severity.of(level, warnings);
    return problem == null ? given : problem.severity(given);
  }

  /**
   * Records the error of an error event for the summary, whatever the level, so that an end given
   * none, after a handler that continued too, can still say what failed.
   */
  private void logged(String tracePoint, Object error, String eventId, Warnings warnings) {
    if (!TracePoints.ERROR.equals(tracePoint) || !(error instanceof org.mule.runtime.api.message.Error failed)
        || !loaded.settings().summary()) {
      return;
    }
    try {
      if (STARTS.recording(eventId)) {
        STARTS.error(eventId, Summary.describe(failed, places), warnings);
      }
    } catch (RuntimeException | StackOverflowError | LinkageError e) {
      STARTS.lose(eventId);
      warnings.warn("summary", "failed", "tenavu.summary is left out: an error could not be recorded ("
          + e.getClass().getName() + ")");
    }
  }

  private LogEvent.Built build(CorrelationInfo correlation, ComponentLocation location,
      TraceContext trace, Object error, Severity severity, TracePointFields.Trail trail, LogEvent.Fields fields, Instant now, Warnings warnings) {
    return new LogEvent(loaded.policy(), warnings).build(context(correlation, location, trace, trail, error), severity,
        fields, now);
  }

  /**
   * Tells the traced execution of a start or end written by hand, so that no automatic one is
   * written. Returns the event id the point is taken under: for a start, that of the execution, so
   * that its key and time are the execution's also when a flow it calls logs it.
   */
  private static String byHand(String tracePoint, String eventId) {
    boolean start = TracePoints.startsFlow(tracePoint);
    if (start || TracePoints.endsFlow(tracePoint)) {
      Executions.Execution traced = Shared.EXECUTIONS.find(eventId);
      if (traced != null) {
        if (start) {
          traced.cancelStart();
          return traced.id;
        }
        traced.endByHand();
      }
    }
    return eventId;
  }

  /** The business key of the execution at this event; a start takes it, an end ends it. */
  private TracePointFields.Trail trail(String tracePoint, TypedValue<Object> businessKey, Object messageAttributes,
      String eventId, Warnings warnings) {
    return context.trail(eventId, tracePoint, source(businessKey), messageAttributes,
        loaded.settings().adopt(), KEYS, loaded.policy(), warnings);
  }

  /**
   * Records the start of a flow, or takes it for the end; nothing is taken by any other trace
   * point or by an end whose start is not held.
   */
  private FlowStarts.Ended flowStart(String tracePoint, String eventId, Warnings warnings) {
    if (TracePoints.startsFlow(tracePoint)) {
      STARTS.start(eventId, warnings);
    } else if (TracePoints.endsFlow(tracePoint)) {
      return STARTS.take(eventId);
    }
    return FlowStarts.Ended.NONE;
  }

  /** Records the stage for the summary, whatever the level; an end's own stage is not one. */
  private void stage(String tracePoint, String processStage, String eventId, Warnings warnings) {
    if (!loaded.settings().summary() || TracePoints.endsFlow(tracePoint)) {
      return;
    }
    try {
      STARTS.stage(eventId, processStage, warnings);
    } catch (RuntimeException | StackOverflowError e) {
      STARTS.lose(eventId);
      warnings.warn("summary", "failed", "tenavu.summary is left out: a stage could not be recorded ("
          + e.getClass().getName() + ")");
    }
  }

  /** The summary an end carries, with the error it is given; null when it carries none. */
  private Map<String, Object> summary(FlowStarts.Ended ended, Object error, Warnings warnings) {
    if (!ended.carries() || !loaded.settings().summary()) {
      return null;
    }
    try {
      return Summary.of(ended.summary(), error, places);
    } catch (RuntimeException | StackOverflowError | LinkageError e) {
      warnings.warn("summary", "failed", "tenavu.summary is left out: it could not be built ("
          + e.getClass().getName() + ")");
      return null;
    }
  }

  private LogEvent.Fields fields(ComponentLocation location, Severity severity, Warnings warnings,
      TypedValue<String> message, String eventName, String tracePoint, String processStage, String outcome,
      String outcomeCategory, TypedValue<Object> content, TypedValue<Object> payload, Map<String, Object> attributes,
      Object messageAttributes, Object error, Object status, Long duration, Problem problem,
      TypedValue<Object> failedStatuses) {
    // Read only for a partial end.
    Object failed = TracePoints.endsFlow(tracePoint) && TracePointFields.PARTIAL.equals(outcome)
        ? statuses(source(failedStatuses))
        : null;
    TracePointFields.Derived derived = context.derive(new TracePointFields.Inputs(tracePoint, severity,
        messageAttributes, tracePoint != null && PAYLOAD_SIZE_POINTS.contains(tracePoint) ? held(payload) : TracePointFields.Held.NONE,
        error, status, duration, sourceOf(tracePoint, location),
        loaded.settings().headers(), places, outcomeCategory, outcome, failed, problem), warnings);
    return new LogEvent.Fields(message.getValue(), eventName, tracePoint, processStage, outcome,
        source(content), source(payload), attributes, null, derived);
  }

  /**
   * The value of failedStatuses: as it is, or read when it is JSON; what cannot be read stays as it
   * is, which is not a list.
   */
  static Object statuses(ContentReader.Source source) {
    if (source == null || source.value() == null || source.value() instanceof java.util.List<?>
        || !ContentReader.isJson(source.mediaType().toLowerCase(java.util.Locale.ROOT))) {
      return source == null ? null : source.value();
    }
    try {
      return com.tenavu.logger.internal.policy.DataPolicy.parseJson(ContentReader.text(source));
    } catch (java.io.IOException | ContentReader.NotRead | RuntimeException e) {
      return source.value();
    }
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

  static ContentReader.Source source(TypedValue<Object> typed) {
    if (typed == null) {
      return null;
    }
    org.mule.runtime.api.metadata.MediaType type = typed.getDataType().getMediaType();
    return new ContentReader.Source(typed.getValue(), type.getPrimaryType() + "/" + type.getSubType(),
        type.getCharset().orElse(StandardCharsets.UTF_8));
  }

  private Warnings warnings(ComponentLocation location) {
    return Shared.warnings(warned, location.getLocation());
  }
}
