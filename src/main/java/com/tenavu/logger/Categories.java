/*
 * The logger an event is written to (contract section 1, "Categories"): a child of
 * tenavu.logger, so that an application sets a level for one kind of event. Why a class of its
 * own: one place holds the suffix of each trace point and the rule of the application's own
 * category, and both are tested without a runtime. What can go wrong: nothing is thrown; a
 * category outside the rule is warned about, never repeated, and the derived one is used.
 */
package com.tenavu.logger;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.regex.Pattern;

import org.slf4j.Logger;

/** The loggers of the events, each looked up once. */
final class Categories {

  static final String ROOT = "tenavu.logger";

  /** The contract's limit of an application's logger category. */
  static final int MAX_LENGTH = 64;

  private static final Pattern WORDS = Pattern.compile("[a-z0-9_-]+(\\.[a-z0-9_-]+)*");

  private final Function<String, Logger> factory;
  /** Every name comes from the configuration, never from an event, so the map is bounded by it. */
  private final Map<String, Logger> loggers = new ConcurrentHashMap<>();

  Categories(Function<String, Logger> factory) {
    this.factory = factory;
  }

  /**
   * The logger of an event of log or log-to-target. A trace point the event does not keep (an
   * unknown one, or one only the scope writes) counts as none.
   */
  Logger operation(String tracePoint, String loggerCategory, Warnings warnings) {
    String own = own(loggerCategory, warnings);
    if (own != null) {
      return logger(own);
    }
    if (tracePoint == null || !TracePoints.ALL.contains(tracePoint) || TracePoints.isCall(tracePoint)) {
      return logger(null);
    }
    // server.start and server.end share "server", consumer.* "consumer"; the others are a word.
    int dot = tracePoint.indexOf('.');
    return logger(dot < 0 ? tracePoint : tracePoint.substring(0, dot));
  }

  /** The logger of the events of one execution of the scope: both calls events, or producer.send. */
  Logger call(boolean publish, String connector, String loggerCategory, Warnings warnings) {
    String own = own(loggerCategory, warnings);
    if (own != null) {
      return logger(own);
    }
    String kind = publish ? "producer" : "client";
    return logger(connector == null ? kind : kind + "." + connector);
  }

  /** The logger of the extra line of a debug session, whatever the category of its original. */
  Logger debug() {
    return logger(DebugSession.CATEGORY);
  }

  private Logger logger(String suffix) {
    return loggers.computeIfAbsent(suffix == null ? ROOT : ROOT + "." + suffix, factory);
  }

  /** The application's category when it follows the rule; null when there is none to use. */
  private static String own(String loggerCategory, Warnings warnings) {
    if (loggerCategory == null) {
      return null;
    }
    String reserved = DebugSession.CATEGORY;
    if (loggerCategory.equals(reserved) || loggerCategory.startsWith(reserved + ".")) {
      warnings.warn("loggerCategory", "reserved", "loggerCategory is ignored: debug and debug.* are reserved for the "
          + "debug session");
      return null;
    }
    if (loggerCategory.length() <= MAX_LENGTH && WORDS.matcher(loggerCategory).matches()) {
      return loggerCategory;
    }
    warnings.warn("loggerCategory", "value", "loggerCategory is ignored: it is not words of a-z, 0-9, _ and -"
        + " joined by dots, at most " + MAX_LENGTH + " characters");
    return null;
  }
}
