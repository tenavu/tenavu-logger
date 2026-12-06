/*
 * The settings of one merged policy. Why: loading produces them once and every masking call
 * only reads them, which is what makes one policy safe for concurrent calls.
 */
package com.tenavu.logger.internal.policy;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** What the layers add up to (contract section 2, "How layers combine"). */
record Rules(
    boolean strict,
    Action pciAction,
    Action personalAction,
    Set<String> neutralDetectorsOn,
    List<Detector> packDetectors,
    List<PathRule> pathRules,
    Map<String, FieldRule> fieldRules,
    Map<String, FieldRule> packNameRules,
    Set<String> allowedNames,
    List<PathPattern> allowedPaths,
    byte[] hashKey) {

  enum DataClass {
    SECRET, PCI, PERSONAL;

    static DataClass of(String text) {
      return valueOf(text.toUpperCase(Locale.ROOT));
    }
  }

  enum Action {
    REMOVE, REDACT, LAST4, HASH;

    static Action of(String text) {
      return valueOf(text.toUpperCase(Locale.ROOT));
    }
  }

  /** A rule of {@code fields} or of a pack's {@code names}; {@code action} may be null. */
  record FieldRule(DataClass dataClass, Action action) {
  }

  record PathRule(PathPattern path, FieldRule rule) {
  }

  /** The action of a class, when a rule or detector does not choose its own. */
  Action actionOf(DataClass dataClass) {
    return switch (dataClass) {
      case SECRET -> Action.REMOVE;
      case PCI -> pciAction;
      case PERSONAL -> personalAction;
    };
  }
}
