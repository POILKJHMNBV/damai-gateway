# Runtime Baseline Override

**Status**: Accepted  
**Date**: 2026-08-25  
**Scope**: Runtime/build versions only

This decision supersedes any earlier statement in `clarify.md`, `plan.md`, `research.md`, `tasks.md` or `implementation-handoff.md` that asks Codex to select Java 21, Spring Boot 4.x, Spring Cloud 2025.x or the latest mutually compatible GA line.

The fixed baseline is:

- Java 17
- Spring Boot 3.3.0
- Spring Cloud 2023.0.2
- Spring Cloud Alibaba 2023.0.1.0
- Maven 3.8.4 or newer in the 3.x line
- Spring Cloud Gateway WebFlux

Rules:

1. Codex must not change these four framework/runtime versions unless the user explicitly changes this decision.
2. Existing functional, security, reactive, testing and operational requirements remain unchanged.
3. Tasks that formerly selected versions now verify this fixed baseline, resolve the effective dependency tree and record integration evidence.
4. Nacos Client is not silently overridden. Its effective version and gateway forwarding behavior must be verified in an integration test before any transitive patch is adopted.
5. The repository remains an HTTP API gateway. Dubbo, OpenFeign and business-service API dependencies are out of scope.
6. New implementation must compile with `--release 17`; no Java 21 language or runtime API may be used.

Suggested reinterpretation of the first implementation tasks:

- T001: verify JDK 17 and Maven 3.8.4 or newer in the 3.x line (strictly lower than Maven 4) build enforcement.
- T002: verify Boot 3.3.0 / Cloud 2023.0.2 / Alibaba 2023.0.1.0 effective dependency tree and prove Gateway, Nacos Discovery/Config, Reactive Redis and Actuator can share one Spring application context. It does not require an `lb://` route or request forwarding.
- T003: verify Java 17 compilation, reproducible-build settings, pinned build plugins and Maven Enforcer constraints.
- T004+: continue according to the original task dependency order.
