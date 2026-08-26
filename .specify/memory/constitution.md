<!--
Sync Impact Report
- Version change: template -> 1.0.0
- Added principles: Fixed Runtime Baseline; Architectural Boundaries; Reactive and
  Bounded Execution; Secure Trust Boundary; Evidence-Driven Delivery
- Added sections: Technology and Security Constraints; Development Workflow and Gates
- Removed sections: unresolved template placeholders
- Follow-up TODOs: none
-->

# Damai Gateway Constitution

## Core Principles

### I. Fixed Runtime Baseline

All code and build configuration MUST use Java 17, Spring Boot 3.3.0, Spring Cloud
2023.0.2, Spring Cloud Alibaba 2023.0.1.0 and Maven 3.8.4 or newer in the Maven 3.x
line. Production code MUST compile with `--release 17`. These versions MUST NOT be
changed unless the user explicitly amends the accepted baseline. SNAPSHOT dependencies
and disabled compatibility verification MUST NOT be used to bypass integration issues.

### II. Architectural Boundaries

Dependency direction MUST remain `interfaces -> application -> domain`, with
`infrastructure` implementing application or domain ports. The domain MUST remain pure
Java and MUST NOT import Spring, Reactor, Gateway, Redis, Kafka, Nacos or HTTP types.
The gateway MUST remain an HTTP edge gateway rather than a BFF, business workflow
orchestrator or Dubbo proxy. New complexity requires a requirement and a testable reason.

### III. Reactive and Bounded Execution

Request paths MUST NOT block Netty event-loop threads. Blocking terminals, synchronous
Redis, blocking HTTP clients, `Future.get`, `Thread.sleep`, ordinary request `ThreadLocal`
state and blocking semaphore acquisition are prohibited. Queues, caches, retries,
schedulers, body transformations and concurrency limits MUST have explicit bounds.
Resource release MUST be verified for completion, error and cancellation paths.

### IV. Secure Trust Boundary

The gateway MUST default deny, remove untrusted internal identity headers before
authentication and never accept client-controlled bypass switches. Tokens, cookies,
nonces, keys, secrets and sensitive bodies MUST NOT be logged. Production credentials
and production-private endpoints MUST NOT be committed. The owner-authorized
`application-real-infra.yml` MAY contain local virtual-machine addresses and development
credentials; those values MUST be treated as test-only and MUST NOT be reused for
production deployment.

### V. Evidence-Driven Delivery

Codex MUST implement only task IDs explicitly requested by the user. Every behavior
change MUST include the narrowest useful automated test, and every coherent task slice
MUST finish with `mvn -B -ntp clean verify`. A task may be marked complete only when its
acceptance evidence passes. Real-infrastructure, release, performance and deployment
claims require their dedicated validation commands and artifacts; a unit test alone is
not sufficient evidence.

## Technology and Security Constraints

- Spring Cloud Gateway Server WebFlux is the only gateway runtime.
- Nacos discovery locator MUST remain disabled; only validated explicit routes may be
  exposed.
- Dubbo, OpenFeign, RestTemplate, JDBC, JPA, MyBatis and business-service APIs are out
  of scope.
- Non-idempotent retries require an explicit route policy and `Idempotency-Key`.
- Streaming, SSE, WebSocket and file transfers MUST NOT be fully aggregated.
- Production secrets MUST come from environment or secret references.
- Metrics MUST remain low-cardinality, and logs MUST remain redacted.

## Development Workflow and Gates

1. Read `BASELINE-OVERRIDE.md`, `spec.md`, `clarify.md`, `plan.md`, `data-model.md`,
   `tasks.md` and `implementation-handoff.md` in that order before editing code.
2. Preserve user changes and do not commit, push or rewrite history unless requested.
3. Keep task slices reviewable. Do not implement adjacent tasks for completeness.
4. Run `mvn -B -ntp clean verify` after every coherent slice.
5. Run `mvn -B -ntp verify -Preal-infra` only for infrastructure-facing slices or
   explicit real-component validation.
6. Tasks marked `[RELEASE]` are excluded from routine development and run only when
   explicitly requested for release admission.
7. Do not lower assertions, disable tests or hide failures to satisfy a gate.

## Governance

This constitution governs Spec Kit planning and implementation together with the feature
specification. The accepted runtime baseline controls version conflicts; functional
requirements remain controlled by the feature specification. Amendments require an
explicit user decision, an updated Sync Impact Report and a semantic version change.
Major versions remove or redefine principles, minor versions add or materially expand
principles, and patch versions clarify wording. Every implementation review MUST verify
scope, architecture, reactive safety, security and test evidence against this document.

**Version**: 1.0.0 | **Ratified**: 2026-08-25 | **Last Amended**: 2026-08-26