# ADR 1: The policy is a file on the classpath

## Status

Accepted (2026-12-02). The class loader point, open until the log operation, is closed below.

## Context

The log operation and the scope must mask one way. A Mule scope cannot receive a configuration
element. Companies share policies and packs as jars.

## Decision

The application policy is `tenavu/policy.yaml` on the classpath, plus the contract's environment
properties. The engine takes a `ClassLoader` and a property lookup.

## Consequences

- The policy has no Mule configuration element; one loaded policy per application. (The extension has an optional `tenavu-logger:config` for the settings since connector-ergonomics; the policy is still a file.)
- An extension reads the application's own files and properties at initialisation, and can fail the
  deployment (whole applications on Mule CE 4.9.0, now in `tenavu/tenavu-tests`). The extension asks for
  `secure::tenavu.policy.hash_key`, the form the Secure Configuration Properties module's documentation
  gives, before the plain property; reading from that module is not verified ([Testing](../testing.md#verified-runtimes)).
- Files of a company jar are **not** visible to the extension's class loader.

## Company files: the application's class loader

The extension reads the policy through `MuleContext.getExecutionClassLoader()`.

- It is the only way found that needs nothing from the application: the alternative, declaring
  the company jar in `sharedLibraries`, is a build setting every application would have to get
  right, and a mistake there is silent.
- It is internal API (`mule-core`, provided, and `MuleContext` is deprecated): every new runtime
  version needs the company-jar test (`company-policy` in `tenavu/tenavu-tests`), which also shows that the
  extension's own class loader does not see the file.
- A silent fall back to the defaults is made visible: the log says which `tenavu/policy.yaml`
  was loaded, or that none was found.
- The loaded policy is cached by that class loader (weak key), so an application with many
  operations loads it once.
