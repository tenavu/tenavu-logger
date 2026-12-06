/*
 * The DataWeave functions an application puts in the headers or properties of the call it
 * chooses (contract section 1, "Sending it on"): the extension changes no outbound call itself.
 * Why a core policy only: a function has no access to the application's policy or a pack.
 * What can go wrong: nothing is raised; with nothing to send the map is empty.
 *
 * How to use: <http:headers>#[TenavuLogger::businessHeaders(vars.key)]</http:headers>
 *
 * Every public method of this class is a function: helpers stay private.
 */
package com.tenavu.logger;

import com.tenavu.logger.internal.policy.DataPolicy;

import java.util.Map;

import org.mule.runtime.extension.api.annotation.param.Optional;

/** Functions that give the business key of a call. */
public class TraceFunctions {

  private static final DataPolicy CORE = DataPolicy.core();

  /**
   * The business key as the header of an HTTP call.
   *
   * @param value the key, as the event of the start point holds it
   * @return the map with the one entry x-tenavu-business-key, or an empty map
   */
  public Map<String, String> businessHeaders(@Optional Object value) {
    return entry(BusinessKey.HEADER, value);
  }

  /**
   * The business key as the user property of a JMS message.
   *
   * @param value the key, as the event of the start point holds it
   * @return the map with the one entry tenavu_business_key, or an empty map
   */
  public Map<String, String> businessProperties(@Optional Object value) {
    return entry(BusinessKey.PROPERTY, value);
  }

  private static Map<String, String> entry(String name, Object value) {
    try {
      String key = BusinessKey.sent(CORE, value);
      return key == null ? Map.of() : Map.of(name, key);
    } catch (RuntimeException | StackOverflowError e) {
      // The call is never lost to the logging: it goes without the key.
      return Map.of();
    }
  }
}
