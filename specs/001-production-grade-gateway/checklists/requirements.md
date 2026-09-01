# Requirements Quality Checklist: Production Gateway

**Purpose**: Validate that the specification is complete, unambiguous and objectively verifiable before implementation.  
**Created**: 2026-08-25  
**Ownership**: `[x]` means this SDD package has reviewed the requirement for clarity; it is not implementation acceptance evidence. Production owner still approves deployment values and legacy test vectors.

## Scope and product behavior

- [x] CHK001 In-scope and out-of-scope capabilities are explicit.
- [x] CHK002 “Production grade” is tied to measurable security, performance, deployment and failure criteria.
- [x] CHK003 Original gateway capabilities are identified as functional compatibility rather than code preservation.
- [x] CHK004 OAuth authorization server, full WAF and graphical control plane are excluded.

## Routing and configuration

- [x] CHK005 Route publication, validation, atomic activation and rollback behavior are specified.
- [x] CHK006 Automatic exposure of all discovered services is explicitly prohibited.
- [x] CHK007 Old `/damai/**` path compatibility is specified without hardcoding service list.
- [x] CHK008 Invalid/partial configuration behavior is testable.

## Security

- [x] CHK009 External Header bypass is explicitly prohibited.
- [x] CHK010 Trusted proxy and internal Header rules are defined.
- [x] CHK011 JWT validation fields and legacy auth boundaries are defined.
- [x] CHK012 Authorization rules are route-level and testable.
- [x] CHK013 Signature canonicalization inputs, replay window and nonce uniqueness are specified.
- [x] CHK014 New and legacy encryption modes are separated.
- [x] CHK015 Secret storage, rotation, logging and revocation requirements are specified.

## Reactive and protocol correctness

- [x] CHK016 Blocking APIs and ThreadLocal request state are explicitly forbidden.
- [x] CHK017 Streaming/WebSocket/SSE/file behavior is specified.
- [x] CHK018 Body transformation size and Content-Type rules are explicit.
- [x] CHK019 Every queue, cache and concurrency control requires a bound.

## Traffic and resilience

- [x] CHK020 Rate dimensions, atomicity and failure modes are specified.
- [x] CHK021 Local bulkhead lifecycle and non-blocking behavior are specified.
- [x] CHK022 Retry safety rules for non-idempotent methods are explicit.
- [x] CHK023 Timeout, circuit breaker and fallback HTTP behavior are specified.

## Observability and operations

- [x] CHK024 Metrics cardinality constraints are explicit.
- [x] CHK025 Logging redaction and Body logging policy are explicit.
- [x] CHK026 Actuator exposure and management isolation are specified.
- [x] CHK027 Audit publication failure behavior is specified.
- [x] CHK028 Health semantics distinguish liveness and readiness.

## Quality and deployment

- [x] CHK029 Unit, architecture, integration, fault and performance tests are specified.
- [x] CHK030 Performance targets include environment caveat and objective measurements.
- [x] CHK031 Container/Kubernetes hardening requirements are specified.
- [x] CHK032 SBOM, dependency/image scanning and CI gates are specified.
- [x] CHK033 Final convergence and evidence expectations are explicit.

## Executable delivery governance

- [x] CHK034 Definition of Ready requires an explicit chain from requirement through task ID and blocker status before production edits.
- [x] CHK035 Provider, consumer, port/type, persistence point and production linearization point ownership must be resolved before implementation.
- [x] CHK036 Relevant crash, retry, concurrency, expiry, cancellation and restart sequences must be enumerated before implementation.
- [x] CHK037 A port that cannot represent the required failure sequence is a stop condition, not permission to change an adjacent contract silently.
- [x] CHK038 Failure-Sequence-First Tests require an end-to-end sequence for cross-task invariants; isolated provider and consumer tests are insufficient.
- [x] CHK039 Evidence Mapping requires each requirement/invariant to identify its failure sequence, production linearization point, concrete test method and executed report.
- [x] CHK040 Ordinary build success proves only that executed tests pass and does not establish missing acceptance coverage.
- [x] CHK041 Independent Acceptance Review ignores existing task checkmarks and reconstructs the review chain from source requirements.
- [x] CHK042 CRITICAL or HIGH findings block completion; in-scope implementation defects are corrected, while contract or scope gaps stop for authorization.
- [x] CHK043 A task may be marked complete only after implementation, failure-sequence tests, ordinary build, required real-infrastructure evidence, artifact consistency and blocker clearance all pass.
- [x] CHK044 Relevant `SKILL.md` consumption is required before modifying any Spec Kit-managed document.
- [x] CHK045 `checklists/` is restricted to pre-implementation requirement-quality gates; it contains no per-slice acceptance record or execution-time template.
- [x] CHK046 Dynamic acceptance evidence is owned only by `implementation-handoff.md`, and new requirements checklist governance items remain checked rather than blocking `speckit-implement` at execution time.
- [x] CHK047 Contract Composability proves each provider's legal output set is a subset of the consumer's accepted input set, or identifies a total, safe and deterministic transformation.
- [x] CHK048 Every affected provider→consumer edge records `Field → provider validation/normalization → consumer acceptance → transformation → information loss → failure owner → boundary vectors → test`.
- [x] CHK049 Boundary failures use exactly `INPUT_VALIDATION_FAILURE`, `FACT/INTERNAL_MAPPING_FAILURE`, `APPLICATION_PORT_FAILURE`, `OUTBOUND_ADMISSION_FAILURE` or `EXTERNAL_DELIVERY_FAILURE`; fact construction, protocol mapping and internal-model incompatibility are not outlet failures.
- [x] CHK050 High-risk contract triggers cover application ports, provider→consumer connections, consumer regex/enum/length/format constraints, identifier/checksum/canonicalization/serialization/fingerprint transformations, persistence/restart/TTL/fencing/linearization, and security/audit/identity/cryptography.
- [x] CHK051 Ordinary tasks without cross-task contract change use `candidate implementation → fresh-session independent acceptance`.
- [x] CHK052 High-risk tasks use `contract closure → fresh-session independent contract acceptance → candidate implementation → fresh-session independent implementation acceptance`.
- [x] CHK053 Independent acceptance reconstructs evidence from source requirements without implementation-session assumptions or reliance on existing `[x]` marks.
- [x] CHK054 The five failure-owner labels are a governance evidence classification rather than production code renames; every runtime decision/metric code maps to exactly one category at its recorded boundary and linearization point.

## Notes

- This checklist records requirement quality before implementation; dynamic slice evidence is maintained in the status table in `implementation-handoff.md`.
- Legacy V1 compatibility cannot be certified without sanitized golden test vectors from an existing client/server pair.
- Environment values remain deployment configuration, not missing product requirements.
