/*
 * A fake org.mule.runtime.api.message.Error: what an error handler's #[error] holds.
 */
package com.tenavu.logger;

import java.util.List;
import java.util.Map;

import org.mule.runtime.api.message.Error;
import org.mule.runtime.api.message.ErrorType;
import org.mule.runtime.api.message.Message;
import org.mule.runtime.api.metadata.DataType;
import org.mule.runtime.api.metadata.TypedValue;

final class Errors {

  private Errors() {
  }

  /** A cause with a short stack trace, so that the event stays under the size limit. */
  static Throwable cause() {
    IllegalStateException cause = new IllegalStateException("synthetic");
    cause.setStackTrace(new StackTraceElement[] {new StackTraceElement("com.acme.Flow", "run", "Flow.java", 7)});
    return cause;
  }

  /** The runtime's own error class, which also holds what a retry gave up on. */
  public interface Suppressing extends Error {
    List<Error> getSuppressedErrors();
  }

  static Error suppressing(Error error, List<Error> suppressed) {
    return new Suppressing() {
      private static final long serialVersionUID = 1L;

      @Override
      public String getDescription() {
        return error.getDescription();
      }

      @Override
      public String getDetailedDescription() {
        return error.getDetailedDescription();
      }

      @Override
      public ErrorType getErrorType() {
        return error.getErrorType();
      }

      @Override
      public Throwable getCause() {
        return error.getCause();
      }

      @Override
      public Message getErrorMessage() {
        return null;
      }

      @Override
      public List<Error> getChildErrors() {
        return error.getChildErrors();
      }

      @Override
      public List<Error> getSuppressedErrors() {
        if (suppressed == null) {
          throw new IllegalStateException("unreadable");
        }
        return suppressed;
      }
    };
  }

  /** The response attributes of an HTTP error. */
  public static final class Response {
    public int getStatusCode() {
      return 500;
    }
  }

  /** The error with the response it received, as a failed http:request carries it. */
  static Error answered(Error error, Object body, String mediaType) {
    String[] type = mediaType.split("/");
    DataType data = Fakes.proxy(DataType.class,
        Map.of("getMediaType", org.mule.runtime.api.metadata.MediaType.create(type[0], type[1])));
    Message message = Fakes.proxy(Message.class, Map.of("getPayload", new TypedValue<>(body, data),
        "getAttributes", TypedValue.of(new Response())));
    return Fakes.proxy(Error.class, Map.of("getErrorType", error.getErrorType(), "getDescription",
        error.getDescription(), "getErrorMessage", message, "getChildErrors", error.getChildErrors()));
  }

  static Error of(String namespace, String identifier, String description, String failingComponent,
      Throwable cause) {
    return of(namespace, identifier, description, failingComponent, cause, List.of());
  }

  /** An error with child errors, as a scatter-gather or a parallel foreach raises it. */
  static Error of(String namespace, String identifier, String description, String failingComponent,
      Throwable cause, List<Error> children) {
    ErrorType type = namespace == null ? null : new ErrorType() {
      private static final long serialVersionUID = 1L;

      @Override
      public String getIdentifier() {
        return identifier;
      }

      @Override
      public String getNamespace() {
        return namespace;
      }

      @Override
      public ErrorType getParentErrorType() {
        return null;
      }
    };
    return new Error() {
      private static final long serialVersionUID = 1L;

      @Override
      public String getDescription() {
        return description;
      }

      @Override
      public String getDetailedDescription() {
        return description;
      }

      @Override
      public String getFailingComponent() {
        return failingComponent;
      }

      @Override
      public ErrorType getErrorType() {
        return type;
      }

      @Override
      public Throwable getCause() {
        return cause;
      }

      @Override
      public Message getErrorMessage() {
        return null;
      }

      @Override
      public List<Error> getChildErrors() {
        return children;
      }
    };
  }
}
