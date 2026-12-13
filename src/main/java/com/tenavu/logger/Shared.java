/*
 * What the operations and the automatic events share in one application: the properties and the
 * data policy as loaded, the loggers, the flow starts, the business keys and the traced
 * executions. Why static: the runtime makes one instance of the operations for each processor and
 * one of the registered object (measured on CE 4.9.0), and the extension's class loader is the
 * application's own, so this is one of each for each application. What can go wrong: load throws
 * IllegalStateException with the text that fails the deployment.
 */
package com.tenavu.logger;

import com.tenavu.logger.internal.TenavuLoggerConfig;
import com.tenavu.logger.internal.policy.DataPolicy;
import com.tenavu.logger.internal.policy.PolicyException;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;

import org.mule.runtime.api.component.ComponentIdentifier;
import org.mule.runtime.api.component.location.ComponentLocation;
import org.mule.runtime.api.component.location.ConfigurationComponentLocator;
import org.mule.runtime.core.api.MuleContext;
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

  /** What every processor and the registration of one application share; see {@link #of}. */
  private static Loaded loadedOnce;
  private static MuleContext loadedFor;

  private static final String ENVIRONMENT = "tenavu.environment.name";
  private static final String VERSION = "tenavu.service.version";
  private static final String PAYLOAD_ENABLED = "tenavu.payload.enabled";

  /**
   * The properties and the policy, loaded and checked. The policy and the properties' own values
   * are checked at deployment. The values that the global element may give (the environment, the
   * version, the payload switch and the settings) are final at the first use when the application
   * has the element, because the runtime builds its configuration after the extension's objects
   * (design.md of connector-ergonomics, "Spike result"); without the element they are final now.
   */
  static final class Loaded {

    /** The values that may come from the element. */
    record Late(Settings settings, String serviceName, String serviceVersion, String environment,
        boolean payloadEnabled) {
    }

    private final DataPolicy policy;
    private final Supplier<Late> late;
    private volatile Late resolved;
    private volatile IllegalStateException failure;
    /** The texts already warned about. */
    private final Set<String> said = new java.util.HashSet<>();

    Loaded(DataPolicy policy, Settings settings, String serviceName, String serviceVersion, String environment,
        boolean payloadEnabled) {
      this(policy, new Late(settings, serviceName, serviceVersion, environment, payloadEnabled));
    }

    Loaded(DataPolicy policy, Late fixed) {
      this.policy = policy;
      this.resolved = fixed;
      this.late = () -> fixed;
    }

    Loaded(DataPolicy policy, Supplier<Late> late) {
      this.policy = policy;
      this.late = late;
    }

    DataPolicy policy() {
      return policy;
    }

    Settings settings() {
      return late().settings();
    }

    String environment() {
      return late().environment();
    }

    String serviceName() {
      return late().serviceName();
    }

    String serviceVersion() {
      return late().serviceVersion();
    }

    boolean payloadEnabled() {
      return late().payloadEnabled();
    }

    /**
     * Whether the values are usable: false, with one warning, when the element and the properties
     * give none or disagree. Nothing is written then, and no flow raises an error.
     */
    boolean usable() {
      try {
        late();
        return true;
      } catch (IllegalStateException e) {
        return false;
      }
    }

    LogEvent.Context context(String correlationId, String flow, TracePointFields.Trail trail) {
      Late values = late();
      return new LogEvent.Context(values.serviceName(), values.serviceVersion(), values.environment(), correlationId,
          flow, values.payloadEnabled(), values.settings().apiLayer(), trail);
    }

    private Late late() {
      Late value = resolved;
      if (value != null) {
        return value;
      }
      synchronized (this) {
        if (resolved != null) {
          return resolved;
        }
        if (failure == null) {
          try {
            resolved = late.get();
            return resolved;
          } catch (Unread e) {
            // The element may be there at the next use: nothing is kept.
            throw said(e);
          } catch (IllegalStateException e) {
            failure = e;
          } catch (RuntimeException e) {
            // The class only: the message can quote a value.
            failure = new IllegalStateException(
                "tenavu-logger: the settings could not be read (" + e.getClass().getName() + ")", e);
          }
        }
        throw said(failure);
      }
    }

    /** One warning for each text, however many components ask. */
    private IllegalStateException said(IllegalStateException e) {
      String message = e.getMessage();
      if (said.add(message)) {
        warn("{}", message.startsWith("tenavu-logger") ? message : "tenavu-logger: " + message);
      }
      return e;
    }
  }

  /** The element is in the configuration and its values cannot be read, now. */
  static final class Unread extends IllegalStateException {

    private static final long serialVersionUID = 1L;

    Unread(String message) {
      super(message);
    }
  }

  private Shared() {
  }

  /**
   * The one load of this application: every processor and the registration share it, so what is
   * wrong with the settings is said once. Says at the first load where the settings come from.
   */
  static Loaded of(Function<String, Optional<String>> property, MuleContext context,
      ConfigurationComponentLocator locator) {
    return of(property, context, locator, Preparation::run);
  }

  /** {@code prepare} runs once for each application, after a load that did not fail (a hook for tests). */
  static synchronized Loaded of(Function<String, Optional<String>> property, MuleContext context,
      ConfigurationComponentLocator locator, Runnable prepare) {
    if (loadedOnce == null || loadedFor != context) {
      String element = elementName(locator.findAllLocations());
      Loaded loaded = load(property, context::getExecutionClassLoader,
          element == null ? null : elementValues(context, element));
      LOG.info("tenavu-logger: settings from {}", element == null ? "the properties: there is no tenavu-logger:config"
          : "the element " + element + " (tenavu-logger:config), and from the properties for the fields it leaves out");
      loadedOnce = loaded;
      loadedFor = context;
      prepare.run();
    }
    return loadedOnce;
  }

  /** As {@link #load(Function, Supplier, Supplier)}, for an application without the element. */
  static Loaded load(Function<String, Optional<String>> property, Supplier<ClassLoader> application) {
    return load(property, application, null);
  }

  /**
   * {@code application} gives the application's class loader, the only one that sees a company jar
   * (ADR 1). {@code element} is null when the application has no global element of the extension;
   * otherwise it gives the element's values, read at the first use.
   */
  static Loaded load(Function<String, Optional<String>> property, Supplier<ClassLoader> application,
      Supplier<Map<String, String>> element) {
    // The element may give the environment: then only the values the properties give are checked now.
    Loaded.Late now = element == null ? apply(checked(property, true)) : checked(property, false);
    DataPolicy policy;
    try {
      policy = Policies.of(application.get(), Policies.lookup(property));
    } catch (PolicyException e) {
      throw new IllegalStateException("tenavu-logger cannot load the data policy. " + e.getMessage(), e);
    }
    if (element == null) {
      return new Loaded(policy, now);
    }
    return new Loaded(policy, () -> apply(checked(overlay(property, element.get()), true)));
  }

  /** The final values; the side effects of having them are done here, once for each load. */
  private static Loaded.Late apply(Loaded.Late late) {
    // The map of starts keeps nothing for the summaries when they are off.
    STARTS.summaries(late.settings().summary());
    // After the properties are checked: a session that is on says so, once for the application.
    DEBUG.configure(late.settings().debug(), CATEGORIES.debug());
    return late;
  }

  private static Loaded.Late checked(Function<String, Optional<String>> property, boolean environmentRequired) {
    String environment = environmentRequired ? required(ENVIRONMENT, property)
        : property.apply(ENVIRONMENT).filter(text -> !text.isEmpty()).orElse(null);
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
    return new Loaded.Late(settings, serviceName, serviceVersion, environment, enabled.equals("true"));
  }

  /**
   * The properties with the element's values in front. Where both give a value and the values
   * differ the application is wrong, and the message names the field and the property, never the
   * values.
   */
  static Function<String, Optional<String>> overlay(Function<String, Optional<String>> property,
      Map<String, String> element) {
    for (Map.Entry<String, String> given : element.entrySet()) {
      Optional<String> other = property.apply(given.getKey()).filter(text -> !text.isEmpty());
      if (other.isPresent() && !other.get().equals(given.getValue())) {
        throw new IllegalStateException("tenavu-logger: " + TenavuLoggerConfig.field(given.getKey())
            + " of tenavu-logger:config and the property " + given.getKey() + " give different values");
      }
    }
    return name -> element.containsKey(name) ? Optional.of(element.get(name)) : property.apply(name);
  }

  /**
   * The name of the application's element of the extension, null when it has none; two or more
   * fail the deployment, since one of them would be ignored. The locator lists them at
   * deployment; their values are not there yet (see {@link #elementValues}).
   */
  static String elementName(Iterable<ComponentLocation> locations) {
    java.util.TreeSet<String> names = new java.util.TreeSet<>();
    for (ComponentLocation location : locations) {
      ComponentIdentifier id = location.getComponentIdentifier().getIdentifier();
      if (id.getNamespace().equals("tenavu-logger") && id.getName().equals("config")) {
        names.add(location.getLocation());
      }
    }
    if (names.size() > 1) {
      throw new IllegalStateException("tenavu-logger takes one tenavu-logger:config element, and the application has "
          + names.size() + ": " + String.join(", ", names));
    }
    return names.isEmpty() ? null : names.first();
  }

  /**
   * The values of the element, read when first needed: the runtime builds the configuration after
   * the extension's own objects, so at deployment the provider is not there yet. An element that
   * cannot be read is {@link Unread}, never an element with no value.
   */
  static Supplier<Map<String, String>> elementValues(MuleContext context, String name) {
    return () -> {
      String cause;
      try {
        var provider = context.getExtensionManager().getConfigurationProvider(name);
        if (provider.isPresent() && provider.get().get(null).getValue() instanceof TenavuLoggerConfig config) {
          return config.values();
        }
        cause = "the runtime gives no configuration for it";
      } catch (RuntimeException e) {
        cause = e.getClass().getName();
      }
      throw new Unread("tenavu-logger: the element " + name + " (tenavu-logger:config) cannot be read (" + cause
          + "); nothing is written until it can");
    };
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
