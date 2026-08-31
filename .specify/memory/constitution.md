<!--
Sync Impact Report
- Version change: 1.0.0 -> 1.1.0
- Modified principles: Evidence-Driven Delivery -> Executable Contracts and
  Evidence-Driven Delivery
- Materially expanded sections: Development Workflow and Gates (Definition of Ready,
  Failure-Sequence-First Tests, Evidence Mapping, Independent Acceptance Review)
- Added sections: none
- Removed sections: none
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

### V. Executable Contracts and Evidence-Driven Delivery

Codex MUST implement only task IDs explicitly requested by the user. Every behavior
change MUST be traced from requirement and invariant through its provider, consumer,
port or type, persistence point, linearization point, failure sequence, test level, task
ID and blocker status. Cross-task behavior MUST be proven by an end-to-end failure-
sequence test; isolated provider and consumer tests are not equivalent evidence. Build
success proves only that the tests which ran passed, not that acceptance coverage is
complete. Real-infrastructure, release, performance and deployment claims require their
dedicated validation commands and executed artifacts.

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
2. Before production edits, pass the **Definition of Ready** gate: identify the exact
   authorized task IDs; resolve requirement, provider, consumer, port/type, persistence
   and linearization ownership; enumerate failure sequences and required test levels;
   and confirm that every required port can represent the demanded behavior. If a port
   cannot do so, stop before editing production code.
3. Before declaring implementation complete, pass the **Failure-Sequence-First Tests**
   gate: test the smallest complete failure sequence across task boundaries, including
   relevant crash, retry, concurrency, expiry, cancellation or restart windows. Tests
   that exercise each component separately do not satisfy an end-to-end invariant.
4. Pass the **Evidence Mapping** gate by recording, for every acceptance invariant,
   `requirement/invariant -> failure sequence -> production linearization point -> test
   method -> executed report`. Evidence MUST name concrete test methods and reports,
   rather than only a class, command or task checkbox.
5. Pass the **Independent Acceptance Review** gate after implementation. The reviewer
   MUST ignore existing `[x]` marks and independently traverse `requirement -> provider
   -> consumer -> port/type -> persistence point -> linearization point -> failure
   sequence -> test level -> task ID -> blocker`.
6. Within explicitly authorized task IDs, Codex MUST correct discovered implementation
   defects and rerun the required gates. Contract gaps, contradictions, unimplementable
   ports, adjacent-task changes, baseline changes or scope expansion MUST stop the slice
   and be reported; they MUST NOT be silently repaired.
7. A task may become `[x]` only after its implementation, failure-sequence tests,
   ordinary build, required real-infrastructure evidence, artifact consistency and the
   absence of CRITICAL or HIGH blockers have all been demonstrated. A pre-existing
   `[x]` is never acceptance evidence by itself.
8. Preserve user changes and do not commit, push or rewrite history unless requested.
9. Run `mvn -B -ntp clean verify` after every coherent slice. Run
   `mvn -B -ntp verify -Preal-infra` only when real Nacos, Redis or Kafka protocol,
   atomicity, persistence or failure semantics are within the authorized scope.
10. Tasks marked `[RELEASE]` are excluded from routine development and run only when
    explicitly requested for release admission. Do not lower assertions, disable tests
    or hide failures to satisfy any gate.

## Governance

This constitution governs Spec Kit planning and implementation together with the feature
specification. The accepted runtime baseline controls version conflicts; functional
requirements remain controlled by the feature specification. Amendments require an
explicit user decision, an updated Sync Impact Report and a semantic version change.
Major versions remove or redefine principles, minor versions add or materially expand
principles, and patch versions clarify wording. Every implementation review MUST verify
scope, architecture, reactive safety, security and test evidence against this document.
An independent acceptance review MUST classify unresolved findings by severity and MUST
block completion on every CRITICAL or HIGH finding.

**Version**: 1.1.0 | **Ratified**: 2026-08-25 | **Last Amended**: 2026-08-31
