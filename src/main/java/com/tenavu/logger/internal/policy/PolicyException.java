/*
 * A policy or pack that cannot be loaded. Why: the contract stops the deployment, so the
 * caller must be able to tell this apart and the message must name the file.
 */
package com.tenavu.logger.internal.policy;

/** Loading failed. The message names the file or property; no partial policy exists. */
public class PolicyException extends RuntimeException {

  private static final long serialVersionUID = 1L;

  PolicyException(String message) {
    super(message);
  }

  PolicyException(String message, Throwable cause) {
    super(message, cause);
  }
}
