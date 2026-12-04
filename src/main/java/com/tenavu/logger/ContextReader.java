/*
 * Reads the attributes of a Mule message by getter name. Why: the attribute classes of the HTTP,
 * VM and other connectors are not on this extension's class path, so their getters are called
 * by name, the Method cached per class. What can go wrong: a class without the getter gives no
 * value; a getter that throws gives no value and one warning that names the field and the
 * exception's class, never its message.
 */
package com.tenavu.logger;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import org.mule.runtime.api.util.MultiMap;

/** Calls public no-argument getters by name. */
final class ContextReader {

  /** Per class, per getter name; empty when the class has no such getter. */
  private final Map<Class<?>, Map<String, Optional<Method>>> methods = new ConcurrentHashMap<>();

  /** Whether the class of {@code target} has the public no-argument getter. */
  boolean has(Object target, String getter) {
    return target != null && method(target.getClass(), getter).isPresent();
  }

  /**
   * The getter's value, or null when there is no target, no such getter or the getter throws
   * (then warned, naming {@code field}).
   */
  Object read(Object target, String getter, String field, Warnings warnings) {
    if (target == null) {
      return null;
    }
    Optional<Method> method = method(target.getClass(), getter);
    if (method.isEmpty()) {
      return null;
    }
    try {
      return method.get().invoke(target);
    } catch (InvocationTargetException e) {
      failed(field, e.getCause() == null ? e : e.getCause(), warnings);
    } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
      failed(field, e, warnings);
    }
    return null;
  }

  /** The text the getter returns, or null when it returns anything else. */
  String text(Object target, String getter, String field, Warnings warnings) {
    return read(target, getter, field, warnings) instanceof String text && !text.isEmpty() ? text : null;
  }

  /** The values of a header, whatever the case of its name; empty when absent or not readable. */
  static List<String> header(Map<?, ?> headers, String name) {
    List<String> values = new ArrayList<>();
    try {
      for (Object key : headers.keySet()) {
        if (key instanceof String candidate && candidate.equalsIgnoreCase(name)) {
          if (headers instanceof MultiMap<?, ?> multi) {
            multi.getAll(key).forEach(value -> values.add(String.valueOf(value)));
          } else if (headers.get(key) != null) {
            values.add(String.valueOf(headers.get(key)));
          }
          break;
        }
      }
    } catch (RuntimeException e) {
      values.clear();
    }
    return values;
  }

  private Optional<Method> method(Class<?> type, String getter) {
    return methods.computeIfAbsent(type, key -> new ConcurrentHashMap<>())
        .computeIfAbsent(getter, name -> find(type, name));
  }

  private static Optional<Method> find(Class<?> type, String name) {
    try {
      Method method = type.getMethod(name);
      try {
        // A public method of a class that is not public (a lambda, a nested class) needs this.
        method.setAccessible(true);
      } catch (RuntimeException e) {
        // Calling it as it is may still work.
      }
      return Optional.of(method);
    } catch (NoSuchMethodException | RuntimeException | LinkageError e) {
      return Optional.empty();
    }
  }

  private static void failed(String field, Throwable error, Warnings warnings) {
    warnings.warn(field, "context",
        field + " is left out: it could not be read (" + error.getClass().getName() + ")");
  }
}
