# Design

1. A small class maps trace point, connector and `loggerCategory` to an SLF4J logger and keeps each one in its own map. Every level check now made against `tenavu.logger`, the scope's gate for reading the payload's size included, takes that logger; the order of work does not change.
2. The scope resolves its logger once per execution, after its connector is known, and uses it for both events.
