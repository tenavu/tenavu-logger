/*
 * tenavu.flow.name for a component of an error handler declared outside any flow (contract section
 * 1): its root container is the handler's name, so the name is that of the flow or sub-flow of the
 * error's failing component, or none. Measured on CE 4.9.0 (design.md of take-the-error-problem).
 * The log-request scope has no error parameter, so its error is read from the event the runtime's
 * chain executor holds: internal API. What can go wrong: on a runtime without that field the
 * events of the scope in such a handler have no flow name; nothing is thrown.
 */
package com.tenavu.logger;

import java.lang.reflect.Field;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import java.util.function.Supplier;

import org.mule.runtime.api.component.TypedComponentIdentifier;
import org.mule.runtime.api.component.TypedComponentIdentifier.ComponentType;
import org.mule.runtime.api.component.location.ComponentLocation;
import org.mule.runtime.api.component.location.ConfigurationComponentLocator;
import org.mule.runtime.api.component.location.LocationPart;
import org.mule.runtime.api.component.location.Location;
import org.mule.runtime.api.event.Event;
import org.mule.runtime.api.message.Error;

/** The flow name of an event. */
final class HandlerFlow {

  /** The field of the runtime's chain executors that holds the event the scope received. */
  private static final String EVENT_FIELD = "originalEvent";

  private HandlerFlow() {
  }

  /** Whether the component belongs to a global error-handler or on-error. */
  static boolean inHandler(ComponentLocation location) {
    List<LocationPart> parts = location.getParts();
    if (parts == null || parts.isEmpty()) {
      return false;
    }
    ComponentType type = parts.get(0).getPartIdentifier().map(TypedComponentIdentifier::getType).orElse(null);
    return type == ComponentType.ERROR_HANDLER || type == ComponentType.ON_ERROR;
  }

  /**
   * The name for the events of the component at {@code location}: its flow or sub-flow, and in a
   * global handler that of the failing component of {@code error}, read only then; null when
   * unknown. {@code isFlow} says whether a global name is a flow or a sub-flow, so that an error
   * raised inside a handler never gives the handler's name.
   */
  static String name(ComponentLocation location, Supplier<?> error, Predicate<String> isFlow) {
    if (!inHandler(location)) {
      return location.getRootContainerName();
    }
    try {
      if (!(error.get() instanceof Error failed) || failed.getFailingComponent() == null) {
        return null;
      }
      String path = failed.getFailingComponent();
      int at = path.indexOf(" @ ");
      path = (at < 0 ? path : path.substring(0, at)).trim();
      int slash = path.indexOf('/');
      String first = slash < 0 ? path : path.substring(0, slash);
      return !first.isEmpty() && isFlow.test(first) ? first : null;
    } catch (RuntimeException | LinkageError e) {
      return null;
    }
  }

  /** Whether a global name is a flow or a sub-flow of the configuration, each looked up once. */
  static Predicate<String> flows(Supplier<ConfigurationComponentLocator> locator) {
    Map<String, Boolean> found = new ConcurrentHashMap<>();
    return name -> found.computeIfAbsent(name, key -> {
      try {
        return locator.get().find(Location.builder().globalName(key).build())
            .map(component -> component.getIdentifier().getName())
            .map(element -> element.equals("flow") || element.equals("sub-flow"))
            .orElse(false);
      } catch (RuntimeException e) {
        return false;
      }
    });
  }

  /** The error of the event a scope received, from its chain; null when it cannot be read. */
  static Object errorOf(Object chain, Warnings warnings) {
    try {
      for (Class<?> type = chain.getClass(); type != null; type = type.getSuperclass()) {
        for (Field field : type.getDeclaredFields()) {
          if (field.getName().equals(EVENT_FIELD)) {
            field.setAccessible(true);
            return field.get(chain) instanceof Event event ? event.getError().orElse(null) : null;
          }
        }
      }
      warnings.warn("flowName", "chain",
          "tenavu.flow.name is left out: this runtime does not give the scope's error");
    } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
      warnings.warn("flowName", "chain",
          "tenavu.flow.name is left out: the scope's error could not be read (" + e.getClass().getName() + ")");
    }
    return null;
  }
}
