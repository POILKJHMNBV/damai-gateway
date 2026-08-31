# Phase 3 Cross-Task Contracts

**Status**: Normative design contract, 2026-08-31  
**Scope**: T025/T028 contract reconciliation, startup recovery, and T029 source-event ingress.  
**Implementation status**: Documentation only; this change does not implement T029 or production code.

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
