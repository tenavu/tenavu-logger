# public-surface Specification

## Purpose
What the connector promises to applications and to the tenavu family as public from 1.0.0, and the check that keeps Java types outside that promise.

## ADDED Requirements

### Requirement: What is public
The public surface SHALL be the XML names of the extension, the DataWeave functions, the `tenavu.*` properties, the logger categories under `tenavu.logger` and the fields of the events. The Java types of the jar SHALL NOT be part of it.

#### Scenario: A Java type changes
- **WHEN** a release changes or removes a Java type of the jar that is not named above
- **THEN** that is not a breaking change of the connector

#### Scenario: A document calls a type an API
- **WHEN** a repository document names a Java type as an API of the connector
- **THEN** the review rejects it, since the types are not part of the surface

### Requirement: Public Java types
A public top-level type SHALL exist only in `com.tenavu.logger.internal` and its sub-packages, except the extension class, the operations class, the functions class and the class `registry-bootstrap.properties` names, which the Mule runtime loads by name.

#### Scenario: A new public type outside internal
- **WHEN** a public top-level class or interface appears in any other package
- **THEN** a test of the build fails and names it

#### Scenario: Package-private types
- **WHEN** a type is package-private or nested
- **THEN** the test does not look at it

### Requirement: The data policy classes are internal
The data policy classes SHALL be in `com.tenavu.logger.internal.policy`. A company's policy SHALL be a file on the classpath, `tenavu/policy.yaml`, and the shipped packs SHALL stay under `/com/tenavu/logger/packs/`.

#### Scenario: The policies still load
- **WHEN** an application has no policy file, a company's file and a shipped pack
- **THEN** each loads as before the move, and the contract vectors pass unchanged

#### Scenario: An unusable policy file
- **WHEN** the policy file of the application is invalid
- **THEN** the deployment fails with the message it gave before the move
