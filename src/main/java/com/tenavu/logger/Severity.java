/*
 * The levels of the contract. Why: one place holds the severity pair of the event and the
 * SLF4J level the line is written at, so the two cannot disagree.
 */
package com.tenavu.logger;

import org.slf4j.Logger;

/** The severity of an event (contract section 1; there is no FATAL). */
enum Severity {
  TRACE(1), DEBUG(5), INFO(9), WARN(13), ERROR(17);

  private final int number;

  Severity(int number) {
    this.number = number;
  }

  int number() {
    return number;
  }

  /** Whether the contract lets a payload or a stack trace be written at this level. */
  boolean isDiagnostic() {
    return this == TRACE || this == DEBUG;
  }

  /**
   * Reads the {@code level} parameter: absent or empty is {@code INFO}; any other unknown value
   * is {@code INFO} with a warning, which never repeats the value.
   */
  static Severity of(String level, Warnings warnings) {
    if (level == null || level.isEmpty()) {
      return INFO;
    }
    for (Severity severity : values()) {
      if (severity.name().equals(level)) {
        return severity;
      }
    }
    warnings.warn("level", "value", "level is not TRACE, DEBUG, INFO, WARN or ERROR: INFO is used");
    return INFO;
  }

  boolean isEnabled(Logger logger) {
    return switch (this) {
      case TRACE -> logger.isTraceEnabled();
      case DEBUG -> logger.isDebugEnabled();
      case INFO -> logger.isInfoEnabled();
      case WARN -> logger.isWarnEnabled();
      case ERROR -> logger.isErrorEnabled();
    };
  }

  /** Writes the line as the whole message: it goes as an argument, so braces in it stay. */
  void write(Logger logger, String line) {
    switch (this) {
      case TRACE -> logger.trace("{}", line);
      case DEBUG -> logger.debug("{}", line);
      case INFO -> logger.info("{}", line);
      case WARN -> logger.warn("{}", line);
      case ERROR -> logger.error("{}", line);
    }
  }
}
