/*
 * A logger that drops every message. Why: the benchmark measures what the connector does for an
 * event (read the context, mask, write the JSON line) and not what an appender does with the
 * line, which depends on the application's log4j2.xml.
 */
package com.tenavu.logger;

import org.slf4j.Marker;
import org.slf4j.event.Level;
import org.slf4j.helpers.LegacyAbstractLogger;

final class DiscardingLogger extends LegacyAbstractLogger {

  private static final long serialVersionUID = 1L;

  private final boolean debug;
  /** The length of the last message, so that the call cannot be optimised away. */
  long sink;

  DiscardingLogger(boolean debug) {
    this.debug = debug;
  }

  @Override
  protected String getFullyQualifiedCallerName() {
    return null;
  }

  @Override
  protected void handleNormalizedLoggingCall(Level level, Marker marker, String message, Object[] args,
      Throwable throwable) {
    sink += args == null || args.length == 0 ? message.length() : String.valueOf(args[0]).length();
  }

  @Override
  public boolean isTraceEnabled() {
    return debug;
  }

  @Override
  public boolean isDebugEnabled() {
    return debug;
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
