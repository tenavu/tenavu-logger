/*
 * What a masking call returns. Why: the caller needs the masked value and the paths for
 * tenavu.masked_fields, which never carry values.
 */
package com.tenavu.logger.internal.policy;

import java.util.List;

/**
 * A masked value and the paths that were masked (contract section 1, {@code tenavu.masked_fields}),
 * deduplicated, at most 50. The value is a new tree of {@code Map}, {@code List}, {@code String},
 * {@code BigDecimal}, {@code Boolean} and {@code null}; it is {@code null} for a JSON null.
 */
public record Masked(Object value, List<String> paths) {
}
