/*
 * The one loaded data policy of each application. Why: the runtime initialises every operation
 * element, and loading per element would repeat the policy's own one-time warnings. What can
 * go wrong: DataPolicy.load throws PolicyException, and then nothing is cached.
 */
package com.tenavu.logger;

import com.tenavu.logger.internal.policy.DataPolicy;

import java.net.URL;
import java.util.Map;
import java.util.Optional;
import java.util.WeakHashMap;
import java.util.function.Function;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** The cache, keyed by the application's class loader. */
final class Policies {

  static final String HASH_KEY = "tenavu.policy.hash_key";

  private static final Logger LOG = LoggerFactory.getLogger("com.tenavu.logger");

  /** Weak keys, and no value refers to its key, so an undeployed application is collected. */
  private static final Map<ClassLoader, DataPolicy> LOADED = new WeakHashMap<>();

  private Policies() {
  }

  /**
   * The properties as the engine reads them. The hash key is a secure property and, when that
   * is absent, the plain property of the name: how a platform's protected property arrives.
   */
  static Function<String, Optional<String>> lookup(Function<String, Optional<String>> properties) {
    return name -> {
      if (!HASH_KEY.equals(name)) {
        return properties.apply(name);
      }
      return properties.apply("secure::" + name)
          .filter(key -> !key.isEmpty())
          .or(() -> properties.apply(name));
    };
  }

  /** Loads the application's policy the first time; later calls return the same one. */
  static synchronized DataPolicy of(ClassLoader application, Function<String, Optional<String>> properties) {
    DataPolicy policy = LOADED.get(application);
    if (policy == null) {
      policy = DataPolicy.load(application, properties);
      // Said once, so that a silent fall back to the defaults can be seen.
      URL file = application.getResource("tenavu/policy.yaml");
      if (file == null) {
        LOG.info("No tenavu/policy.yaml found: the data policy defaults of the tenavu contract apply");
      } else {
        LOG.info("Data policy loaded from {}", file);
      }
      LOADED.put(application, policy);
    }
    return policy;
  }
}
