/**
 * The data policy of the tenavu contract 1.0 (tenavu-contract docs/contract.md, section 2),
 * in plain Java with no Mule types.
 *
 * <p>Why: every event the connector writes passes this policy first, and the log operation and
 * the scope call it. Start at {@link com.tenavu.logger.policy.DataPolicy}.
 */
package com.tenavu.logger.policy;
