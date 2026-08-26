# Implementation Notes

## 2026-08-26 — Development admission audit at baseline 825f247

Scope: audit T001–T010 and add development-admission documentation and architecture guards only. No gateway feature was implemented. Test results are recorded only after the commands actually run.

| Task | Status | Evidence | Remaining gap |
|---|---|---|---|
| T001 | Incomplete | `pom.xml` pins Java 17, Boot 3.3.0, Cloud 2023.0.2 and Alibaba 2023.0.1.0; Maven Enforcer requires `[3.8.4,4.0.0)`. | `docs/adr/ADR-001-version-baseline.md` does not exist, so the required compatibility evidence and risks are not recorded as an ADR. |
| T002 | Incomplete | `GatewayApplicationContextTest` starts the `local` profile with the dependency set on the classpath; `RealInfrastructureSmokeIT` directly probes Nacos, Redis and Kafka when explicitly enabled. | The local test disables Nacos and does not assert Gateway/Nacos/Reactive Redis/Actuator integration. The real-infra test does not prove Nacos Config loading or an `lb://` forwarding path. |
| T003 | Incomplete | `pom.xml` configures Java release 17, UTF-8, Maven Enforcer Java/Maven ranges and uses the host `mvn`. | No reproducible-build output timestamp or equivalent reproducibility evidence is configured. |
| T004 | Incomplete | Boot parent supplies unit-test execution; the `real-infra` profile configures Failsafe; JaCoCo, ArchUnit and CycloneDX are present. | No OWASP or equivalent dependency-vulnerability scan is configured. Surefire/Failsafe layering is only partially explicit. |
| T005 | Incomplete | No sufficient evidence. | Spotless/Checkstyle and SpotBugs/Error Prone/NullAway are not configured. |
| T006 | Complete | `GatewayApplication.java` and minimal `application.yml` exist; `GatewayApplicationContextTest` provides a narrow startup test. | None for the stated task. |
| T007 | Incomplete | `application-local.yml` and `application-real-infra.yml` exist and credential values are environment-driven. | Required `application-test.yml` and `application-prod.yml` do not exist. |
| T008 | Incomplete | No sufficient evidence. | `docs/architecture/architecture.md` does not exist. |
| T009 | Complete | Root `AGENTS.md` defines architecture direction, non-blocking constraints, security rules, gateway scope, testing requirements and change boundaries. | None for the stated task. |
| T010 | Incomplete | No sufficient evidence. | No `.github/workflows` or other CI pipeline exists. |

### Development-admission guards added in this audit

`ArchitectureRulesTest` enforces:

- domain may depend only on Java and domain classes, which also excludes Spring, Reactor, Gateway, Redis, Kafka, Nacos and HTTP libraries;
- application must not depend on infrastructure;
- domain must not depend on application, interfaces or infrastructure;
- production classes must not depend on RestTemplate/OpenFeign/Jedis/synchronous Redis, JDBC/JPA/MyBatis or Dubbo APIs;
- production classes must not call Reactor blocking terminals, `Future.get`/`join`, `Thread.sleep`/`join`, or blocking `Semaphore.acquire` methods.

The rule imports `com.damai.gateway` production classes with ArchUnit's test-location exclusion. Test code, including `RealInfrastructureSmokeIT`, is intentionally outside the production blocking rule.

### Validation evidence

- `mvn -B -ntp clean verify`: **PASS** on 2026-08-26. Maven Enforcer accepted Java 17 and Maven `[3.8.4,4.0.0)`; 7 tests ran (6 architecture rules and 1 local startup test), with 0 failures, 0 errors and 0 skipped. JaCoCo reporting and CycloneDX SBOM generation completed. This is not dependency-vulnerability scanning or CI evidence.
- `mvn -B -ntp verify -Preal-infra`: **FAIL** on 2026-08-26. The 7 ordinary tests passed first. `RealInfrastructureSmokeIT` then ran 3 tests: Nacos reachability and Kafka cluster metadata passed; Redis temporary-key lifecycle errored because the server required authentication and no Redis credential was supplied (`NOAUTH HELLO`). The Nacos config data ID was reachable but empty. This run does not prove Nacos Config content loading or `lb://` forwarding.

## 2026-08-26 — Phase 1 completion (T001–T010)

This section supersedes the earlier incomplete audit for the current working tree. The user explicitly limited this slice to T001–T005, T007, T008 and T010; T006 and T009 were preserved without refactoring. No T011 model, business Route, `lb://` forwarding, gateway policy, security feature or deployment asset was implemented.

| Task | Status | Current evidence |
|---|---|---|
| T001 | Complete | `docs/adr/ADR-001-version-baseline.md` records Java 17, Maven `[3.8.4,4.0.0)`, Boot 3.3.0, Cloud 2023.0.2, Alibaba 2023.0.1.0, rejection of Java 21/Boot 4 and upgrade constraints. Host evidence was Maven 3.8.4 and Java 17.0.11. The effective tree resolved Gateway Server 4.1.4, Nacos Client 2.3.2 and Spring Data Redis 3.3.0. |
| T002 | Complete (test implementation) | Existing local context and real-infra smoke tests remain. New `RealInfrastructureContextIT` asserts that `GatewayProperties`, `NacosDiscoveryProperties`, `NacosConfigProperties`, `ReactiveRedisConnectionFactory` and `HealthEndpoint` coexist in one real-infra Spring context, with an empty configured Route list. The current host has no reachable Nacos/Redis/Kafka endpoints, so this turn did not rerun the external-infrastructure profile. No `lb://` route or request forwarding was created or tested. |
| T003 | Complete | `pom.xml` retains `maven.compiler.release=17`, UTF-8 and Enforcer `[3.8.4,4.0.0)`, pins every project-declared plugin version, and applies a fixed `project.build.outputTimestamp` to JAR/repackage output. The ADR documents reproducibility boundaries. |
| T004 | Complete | Surefire 3.2.5, Failsafe 3.2.5, JaCoCo 0.8.12, ArchUnit 1.3.0 and CycloneDX 2.8.0 remain configured. CycloneDX runs only in the independent `sbom` profile; no OWASP Dependency-Check, Snyk, Trivy or other dependency-vulnerability scanner is configured in this phase. |
| T005 | Complete | Spotless 2.43.0 and SpotBugs 4.8.6.6 run in `verify`. Spotless checks existing LF files without rewriting them; SpotBugs reported zero bugs/errors. Error Prone and NullAway were not introduced. |
| T006 | Complete (unchanged) | Existing `GatewayApplication` and minimal `application.yml`; not refactored in this slice. |
| T007 | Complete | Added minimal `application-test.yml` with external Nacos disabled and `application-prod.yml` with Discovery Locator disabled and no routes/endpoints/credentials. `application-real-infra.yml` supports environment overrides and contains repository-owner-authorized local-VM development defaults. |
| T008 | Complete | `docs/architecture/architecture.md` records package boundaries, dependency direction, control/data planes, trust boundaries, planned filter order, reactive constraints and deferred deployment scope. Planned behavior is explicitly distinguished from implemented behavior. |
| T009 | Complete (unchanged) | Existing project `AGENTS.md`; not refactored in this slice. |
| T010 | Complete | `.github/workflows/verify.yml` uses Java 17 and runs only `mvn -B -ntp clean verify`. It does not run real-infra, Docker, image or Kubernetes jobs. |

### Phase 1 validation

- `mvn -B -ntp clean verify`: **PASS** on 2026-08-26 after the profile correction. Java compilation used `release 17`; 7 ordinary tests passed (6 ArchUnit and 1 local context), with 0 failures/errors/skips. Surefire, JaCoCo, Spotless and SpotBugs completed successfully; SpotBugs reported 0 bugs/errors. No SBOM file was generated by ordinary verify.
- `mvn -B -ntp verify -Preal-infra`: **NOT RUN** on the final configuration because `NACOS_SERVER_ADDR`, Redis and Kafka environment values were unset and default localhost TCP probes for 8848/6379/9092 were unavailable. The command remains the required follow-up when those real components are accessible; the test source is present and Failsafe is profile-scoped.
- `mvn -B -ntp verify -Psbom`: **PASS** on 2026-08-26; CycloneDX created and validated a 175-component JSON BOM under `target/classes/META-INF/sbom/application.cdx.json`. This profile is independent of ordinary `clean verify`.
- Dependency vulnerability scanning: **NOT EXECUTED** by decision. OWASP Dependency-Check, Snyk, Trivy and equivalent tools are deferred to the production admission phase and are not present in the current POM or GitHub Actions workflow.

## 2026-08-26 — Workstation real-infrastructure configuration

- The repository owner explicitly requires the local-VM Nacos, Redis and Kafka addresses and development credentials to remain in tracked `application-real-infra.yml`; the temporary external `config/application.yml` approach was removed.
- The tracked `application.yml` defaults to `real-infra` for direct Codex startup. Unit/context tests retain explicit `local`/`test` profiles so ordinary verification stays independent of external components.
- Both real-infrastructure test contexts disable Nacos service registration so verification does not publish a random-port gateway instance into the shared registry.
- `mvn -B -ntp clean verify`: **PASS** after the final edits on 2026-08-26; 7 tests passed, and the ordinary context test explicitly used `local` despite the application default being `real-infra`.
- `mvn -B -ntp verify -Preal-infra`: **PASS** after the final edits on 2026-08-26; 4 integration tests passed. Nacos reachability/config listening, Redis temporary-key lifecycle and Kafka cluster metadata succeeded, and neither Spring test context registered a random-port gateway instance. Nacos `damai-gateway.yaml` remains empty, so connectivity is not evidence for policy loading or `lb://` forwarding.
