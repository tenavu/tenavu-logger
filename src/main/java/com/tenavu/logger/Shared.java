/*
 * What the operations and the automatic events share in one application: the properties and the
 * data policy as loaded, the loggers, the flow starts, the business keys and the traced
 * executions. Why static: the runtime makes one instance of the operations for each processor and
 * one of the registered object (measured on CE 4.9.0), and the extension's class loader is the
 * application's own, so this is one of each for each application. What can go wrong: load throws
 * IllegalStateException with the text that fails the deployment.
 */
package com.tenavu.logger;

import com.tenavu.logger.internal.policy.DataPolicy;
import com.tenavu.logger.internal.policy.PolicyException;

import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** The state of one application. */
final class Shared {

  static final Logger LOG = LoggerFactory.getLogger("com.tenavu.logger");
  /**
   * One map of the loggers used. A lambda, not a method reference: log4j picks the logging context
   * from the class that calls getLogger, which must be one of this extension.
   */
  static final Categories CATEGORIES = new Categories(name -> LoggerFactory.getLogger(name));
  /** A start written by one component must be found by the end written by another. */
  static final FlowStarts STARTS = new FlowStarts(System::nanoTime);
  /** The key one component takes, the others write. */
  static final BusinessKeys KEYS = new BusinessKeys();
  /** The debug session, set by load from the properties; no session is a volatile read. */
  static final DebugSession DEBUG =
      new DebugSession(Instant::now, message -> warn("tenavu-logger: {}", message));
  /** The executions the automatic flow events trace; empty unless they are on. */
  static final Executions EXECUTIONS = new Executions(Executions.LIMIT);

  private static final String ENVIRONMENT = "tenavu.environment.name";
  private static final String VERSION = "tenavu.service.version";
  private static final String PAYLOAD_ENABLED = "tenavu.payload.enabled";

  /** The properties and the policy, loaded and checked. */
  record Loaded(DataPolicy policy, Settings settings, String serviceName, String serviceVersion,
      String environment, boolean payloadEnabled) {

    LogEvent.Context context(String correlationId, String flow, TracePointFields.Trail trail) {
      return new LogEvent.Context(serviceName, serviceVersion, environment, correlationId, flow, payloadEnabled,
          settings.apiLayer(), trail);
    }
  }

  private Shared() {
  }

  /** {@code application} gives the application's class loader, the only one that sees a company jar (ADR 1). */
  static Loaded load(Function<String, Optional<String>> property, Supplier<ClassLoader> application) {
    String environment = required(ENVIRONMENT, property);
    String serviceName = required("app.name", property);
    String serviceVersion = property.apply(VERSION).filter(text -> !text.isEmpty()).orElse(null);
    // Not filtered: an empty value is neither true nor false.
    String enabled = property.apply(PAYLOAD_ENABLED).orElse("false");
    if (!enabled.equals("true") && !enabled.equals("false")) {
      throw new IllegalStateException(PAYLOAD_ENABLED + " must be true or false");
    }
    Settings settings;
    try {
      settings = Settings.of(property);
    } catch (IllegalArgumentException e) {
      throw new IllegalStateException("tenavu-logger: " + e.getMessage(), e);
    }
    // The map of starts keeps nothing for the summaries when they are off.
    STARTS.summaries(settings.summary());
    // After the properties are checked: a session that is on says so, once for the application.
    DEBUG.configure(settings.debug(), CATEGORIES.debug());
    try {
      DataPolicy policy = Policies.of(application.get(), Policies.lookup(property));
      return new Loaded(policy, settings, serviceName, serviceVersion, environment, enabled.equals("true"));
    } catch (PolicyException e) {
      throw new IllegalStateException("tenavu-logger cannot load the data policy. " + e.getMessage(), e);
    }
  }

  /** A warning of com.tenavu.logger that never throws: warnings are written where a flow is running. */
  static void warn(String format, Object argument) {
    try {
      LOG.warn(format, argument);
    } catch (RuntimeException | StackOverflowError | LinkageError e) {
      // A logging system that fails has nowhere to say so, and the flow goes on.
    }
  }

  /** Warnings written once for each element, field and rule; none of the three comes from the data. */
  static Warnings warnings(Set<String> warned, String element) {
    return (field, rule, message) -> {
      if (warned.add(element + '|' + field + '|' + rule)) {
        warn("tenavu-logger: {}", message);
      }
    };
  }

  private static String required(String name, Function<String, Optional<String>> property) {
    Optional<String> value = property.apply(name).filter(text -> !text.isEmpty());
    if (value.isEmpty()) {
      throw new IllegalStateException("tenavu-logger needs the property " + name + ", which is absent or empty");
    }
    return value.get();
  }
}
