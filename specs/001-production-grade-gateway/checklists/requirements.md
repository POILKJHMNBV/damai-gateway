# Requirements Quality Checklist: Production Gateway

**Purpose**: Validate that the specification is complete, unambiguous and objectively verifiable before implementation.  
**Created**: 2026-08-25  
**Ownership**: `[x]` means this SDD package has reviewed the requirement for clarity; production owner still approves deployment values and legacy test vectors.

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

## Notes

- Legacy V1 compatibility cannot be certified without sanitized golden test vectors from an existing client/server pair.
- Environment values remain deployment configuration, not missing product requirements.
