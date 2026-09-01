# Phase 3 Cross-Task Contracts

**Status**: Normative design contract, 2026-08-31  
**Scope**: T025/T028 reconciliation, startup recovery, T029 source ingress, and T029/T080 audit boundary.
**Implementation status**: T029 coordinator and prerequisite domain/application audit contracts are
implemented and independently accepted; the T080 Kafka adapter remains unimplemented.

## 1. Activation completion and commit receipt

T025 is the sole provider of the application-private `ActivationCommitReference`. It generates one
reference for an activation attempt and passes the same value to both:

1. `RuntimeSnapshotStore.commitPublication` or `commitRollback`; and
2. `PolicyActivationIdempotencyStore.complete`, inside the successful `StoredActivationResult`.

For `ACTIVATED`, `ROLLED_BACK`, and `UNCHANGED`, `StoredActivationResult` MUST carry that explicit
reference together with the persisted revision. A replay MUST preserve the reference, outcome,
version, checksum, revision, decision code, and completion time.

T028 is only the persistence consumer. It MUST NOT derive, re-hash, parse, or otherwise recreate the
reference from an idempotency key, operation fingerprint, version, checksum, revision, or storage
location. During completion, its atomic persistence operation MUST:

- compare the idempotency key, exact fingerprint, and fencing token;
- persist the success record with the supplied reference; and
- ensure `receiptExpiresAt >= completionRecordExpiresAt` for the referenced receipt.

If the receipt is absent, expired, or cannot satisfy the coverage relation within the bounded receipt
policy, completion MUST fail safely. If the snapshot commit already succeeded, the application MUST
retain the claim and reconcile; it MUST NOT release the claim.

## 2. Startup recovery inbound use case

The application inbound port is named `GatewayRuntimeSnapshotRecoveryUseCase`. It is not an HTTP
management endpoint. Its implementation MUST:

1. call `RuntimeSnapshotStore.loadLastKnownGood()`;
2. re-run the complete schema, mapping, semantic, and JCS/checksum validation on the exact stored raw
   JSON;
3. update the existing application-owned `GatewayRuntimeSnapshot` only when the persisted revision
   is newer than the current snapshot; and
4. preserve the current snapshot for empty, unavailable, invalid, or stale recovery input.

Recovery MUST NOT call a commit method, allocate a new revision, write a commit receipt, or create,
claim, or complete an activation idempotency record. T029's lifecycle coordinator is an inbound
consumer of this `application.port.in` use case. It MUST NOT depend on `application.port.out`; only
the application service may consume `RuntimeSnapshotStore` internally.

## 3. T029 source-event idempotency key

Only an `AVAILABLE` `RoutePolicySourceEvent` with a candidate produces a publication idempotency key.
The fixed protocol domain is:

```text
damai.gateway.route-policy.source-event.v1
```

The preimage is the ordered field frame:

```text
frame(domain, sourceId, exactRawJson)
```

Each field is encoded as its exact UTF-8 byte sequence preceded by a 4-byte unsigned big-endian
length. The key is the lowercase hexadecimal SHA-256 digest of the complete frame. The source's
`sequence` is excluded from the frame and may be used only for diagnostics and arrival ordering.

Consequences:

- identical sourceId and exact raw JSON produce the same key across process restarts;
- changing sourceId or any raw JSON byte, including whitespace, produces a different key; and
- `EMPTY`, `REJECTED`, and `UNAVAILABLE` events do not produce a publication key.

T026 and T027 provide the bounded source event. T029 computes this key and supplies it with the raw
candidate to `RoutePolicyPublicationUseCase`; source adapters do not compute publication keys or
invoke the publication use case.

## 4. Provider → consumer matrix

| Contract | Provider | Consumer | Boundary rule |
|---|---|---|---|
| `ActivationCommitReference` | T025 application publication service | T028 runtime snapshot and idempotency persistence | One supplied opaque value; no infrastructure derivation |
| Receipt TTL coverage | T025 receipt policy and reference-bearing result | T028 atomic completion persistence | Receipt expiry covers completion-record expiry |
| Startup recovery use case | T025 application service | T029 lifecycle coordinator | T029 calls `port.in`; interfaces do not use `port.out` |
| Raw source event | T026 Nacos source / T027 local source | T029 ingress coordinator | Bounded exact raw JSON; no validation or publication in source adapter |
| Source-event V1 key | T029 application-facing ingress coordinator | `RoutePolicyPublicationUseCase` | Domain + sourceId + exact raw JSON; sequence excluded |

## 5. T029 control-plane audit boundary

T029 MUST call `AuditRecordingUseCase`; `interfaces.config` MUST NOT depend on
`AuditEventPublisher`. The audit domain is discriminated by `AuditFact`:

- `GatewayAuditEvent` remains the request fact and keeps mandatory traceId, requestId, routeId,
  HTTP status, latency and request policy version validation.
- `ControlPlaneAuditEvent` is the configuration lifecycle fact and has no request fields. It carries
  only bounded operation/outcome, an optional typed `ControlPlaneAuditSourceReference` and source
  sequence, real readable config version/checksum, and a persisted revision when the inbound result
  proves one. The raw sourceId is never stored in the fact.

`ControlPlaneAuditSourceReference` is produced at the T029 fact-mapping boundary. Its fixed domain is
`damai.gateway.route-policy.audit-source-reference.v1`; the frame is
`[domain, exactSourceId]`, with every field encoded as a 4-byte unsigned big-endian length followed
by exact UTF-8 bytes. The external value is `source:v1:<64 lowercase hex SHA-256>`. The mapping is
total over the existing `RoutePolicySourceEvent.sourceId` domain after its existing trim and 1–256
character validation, including `/`, `@`, Unicode, and both length boundaries. Equal sourceId values
produce equal references across instances/restarts; any sourceId byte change produces a different
reference.

The fixed control-plane mapping is:

| Input/result | Audit event / decision | Additional observation |
|---|---|---|
| AVAILABLE -> ACTIVATED | CONFIG_CHANGED / CONFIG_ACTIVATED | source status + outcome metric/log |
| AVAILABLE -> UNCHANGED | CONFIG_CHANGED / CONFIG_UNCHANGED | source status + outcome metric/log |
| AVAILABLE -> REJECTED or CONFLICT | CONFIG_REJECTED / CONFIG_REJECTED | safe rejection category only |
| AVAILABLE -> SOURCE_UNAVAILABLE or exception | DEPENDENCY_FAILURE / DEPENDENCY_FAILURE | dependency-failure metric/log |
| AVAILABLE -> IN_PROGRESS | no terminal audit | in-progress metric/log only |
| EMPTY | CONFIG_REJECTED / CONFIG_EMPTY | old snapshot retained |
| REJECTED | CONFIG_REJECTED / CONFIG_REJECTED | old snapshot retained |
| UNAVAILABLE | DEPENDENCY_FAILURE / DEPENDENCY_FAILURE | old snapshot retained |
| recovery RECOVERED | CONFIG_CHANGED / CONFIG_RECOVERED | persisted revision only |
| recovery INVALID | CONFIG_REJECTED / CONFIG_REJECTED | no fabricated config metadata |
| recovery STORE_UNAVAILABLE or exception | DEPENDENCY_FAILURE / DEPENDENCY_FAILURE | dependency-failure metric/log |
| recovery EMPTY or STALE | no audit | unchanged-state metric/log only |

The raw `sourceId` MUST NOT be recorded in audit facts, logs, or metric tags. Metrics use only bounded
source status, operation, outcome, and audit-recording status. Raw JSON, configuration content other
than checksum, credentials, and addresses MUST NOT enter logs or audit facts. If sourceId-to-fact
mapping fails, T029 records the separate low-cardinality `FACT_MAPPING_FAILURE` status, does not call
`AuditRecordingUseCase`, and does not alter the already observed publication result or snapshot.

## 6. T029/T080 bounded provider boundary

`AuditRecordingService` is the application provider of `AuditRecordingUseCase`. It performs exactly
one non-blocking `AuditEventPublisher.tryPublish` admission attempt and owns no queue, retry, or Kafka
wait. Before T080 exists, the composition root MUST inject its explicit unavailable mode, which
returns `OUTLET_UNAVAILABLE` immediately. Once T080 exists, the composition root injects the Kafka
publisher instead.

T029 records low-cardinality metrics and safe structured logs for FACT_MAPPING_FAILURE, ACCEPTED,
OUTLET_UNAVAILABLE, OUTLET_SATURATED, and OUTLET_FAILURE. FACT_MAPPING_FAILURE is a fact-construction
failure and is recorded before any outlet call. OUTLET_FAILURE is reserved for a successfully
constructed fact followed by an audit-use-case exception, null result, or invalid outlet result. T029
MUST NOT silently report success or recursively audit an audit-outlet failure. T080 owns the bounded
buffer, send timeout, Kafka serialization and real-Kafka evidence; an ACCEPTED admission result does
not claim broker persistence.
