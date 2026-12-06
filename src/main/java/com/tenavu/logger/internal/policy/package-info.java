/**
 * The data policy of the tenavu contract 1.0 (tenavu-contract docs/contract.md, section 2),
 * in plain Java with no Mule types.
 *
 * <p>Why: every event the connector writes passes this policy first, and the log operation and
 * the scope call it. Start at {@link com.tenavu.logger.internal.policy.DataPolicy}.
 *
 * <p>Internal: the classes are public only because {@code com.tenavu.logger} calls them from
 * another package. They are not an API of the connector and may change in any release.
 */
package com.tenavu.logger.internal.policy;
