/*
 * Sets the level of the logger tenavu.logger from an MUnit suite, through log4j's Configurator,
 * read by name. Why: log4j2-test.xml keeps it at INFO for every suite, and the suites that check
 * what DEBUG may never write need events at DEBUG.
 */
package com.tenavu.logger;

import java.lang.reflect.Method;

public final class Levels {

  private Levels() {
  }

  /** Sets {@code logger} to {@code level}; the answer says whether log4j took it. */
  public static String set(String logger, String level) {
    try {
      ClassLoader loader = Thread.currentThread().getContextClassLoader();
      Class<?> levels = Class.forName("org.apache.logging.log4j.Level", true, loader);
      Object value = levels.getMethod("toLevel", String.class).invoke(null, level);
      Class<?> configurator = Class.forName("org.apache.logging.log4j.core.config.Configurator", true, loader);
      Method setLevel = configurator.getMethod("setLevel", String.class, levels);
      setLevel.invoke(null, logger, value);
      return "set";
    } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
      return "not set: " + e;
    }
  }
}
