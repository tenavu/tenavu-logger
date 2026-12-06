/*
 * A fake org.mule.runtime.api.message.Error: what an error handler's #[error] holds.
 */
package com.tenavu.logger;

import java.util.List;

import org.mule.runtime.api.message.Error;
import org.mule.runtime.api.message.ErrorType;
import org.mule.runtime.api.message.Message;

final class Errors {

  private Errors() {
  }

  /** A cause with a short stack trace, so that the event stays under the size limit. */
  static Throwable cause() {
    IllegalStateException cause = new IllegalStateException("synthetic");
    cause.setStackTrace(new StackTraceElement[] {new StackTraceElement("com.acme.Flow", "run", "Flow.java", 7)});
    return cause;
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
