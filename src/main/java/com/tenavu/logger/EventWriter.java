/*
 * Writes a finished event to the logger as one line of JSON (contract section 1, "One line of
 * JSON"). Why: one place holds the rule that the extension never touches the log4j2 thread
 * context, which a platform may append to every line. What can go wrong: a logging failure is
 * warned about and never reaches the flow.
 */
package com.tenavu.logger;

import org.slf4j.Logger;

/** The last step of an event. */
final class EventWriter {

  private EventWriter() {
  }

  static void write(Logger logger, Severity severity, LogEvent.Built event, Warnings warnings) {
    try {
      severity.write(logger, event.json());
    } catch (RuntimeException | StackOverflowError | LinkageError e) {
      warnings.warn("event", "write", "an event could not be written (" + e.getClass().getName() + ")");
    }
  }
}
