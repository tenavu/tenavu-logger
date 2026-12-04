/*
 * Writes a finished event to the logger in the chosen rendering. Why: one place holds the MDC
 * rule of the text rendering: the fields are set while the line is written and the thread
 * context is restored to what it was, even when the appender throws. What can go wrong: a
 * logging failure is warned about and never reaches the flow.
 */
package com.tenavu.logger;

import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.MDC;

/** The last step of an event. */
final class EventWriter {

  private EventWriter() {
  }

  static void write(Logger logger, Severity severity, LogEvent.Built event, Settings.Format format,
      Warnings warnings) {
    Map<String, String> previous = null;
    boolean set = false;
    try {
      if (format == Settings.Format.JSON) {
        severity.write(logger, event.json());
        return;
      }
      String line = TextRenderer.render(event.fields(), logger.isDebugEnabled());
      previous = MDC.getCopyOfContextMap();
      set = true;
      TextRenderer.fields(event.fields()).forEach(MDC::put);
      severity.write(logger, line);
    } catch (RuntimeException | StackOverflowError | LinkageError e) {
      warnings.warn("event", "write", "an event could not be written (" + e.getClass().getName() + ")");
    } finally {
      if (set) {
        if (previous == null) {
          MDC.clear();
        } else {
          MDC.setContextMap(previous);
        }
      }
    }
  }
}
