# Design

- The mark of a matched execution is kept beside what the execution already carries (the business key, bounded memory, found by the event id). `correlation_id` needs no state: every event has it.
- The extra line is built from the same inputs as the original, derived again at severity `DEBUG`, so masking, size limit and the rules for reading a payload are the existing ones. It carries no `tenavu.summary`.
- Written at log4j `INFO` on `tenavu.logger.debug`: a log4j `DEBUG` line would be filtered by the default configuration, and the property would need a change to `log4j2.xml` too. The event's severity stays `DEBUG`, which is what the contract's floor is about.
- With no value configured nothing is looked up or held.
