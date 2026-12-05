/*
 * The entry point of the data policy: load it once, then mask.
 *
 * Why: the log operation and the scope must mask one way, from one loaded policy.
 * How to use:
 *   DataPolicy policy = DataPolicy.load(applicationClassLoader, name -> properties.resolve(name));
 *   Masked content = policy.mask(Section.CONTENT, value);
 * What can go wrong: load throws PolicyException (the deployment must fail). Masking never
 * throws: what it cannot mask becomes "[REDACTED]".
 */
package com.tenavu.logger.policy;

import java.io.IOException;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;

/**
 * A loaded, immutable data policy (contract section 2). Safe for concurrent calls; masking runs
 * in the calling thread and never changes the objects it is given. Masking is not idempotent:
 * do not feed an output through it again.
 */
public final class DataPolicy {

  private final Rules rules;
  private final TextMasker text;

  private DataPolicy(Rules rules) {
    this.rules = rules;
    this.text = new TextMasker(rules);
  }

  /**
   * Loads the layers.
   *
   * @param classpath where {@code tenavu/policy.yaml}, company policies and company packs are
   * @param properties the environment properties, by name
   * @throws PolicyException when a policy, pack or property cannot be loaded
   */
  public static DataPolicy load(ClassLoader classpath, Function<String, Optional<String>> properties) {
    Objects.requireNonNull(classpath, "classpath");
    Objects.requireNonNull(properties, "properties");
    return new DataPolicy(new PolicyLoader(classpath, properties).load());
  }

  /**
   * The floor and the neutral detectors with no layer of an application: no policy file, pack or
   * property is read.
   */
  public static DataPolicy core() {
    return load(new ClassLoader(null) {
    }, name -> Optional.empty());
  }

  /** Whether the contract's floor names this field (section 2, "Floor"), compared normalised. */
  public static boolean isFloorName(String name) {
    return Names.isFloor(name);
  }

  /** Masks a value made of maps, lists, strings, numbers, booleans and nulls. */
  public Masked mask(Section section, Object value) {
    return new Masking(rules, text).section(section, value);
  }

  /** Masks JSON text by its structure; text that is not one JSON value is redacted whole. */
  public Masked maskJson(Section section, String json) {
    Masking masking = new Masking(rules, text);
    Object value;
    try {
      value = JsonInput.read(json);
    } catch (IOException | RuntimeException | StackOverflowError error) {
      return masking.unreadable(section, error);
    }
    return masking.section(section, value);
  }

  /**
   * Masks the top-level values of an event (everything but {@code content} and {@code payload}),
   * by key. Envelope fields pass; {@code user.id} is always redacted. The value is a map, or
   * {@code "[REDACTED]"} when the given map cannot be read.
   */
  public Masked maskAttributes(Map<String, ?> attributes) {
    return new Masking(rules, text).attributes(attributes);
  }
}
