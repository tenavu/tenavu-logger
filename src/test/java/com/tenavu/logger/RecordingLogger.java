/*
 * A logger that records what an appender would see: the message and the thread context at the
 * moment of the call. It can also fail, as an appender may.
 */
package com.tenavu.logger;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.slf4j.Marker;
import org.slf4j.event.Level;
import org.slf4j.helpers.LegacyAbstractLogger;
import org.slf4j.helpers.MessageFormatter;
import org.slf4j.MDC;

final class RecordingLogger extends LegacyAbstractLogger {

  private static final long serialVersionUID = 1L;

  final List<String> messages = new ArrayList<>();
  final List<Map<String, String>> contexts = new ArrayList<>();
  /** The level of each message, in step with {@link #messages}. */
  final List<Level> levels = new ArrayList<>();
  boolean failing;
  boolean debug;
  /** Whether INFO is enabled: false stands for a logger at WARN. */
  boolean info = true;

  RecordingLogger(boolean debug) {
    this.debug = debug;
  }

  @Override
  protected String getFullyQualifiedCallerName() {
    return null;
  }

  @Override
  protected void handleNormalizedLoggingCall(Level level, Marker marker, String message, Object[] args,
      Throwable throwable) {
    levels.add(level);
    messages.add(MessageFormatter.basicArrayFormat(message, args));
    contexts.add(MDC.getCopyOfContextMap());
    if (failing) {
      throw new IllegalStateException("synthetic appender failure");
    }
  }

  @Override
  public boolean isTraceEnabled() {
    return true;
  }

  @Override
  public boolean isDebugEnabled() {
    return debug;
  }

  @Override
  public boolean isInfoEnabled() {
    return info;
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
