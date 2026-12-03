/*
 * Where the operations' own warnings go. Why: they are written once per operation element,
 * field and rule, and the event building is tested without a logger.
 */
package com.tenavu.logger;

/** Receives a warning. No argument may hold a value of the event. */
@FunctionalInterface
interface Warnings {

  /**
   * Reports that a rule changed or left out something.
   *
   * @param field the parameter or event field concerned
   * @param rule the rule, a fixed word: with the field it identifies a repeat
   * @param message the text to log; it never holds a value
   */
  void warn(String field, String rule, String message);
}
