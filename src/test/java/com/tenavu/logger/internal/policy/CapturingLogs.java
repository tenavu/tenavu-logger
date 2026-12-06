/*
 * A test-only SLF4J provider that keeps the messages. Why: scenarios check what the engine
 * logs, and this needs no logging dependency beyond slf4j-api.
 */
package com.tenavu.logger.internal.policy;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.slf4j.ILoggerFactory;
import org.slf4j.IMarkerFactory;
import org.slf4j.Marker;
import org.slf4j.event.Level;
import org.slf4j.helpers.BasicMarkerFactory;
import org.slf4j.helpers.LegacyAbstractLogger;
import org.slf4j.helpers.MessageFormatter;
import org.slf4j.helpers.BasicMDCAdapter;
import org.slf4j.spi.MDCAdapter;
import org.slf4j.spi.SLF4JServiceProvider;

public final class CapturingLogs implements SLF4JServiceProvider {

  static final List<String> MESSAGES = new CopyOnWriteArrayList<>();

  private static volatile boolean failing;

  /** While true every logging call throws, as a broken appender or logger would. */
  public static void failing(boolean value) {
    failing = value;
  }

  /** What was logged, for the tests outside this package. */
  public static List<String> messages() {
    return MESSAGES;
  }

  private static final class Capture extends LegacyAbstractLogger {

    private static final long serialVersionUID = 1L;

    @Override
    protected String getFullyQualifiedCallerName() {
      return null;
    }

    @Override
    protected void handleNormalizedLoggingCall(Level level, Marker marker, String message, Object[] args,
        Throwable throwable) {
      if (failing) {
        throw new IllegalStateException("the logging system fails");
      }
      MESSAGES.add(level + " " + MessageFormatter.basicArrayFormat(message, args)
          + (throwable == null ? "" : " " + throwable));
    }

    @Override
    public boolean isTraceEnabled() {
      return true;
    }

    @Override
    public boolean isDebugEnabled() {
      return true;
    }

    @Override
    public boolean isInfoEnabled() {
      return true;
    }

    @Override
    public boolean isWarnEnabled() {
      return true;
    }

    @Override
    public boolean isErrorEnabled() {
      return true;
    }
  }

  @Override
  public ILoggerFactory getLoggerFactory() {
    Capture logger = new Capture();
    return name -> logger;
  }

  @Override
  public IMarkerFactory getMarkerFactory() {
    return new BasicMarkerFactory();
  }

  @Override
  public MDCAdapter getMDCAdapter() {
    return new BasicMDCAdapter();
  }

  @Override
  public String getRequestedApiVersion() {
    return "2.0.99";
  }

  @Override
  public void initialize() {
    // Nothing to set up.
  }
}
