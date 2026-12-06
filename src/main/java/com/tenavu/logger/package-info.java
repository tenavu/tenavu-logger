/**
 * The Mule extension of tenavu-logger: the operations {@code tenavu-logger:log} and
 * {@code tenavu-logger:log-to-target}.
 *
 * <p>Why: a flow writes one log event of the tenavu contract 1.0 (tenavu-contract
 * docs/contract.md, section 1), masked by the data policy of {@link com.tenavu.logger.internal.policy}.
 * Start at {@code LogOperations}; the event is built by {@code LogEvent}, in plain Java.
 */
package com.tenavu.logger;
