/*
 * tenavu.flow.name for a component of an error handler declared outside any flow (contract section
 * 1): its root container is the handler's name, so the name is that of the flow or sub-flow of the
 * error's failing component, or none. Measured on CE 4.9.0 (design.md of take-the-error-problem).
 * The log-request scope has no error parameter, so the processor interceptor hands it the error of
 * its event (ADR 11). What can go wrong: on a runtime that does not intercept the scope its events
 * in such a handler have no flow name; nothing is thrown.
 */
package com.tenavu.logger;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import java.util.function.Supplier;

import org.mule.runtime.api.component.TypedComponentIdentifier;
import org.mule.runtime.api.component.TypedComponentIdentifier.ComponentType;
import org.mule.runtime.api.component.location.ComponentLocation;
import org.mule.runtime.api.component.location.ConfigurationComponentLocator;
import org.mule.runtime.api.component.location.LocationPart;
import org.mule.runtime.api.component.location.Location;
import org.mule.runtime.api.message.Error;

/** The flow name of an event. */
final class HandlerFlow {

  /** The errors of the log-request scopes running in a global handler, by event id. */
  private static final Map<String, Object> HANDED = new ConcurrentHashMap<>();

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

  /**
   * Runs a scope with the error of its event held under the event's id, for {@link #handed}; released
   * however it ends. The SDK gives a scope no event, and the interceptor has it.
   */
  static <T> CompletableFuture<T> handing(String eventId, Object error, Supplier<CompletableFuture<T>> proceed) {
    if (error == null) {
      return proceed.get();
    }
    HANDED.put(eventId, error);
    CompletableFuture<T> running = null;
    try {
      running = proceed.get();
    } finally {
      if (running == null) {
        HANDED.remove(eventId);
      }
    }
    return Completions.after(running, (result, thrown) -> HANDED.remove(eventId));
  }

  /** The error held for the scope running under this event id; null, with a warning, when none is. */
  static Object handed(String eventId, Warnings warnings) {
    Object error = HANDED.get(eventId);
    if (error == null) {
      warnings.warn("flowName", "scope", "tenavu.flow.name is left out: the scope's error was not handed to it");
    }
    return error;
  }
}
