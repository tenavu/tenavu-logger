/*
 * The two operations and the scope. Why two operations: an operation that returns a value
 * replaces the payload when it has no target, so "log" returns nothing and "log-to-target"
 * returns the event. "log-request" wraps an outbound call (OutboundCall); it lives here to
 * share the properties, the policy and the warnings (ADR 5).
 *
 * How to use: <tenavu-logger:log message="#['Order received']"/>. The application sets
 * tenavu.environment.name, and may set tenavu.service.version, tenavu.payload.enabled and the
 * data policy (tenavu/policy.yaml). What can go wrong: a missing or wrong property or a policy
 * that cannot load fails the deployment; after the parameters are evaluated, logging does not
 * fail the flow.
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

import org.mule.runtime.api.component.ConfigurationProperties;
import org.mule.runtime.api.component.location.ComponentLocation;
import org.mule.runtime.api.i18n.I18nMessageFactory;
import org.mule.runtime.api.lifecycle.Initialisable;
import org.mule.runtime.api.lifecycle.InitialisationException;
import org.mule.runtime.api.metadata.TypedValue;
import org.mule.runtime.core.api.MuleContext;
import org.mule.runtime.extension.api.annotation.dsl.xml.ParameterDsl;
import org.mule.runtime.extension.api.annotation.param.MediaType;
import org.mule.runtime.extension.api.annotation.param.Optional;
import org.mule.runtime.extension.api.runtime.parameter.CorrelationInfo;
import org.mule.runtime.extension.api.runtime.process.CompletionCallback;
import org.mule.runtime.extension.api.runtime.route.Chain;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Operations and scope that write structured log events. */
public class LogOperations implements Initialisable {

  private static final Logger EVENTS = LoggerFactory.getLogger("tenavu.logger");
  private static final Logger LOG = LoggerFactory.getLogger("com.tenavu.logger");

  private static final String ENVIRONMENT = "tenavu.environment.name";
  private static final String VERSION = "tenavu.service.version";
  private static final String PAYLOAD_ENABLED = "tenavu.payload.enabled";

  @Inject
  private ConfigurationProperties properties;

  /** Only for the application's class loader (ADR 1). */
  @Inject
  private MuleContext muleContext;

  /** Element, field and rule already warned about; none of the three comes from the data. */
  private final Set<String> warned = ConcurrentHashMap.newKeySet();

  private DataPolicy policy;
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
      // The application's loader: the extension's own does not see the files of a company jar.
      policy = Policies.of(muleContext.getExecutionClassLoader(),
          Policies.lookup(properties::resolveStringProperty));
    } catch (PolicyException e) {
      throw failure("tenavu-logger cannot load the data policy. " + e.getMessage(), e);
    }
  }

  /**
   * Writes one log event to the logger tenavu.logger. The Mule message is not changed.
   *
   * @param level TRACE, DEBUG, INFO, WARN or ERROR
   * @param message the event's body
   * @param eventName a fixed, lowercase, dotted name of the event
   * @param tracePoint START, END, BEFORE_REQUEST, AFTER_REQUEST, FLOW or EXCEPTION
   * @param processStage the business process stage
   * @param outcome the outcome, in lowercase snake_case
   * @param content what the application chooses to log, masked
   * @param payload the payload, written only at TRACE or DEBUG where the environment enables it
   * @param attributes further top-level fields, with dotted keys
   */
  public void log(CorrelationInfo correlation, ComponentLocation location,
      @Optional(defaultValue = "INFO") String level,
      TypedValue<String> message,
      @Optional String eventName,
      @Optional String tracePoint,
      @Optional String processStage,
      @Optional String outcome,
      @Optional TypedValue<Object> content,
      @Optional TypedValue<Object> payload,
      @Optional Map<String, Object> attributes) {
    Warnings warnings = warnings(location);
    Severity severity = Severity.of(level, warnings);
    // Checked first: a disabled level costs no masking and reads nothing.
    if (severity.isEnabled(EVENTS)) {
      LogEvent.Fields fields = new LogEvent.Fields(message.getValue(), eventName, tracePoint, processStage,
          outcome, source(content), source(payload), attributes);
      severity.write(EVENTS, line(correlation, location, severity, fields, warnings));
    }
  }

  /**
   * Writes the same event as log and returns it, also when the level is not enabled. Use it
   * with a target: without one the event replaces the payload.
   *
   * @param level TRACE, DEBUG, INFO, WARN or ERROR
   * @param message the event's body
   * @param eventName a fixed, lowercase, dotted name of the event
   * @param tracePoint START, END, BEFORE_REQUEST, AFTER_REQUEST, FLOW or EXCEPTION
   * @param processStage the business process stage
   * @param outcome the outcome, in lowercase snake_case
   * @param content what the application chooses to log, masked
   * @param payload the payload, written only at TRACE or DEBUG where the environment enables it
   * @param attributes further top-level fields, with dotted keys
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
      @Optional TypedValue<Object> content,
      @Optional TypedValue<Object> payload,
      @Optional Map<String, Object> attributes) {
    Warnings warnings = warnings(location);
    Severity severity = Severity.of(level, warnings);
    LogEvent.Fields fields = new LogEvent.Fields(message.getValue(), eventName, tracePoint, processStage,
        outcome, source(content), source(payload), attributes);
    String line = line(correlation, location, severity, fields, warnings);
    if (severity.isEnabled(EVENTS)) {
      severity.write(EVENTS, line);
    }
    return line;
  }

  /**
   * Logs the start and the end of the outbound call it wraps, with the time it took. When the
   * call fails, the end is written at ERROR and the same error goes on to the flow.
   *
   * @param level the level of the events of a call that succeeds: TRACE, DEBUG, INFO, WARN or ERROR
   * @param message the body of both events; without it they say how the call went
   * @param eventName a fixed, lowercase, dotted name of the events
   * @param processStage the business process stage
   * @param attributes further top-level fields, with dotted keys, read before the call
   * @param operations the processors of the outbound call
   */
  // A strict media type: the result is the chain's, so no outputMimeType parameters.
  @MediaType(value = "*/*", strict = true)
  public void logRequest(CorrelationInfo correlation, ComponentLocation location,
      @Optional(defaultValue = "INFO") String level,
      @Optional String message,
      @Optional String eventName,
      @Optional String processStage,
      // A scope accepts no parameter written as a child element.
      @Optional @ParameterDsl(allowInlineDefinition = false) Map<String, Object> attributes,
      Chain operations,
      CompletionCallback<Object, Object> callback) {
    Warnings warnings = warnings(location);
    new OutboundCall(new LogEvent(policy, warnings), context(correlation, location), warnings,
        new OutboundCall.Sink() {
          @Override
          public boolean isEnabled(Severity severity) {
            return severity.isEnabled(EVENTS);
          }

          @Override
          public void write(Severity severity, String line) {
            severity.write(EVENTS, line);
          }
        },
        Severity.of(level, warnings),
        new OutboundCall.Parameters(message, eventName, processStage, attributes))
        .run(operations, callback);
  }

  private LogEvent.Context context(CorrelationInfo correlation, ComponentLocation location) {
    return new LogEvent.Context(serviceName, serviceVersion, environment,
        correlation.getCorrelationId(), location.getRootContainerName(), payloadEnabled);
  }

  private String line(CorrelationInfo correlation, ComponentLocation location, Severity severity,
      LogEvent.Fields fields, Warnings warnings) {
    return new LogEvent(policy, warnings).line(context(correlation, location), severity, fields, Instant.now());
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
