<!--
Sync Impact Report
- Version change: 1.1.0 -> 1.2.0
- Modified principles: Executable Contracts and Evidence-Driven Delivery (contract
  composability, failure ownership, risk-triggered execution modes)
- Materially expanded sections: Development Workflow and Gates (Contract Composability
  Gate, High-Risk Contract Triggers, Two-Stage/Four-Stage Execution Modes, Spec Kit
  Artifact Consumption)
- Added sections: none; the new gates are part of the existing workflow section
- Removed sections: none
- Cross-references requiring synchronization: AGENTS.md, requirements.md and
  implementation-handoff.md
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
ID and blocker status. Every provider-to-consumer boundary MUST prove that the set of
legal provider outputs is a subset of the consumer's accepted inputs, or provide a total,
safe and deterministic transformation. Cross-task behavior MUST be proven by an
end-to-end failure-sequence test; isolated provider and consumer tests are not equivalent
evidence. Build success proves only that the tests which ran passed, not that acceptance
coverage is complete. Real-infrastructure, release, performance and deployment claims
require their dedicated validation commands and executed artifacts.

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
   `tasks.md` and `implementation-handoff.md` in that order before editing code. Before
   modifying a Spec Kit-managed document, read the relevant `SKILL.md` completely.
   `specs/*/checklists/` MUST contain only checked pre-implementation requirement-quality
   gates. Dynamic acceptance evidence MUST appear only in `implementation-handoff.md`;
   a requirements checklist governance addition MUST remain `[x]` and MUST NOT create an
   execution-time unchecked item that can block `speckit-implement`.
2. Before production edits, pass the **Definition of Ready** gate: identify the exact
   authorized task IDs; resolve requirement, provider, consumer, port/type, persistence
   and linearization ownership; enumerate failure sequences and required test levels;
   and confirm that every required port can represent the demanded behavior. If a port
   cannot do so, stop before editing production code.
3. Immediately after Definition of Ready, pass the **Contract Composability Gate** for
   every provider-to-consumer edge. Prove `legal provider outputs subset-of consumer
   accepted inputs`, or identify a total, safe and deterministic transformation. Record
   this field matrix for each edge:
   `Field -> provider validation/normalization -> consumer acceptance -> transformation
   -> information loss -> failure owner -> boundary vectors -> test`. Information loss
   MUST be explicit and MUST NOT erase facts required for recovery, security, audit or
   externally observable correctness.
4. Assign each boundary failure to exactly one of
   `INPUT_VALIDATION_FAILURE`, `FACT/INTERNAL_MAPPING_FAILURE`,
   `APPLICATION_PORT_FAILURE`, `OUTBOUND_ADMISSION_FAILURE` or
   `EXTERNAL_DELIVERY_FAILURE`. Fact construction, protocol mapping and internal-model
   incompatibility MUST NOT be classified as outbound admission or external delivery
   failure. These labels are a governance evidence classification and do not rename
   production decision or metric codes. Each runtime code MUST map to exactly one
   category at the recorded boundary and linearization point.
5. The following are **High-Risk Contract Triggers**: adding or changing an application
   port; adding a provider-to-consumer connection; adding a consumer regex, enum, length
   or format constraint; identifier, checksum, canonicalization, serialization or
   fingerprint transformation; persistence, restart, TTL, fencing or linearization
   behavior; and security, audit, identity or cryptography behavior. If any trigger is
   hit, cross-task contract closure MUST precede candidate implementation.
6. Use one of two execution modes. An ordinary task with no cross-task contract change
   follows `candidate implementation -> fresh-session independent acceptance`. A task
   that hits any High-Risk Contract Trigger follows `contract closure -> fresh-session
   independent contract acceptance -> candidate implementation -> fresh-session
   independent implementation acceptance`. Every independent acceptance MUST reconstruct
   evidence from source requirements without implementation-session assumptions or
   reliance on existing `[x]` marks.
7. Before declaring implementation complete, pass the **Failure-Sequence-First Tests**
   gate: test the smallest complete failure sequence across task boundaries, including
   relevant crash, retry, concurrency, expiry, cancellation or restart windows. Tests
   that exercise each component separately do not satisfy an end-to-end invariant.
8. Pass the **Evidence Mapping** gate by recording, for every acceptance invariant,
   `requirement/invariant -> failure sequence -> production linearization point -> test
   method -> executed report`. Evidence MUST name concrete test methods and reports,
   rather than only a class, command or task checkbox.
9. Pass the **Independent Acceptance Review** gate after implementation. The reviewer
   MUST ignore existing `[x]` marks and independently traverse `requirement -> provider
   -> consumer -> port/type -> persistence point -> linearization point -> failure
   sequence -> test level -> task ID -> blocker`.
10. Within explicitly authorized task IDs, Codex MUST correct discovered implementation
   defects and rerun the required gates. Contract gaps, contradictions, unimplementable
   ports, adjacent-task changes, baseline changes or scope expansion MUST stop the slice
   and be reported; they MUST NOT be silently repaired.
11. A task may become `[x]` only after its implementation, failure-sequence tests,
   ordinary build, required real-infrastructure evidence, artifact consistency and the
   absence of CRITICAL or HIGH blockers have all been demonstrated. A pre-existing
   `[x]` is never acceptance evidence by itself.
12. Preserve user changes and do not commit, push or rewrite history unless requested.
13. Run `mvn -B -ntp clean verify` after every coherent slice. Run
   `mvn -B -ntp verify -Preal-infra` only when real Nacos, Redis or Kafka protocol,
   atomicity, persistence or failure semantics are within the authorized scope.
14. Tasks carrying the release-admission marker are excluded from routine development and run only when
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

**Version**: 1.2.0 | **Ratified**: 2026-08-25 | **Last Amended**: 2026-09-01
