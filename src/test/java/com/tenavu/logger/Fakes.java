/*
 * Stand-ins for the runtime's interfaces the scope reads (the extension model, component
 * locations, a failed response's message, a call's result), built without a runtime.
 */
package com.tenavu.logger;

import java.lang.reflect.Proxy;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.OptionalLong;
import java.util.Set;

import org.mule.runtime.api.component.ComponentIdentifier;
import org.mule.runtime.api.component.TypedComponentIdentifier;
import org.mule.runtime.api.component.location.ComponentLocation;
import org.mule.runtime.api.exception.ErrorMessageAwareException;
import org.mule.runtime.api.message.Message;
import org.mule.runtime.api.metadata.DataType;
import org.mule.runtime.api.metadata.MediaType;
import org.mule.runtime.api.metadata.TypedValue;
import org.mule.runtime.extension.api.runtime.operation.Result;

final class Fakes {

  private Fakes() {
  }

  /**
   * An object of the interface that answers each method by name from {@code answers} (a
   * RuntimeException answer is thrown) and anything else with an empty value.
   */
  @SuppressWarnings("unchecked")
  static <T> T proxy(Class<T> type, Map<String, Object> answers) {
    return (T) Proxy.newProxyInstance(Fakes.class.getClassLoader(), new Class<?>[] {type},
        (self, method, arguments) -> {
          String name = method.getName();
          if (answers.containsKey(name)) {
            Object answer = answers.get(name);
            if (answer instanceof RuntimeException failure) {
              throw failure;
            }
            return answer;
          }
          return switch (name) {
            case "equals" -> self == arguments[0];
            case "hashCode" -> System.identityHashCode(self);
            case "toString" -> type.getSimpleName();
            default -> empty(method.getReturnType());
          };
        });
  }

  private static Object empty(Class<?> type) {
    if (type == Optional.class) {
      return Optional.empty();
    }
    if (type == OptionalInt.class) {
      return OptionalInt.empty();
    }
    if (type == OptionalLong.class) {
      return OptionalLong.empty();
    }
    if (type == Set.class) {
      return Set.of();
    }
    if (List.class.isAssignableFrom(type) || type == Collection.class) {
      return List.of();
    }
    if (type == boolean.class) {
      return false;
    }
    if (type == int.class || type == long.class || type == short.class || type == byte.class) {
      return 0;
    }
    return null;
  }

  /** An operation of {@code namespace:name} at {@code path}. */
  static ComponentLocation operation(String path, String namespace, String name) {
    ComponentIdentifier identifier = proxy(ComponentIdentifier.class, Map.of("getNamespace", namespace, "getName", name));
    TypedComponentIdentifier typed = proxy(TypedComponentIdentifier.class, Map.of("getIdentifier", identifier,
        "getType", TypedComponentIdentifier.ComponentType.OPERATION));
    return proxy(ComponentLocation.class, Map.of("getLocation", path, "getComponentIdentifier", typed,
        "getFileName", Optional.of("orders.xml"), "getLineInFile", Optional.of(12)));
  }

  /** The identifier {@code namespace:name} of a component. */
  static TypedComponentIdentifier identifier(String namespace, String name) {
    ComponentIdentifier identifier = proxy(ComponentIdentifier.class, Map.of("getNamespace", namespace, "getName", name));
    return proxy(TypedComponentIdentifier.class, Map.of("getIdentifier", identifier,
        "getType", TypedComponentIdentifier.ComponentType.OPERATION));
  }

  /** The location of the source of a flow, as an event's context gives it. */
  static ComponentLocation source(String flow, String namespace, String name) {
    return proxy(ComponentLocation.class, Map.of("getLocation", flow + "/source",
        "getComponentIdentifier", identifier(namespace, name)));
  }

  /** A message holding that payload and those attributes. */
  static Message message(Object payload, Object attributes) {
    return proxy(Message.class, Map.of("getPayload", TypedValue.of(payload), "getAttributes",
        TypedValue.of(attributes)));
  }

  /** A failed response whose message carries {@code attributes}, as an HTTP error does. */
  static final class FailedResponse extends RuntimeException implements ErrorMessageAwareException {
    private static final long serialVersionUID = 1L;
    private final transient Object attributes;

    FailedResponse(String message, Object attributes) {
      super(message);
      this.attributes = attributes;
    }

    @Override
    public Message getErrorMessage() {
      return new Message() {
        private static final long serialVersionUID = 1L;

        @Override
        public <T> TypedValue<T> getPayload() {
          return null;
        }

        @Override
        @SuppressWarnings("unchecked")
        public <T> TypedValue<T> getAttributes() {
          return new TypedValue<>((T) attributes, proxy(DataType.class, Map.of()));
        }
      };
    }
  }

  /** A call's result with that output and attributes. */
  static Result<Object, Object> result(Object output, Object attributes) {
    return new Result<>() {
      @Override
      public Object getOutput() {
        return output;
      }

      @Override
      public Optional<Object> getAttributes() {
        return Optional.ofNullable(attributes);
      }

      @Override
      public Optional<MediaType> getMediaType() {
        return Optional.empty();
      }

      @Override
      public OptionalLong getByteLength() {
        return OptionalLong.empty();
      }
    };
  }

  /** A ClassInformationAnnotation whose class name cannot be read. */
  public static final class Unreadable {
    public static final class ClassInformationAnnotation {
      public String getClassname() {
        throw new IllegalStateException("internal API changed");
      }
    }
  }

  /** The runtime's ClassInformationAnnotation, matched by its simple name. */
  public static final class ClassInformationAnnotation {
    private final String classname;

    ClassInformationAnnotation(String classname) {
      this.classname = classname;
    }

    public String getClassname() {
      return classname;
    }
  }
}
