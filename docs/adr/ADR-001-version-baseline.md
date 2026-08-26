# ADR-001: Fixed runtime and build baseline

- **Status**: Accepted
- **Date**: 2026-08-26
- **Scope**: Phase 1 runtime and build compatibility

## Decision

The gateway uses the following fixed baseline:

| Component | Version or range |
|---|---|
| Java | 17; compilation uses `--release 17` |
| Maven | `[3.8.4,4.0.0)` using the host `mvn` command |
| Spring Boot | 3.3.0 |
| Spring Cloud | 2023.0.2 |
| Spring Cloud Alibaba | 2023.0.1.0 |
| Spring Cloud Gateway Server | 4.1.4, resolved by the Cloud BOM |
| Nacos Client | 2.3.2, resolved transitively by the Alibaba BOM |

The POM imports the Spring Cloud and Spring Cloud Alibaba BOMs and does not disable Spring's compatibility verifier. `mvn dependency:tree` on 2026-08-26 resolved Boot 3.3.0, Gateway Server 4.1.4, both Alibaba Nacos starters 2023.0.1.0, Nacos Client 2.3.2 and Spring Data Redis 3.3.0 without SNAPSHOT dependencies in this baseline path.

## Why Java 21 and Spring Boot 4 are rejected now

The repository baseline deliberately prioritizes a mutually tested Spring Boot 3.3 / Spring Cloud 2023 / Spring Cloud Alibaba 2023 line. Moving only Java or Boot would invalidate the fixed compatibility set and could introduce Jakarta, Gateway, Nacos bootstrap/config-data or observability incompatibilities before the gateway has functional regression coverage. Java 21 and Boot 4 therefore remain rejected for this implementation phase; this is a compatibility decision, not a statement that those releases are unsuitable in general.

## Build reproducibility

The Maven build uses UTF-8, `maven.compiler.release=17`, explicit versions for all plugins declared by this project, and a fixed `project.build.outputTimestamp`. The JAR and Spring Boot repackage goals receive the same timestamp. Reproducibility still depends on using the locked POM/BOM inputs and the same source tree; generated reports and external vulnerability databases are not claimed to be byte-for-byte reproducible.

## Upgrade constraints

An upgrade requires an explicit user decision and a separate reviewed change that:

1. updates this ADR and `BASELINE-OVERRIDE.md` together;
2. validates the official Boot/Cloud/Alibaba compatibility matrices;
3. keeps Maven below 4 until a new baseline explicitly permits it;
4. proves a minimal joint Spring context for Gateway, Nacos Discovery/Config, Reactive Redis and Actuator;
5. runs the complete ordinary build and relevant real-infrastructure tests;
6. does not override Nacos Client or disable compatibility verification merely to make startup pass.

Actual `lb://` routing and request forwarding are intentionally not part of this ADR or T002. They belong to T030–T032.
