/*
 * A warning that never throws. Why: the engine warns from the catch blocks that keep a failed
 * masking from reaching a flow, and a logging system that fails must not undo that.
 */
package com.tenavu.logger.internal.policy;

import org.slf4j.Logger;

final class Warn {

  private Warn() {
  }

  static void safely(Logger log, String format, Object... arguments) {
    try {
      log.warn(format, arguments);
    } catch (RuntimeException | StackOverflowError | LinkageError e) {
      // Nowhere to say so.
    }
  }
}
