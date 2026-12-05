/*
 * Sets the level of a logger from an MUnit suite, through log4j's Configurator, read by name.
 * Why: log4j2-test.xml keeps tenavu.logger at INFO for every suite, and the suites that check
 * what DEBUG may never write, or the level of one category, need others for one test.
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

  /**
   * Reads the log configuration file again. Setting a level back is not enough for a child logger:
   * it would keep a level of its own, and a later change of tenavu.logger would not reach it.
   */
  public static String restore() {
    try {
      ClassLoader loader = Thread.currentThread().getContextClassLoader();
      Object context = Class.forName("org.apache.logging.log4j.LogManager", true, loader)
          .getMethod("getContext", boolean.class).invoke(null, false);
      Class.forName("org.apache.logging.log4j.core.LoggerContext", true, loader)
          .getMethod("reconfigure").invoke(context);
      return "restored";
    } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
      return "not restored: " + e;
    }
  }
}
