/*
 * The two nested values of a log event. Why: their names are the roots of masked paths and
 * of the path rules in a policy.
 */
package com.tenavu.logger.internal.policy;

/** Which nested value of a log event is being masked. */
public enum Section {
  CONTENT("content"),
  PAYLOAD("payload");

  private final String path;

  Section(String path) {
    this.path = path;
  }

  /** The root of the paths under this section. */
  String path() {
    return path;
  }
}
