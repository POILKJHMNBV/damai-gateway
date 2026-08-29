# Cross-Artifact Consistency Analysis

**Analyzed**: 2026-08-28
**Artifacts**: spec.md, clarify.md, plan.md, research.md, data-model.md, tasks.md, contracts/*  
**Result**: **GO for Phase 3 implementation — Phase 2 admission gate passed; T022+ remain unimplemented**

## 1. Executive summary

- Critical inconsistencies in the Phase 2 remediation contract: **0**
- High-severity cross-artifact inconsistencies: **0**
- Tracked residual risks: **6**（5 个中风险；1 个 Phase 3 尚未实现的预期高风险）
- Functional requirements covered by tasks: **46 / 46**
- Non-functional requirements covered by tasks/evidence gates: **8 / 8**
- User scenarios covered: **7 / 7**
- Remaining environment-specific values: non-blocking configuration only

## 2. Consistency checks

### 2.1 Scope consistency

- Spec excludes OAuth issuer implementation, full WAF and graphical control plane.
- Plan does not add these components.
- Tasks only create Resource Server, basic risk controls and internal APIs.
- **Status: PASS**

### 2.2 Architecture consistency

- Spec requires DDD-lite and framework-free domain.
- Plan defines dependency direction and package layout.
- Tasks T011–T021 create models/ports, raw-candidate validation boundaries and ArchUnit enforcement.
- **Status: PASS**

### 2.3 Reactive correctness

- Spec prohibits blocking APIs and ThreadLocal.
- Plan assigns all I/O to reactive adapters and exchange/context.
- Tasks T020, T050, T064, T077, T095, T125 verify the rule.
- **Status: PASS**

### 2.4 Security consistency

- Header bypass removed in spec/clarify.
- Plan orders sanitization before auth.
- Tasks T034, T046–T056, T127 cover implementation and regression.
- **Status: PASS**

### 2.5 Compatibility consistency

- Original functional capabilities are represented: routing/discovery, channel credentials, signature, request/response crypto, token/session, rate limits, gray routing, Kafka audit, docs.
- Old protocols are explicit adapters rather than default behavior.
- **Status: PASS**

### 2.6 Phase 2 remediation consistency

- `SecurityPolicy` has no no-argument constructor; every authentication mode is explicit.
- `AuthenticatedPrincipal` and `AccessDecision` diagnostics omit identity and permission data.
- `RoutePolicyBundle`, `route-policy.schema.json` and `LegacyCompatibility` now share one field contract; encryption comes only from SecurityPolicy request/response modes.
- `RoutePolicyCandidate` reaches validation before domain construction; the validator issues a `ValidatedRoutePolicyDocument` only after schema, semantic, mapping and JCS/checksum checks. `ValidationResult` remains a safe summary and preserves all violations in deterministic path/code/message order.
- `SecretMaterial` has explicit idempotent zeroing through `destroy()`/`close()` and rejects reads after destruction.
- checksum canonicalization, SemVer comparison, explicit rollback and the non-decreasing historical version watermark are documented consistently.
- External PUBLISH carries bounded raw JSON into validation, while the internal activation command accepts only validator-issued `ValidatedRoutePolicyDocument`; persisted snapshots preserve exact raw JSON and use atomic publication/rollback commits without bundle-to-JSON reconstruction.
- Activation idempotency binds key and exact operation fingerprint with one concurrent claim owner, bounded lease/TTL/count, restart recovery and safe release only before durable side effects; successful activation results require version/checksum while malformed rejections may omit them.
- Traffic and audit contracts remove the unreviewed anonymous fingerprint, contradictory successful retryAfter values and key-name-based redaction.
- `ValidatedRoutePolicyDocument` 的构造器与 `issueFromValidator` 均为 package-private；
  反射契约测试阻止可信签发入口重新公开。
- Activation claim/reclaim 每次签发新的 fencing token；complete/release 同时原子比较
  key、fingerprint、token，契约测试证明租约过期的旧 owner 不能修改新 owner 状态。
- `DomainLimits`、领域构造器和 route-policy schema 对路由/策略、body、timeout、retry、
  circuit、token/quota、bulkhead、灰度与集合容量使用同一硬上限；URI format assertion
  已进入 schema contract，URI query/user-info/fragment 由领域语义拒绝。
- 审计 subject/IP 只能使用带 keyVersion 的 HMAC-SHA-256 `PseudonymousIdentifier`，
  任意 String 和明文不能进入事件字段，诊断文本不输出摘要。
- 按仓库所有者决定，默认 profile 为 `real-infra` 供工作站真实组件开发，普通构建测试显式
  使用 `local`/`test` 并保持外部基础设施无关；管理 operation 的 10 分钟 lease、
  24 小时 TTL、10,000 容量、过期 404、重启恢复/对账语义已进入 spec/contract/tasks。
- **Status: PASS**

### 2.7 Failure behavior consistency

- Clarify selects explicit failure modes.
- Data model includes `BackendFailureMode`.
- Tasks T075, T082, T128 implement and validate all modes.
- **Status: PASS**

### 2.8 Phase boundary

- T016, T017, T018 and T021 are contract/model/test closure work only; no schema validator,
  raw JSON mapper, JCS calculator, runtime activator, Nacos/file adapter or persistence
  adapter was implemented.
- T022–T029 remain the next implementation work and must consume the finalized contracts:
  raw JSON→domain mapping, JCS/checksum, SemVer admission, watermark, exact rollback
  lookup/revalidation and bounded history retention.
- **Status: INTENTIONALLY DEFERRED**

## 3. Requirement-to-task traceability

| Requirements | Plan area | Tasks |
|---|---|---|
| FR-001..FR-005 | Routing/config | T022–T032 |
| FR-006..FR-010 | HTTP trust boundary | T033–T045 |
| FR-011..FR-016 | Auth/authz/identity | T046–T056 |
| FR-017..FR-022 | Credentials/signature/crypto | T057–T070 |
| FR-023..FR-027 | Traffic/risk | T071–T082 |
| FR-028..FR-032 | Resilience/protocol/cache | T083–T101 |
| FR-033..FR-036 | Canary/error compatibility | T092–T101, T033–T041 |
| FR-037..FR-041 | Audit/observability/admin/docs | T029, T055, T069–T070, T080–T081, T090, T042–T044, T100, T102–T109 |
| FR-042..FR-046 | Architecture/testing/deployment/CI | T019–T020, T110–T133 |
| NFR-001 | HA/deployment/fault | T112–T120, T128 |
| NFR-002..003 | Latency/throughput | T121–T124 |
| NFR-004 | Reactive safety | T020, T077, T101, T125–T126 |
| NFR-005 | Security | T034–T070, T107, T114–T119, T127 |
| NFR-006 | Maintainability/coverage | T019–T021, T131–T132 |
| NFR-007 | Observability cardinality | T042–T044, T090, T108 |
| NFR-008 | Recovery/shutdown | T028–T029, T115, T120, T123 |

## 4. Medium risks and mitigations

### RISK-01: Fixed Spring/Nacos baseline regression

**Risk**: A later task may accidentally upgrade or override the accepted BOM.
**Mitigation**: Constitution, baseline override, plan, clarify, research, POM and ADR now agree on Java 17 / Boot 3.3.0 / Cloud 2023.0.2 / Alibaba 2023.0.1.0; Enforcer and startup tests remain gates.
**Residual**: Low while dependency changes receive `clean verify` and real-infra evidence.

### RISK-02: Legacy crypto protocol ambiguity

**Risk**: Actual old client canonicalization/envelope may differ from assumptions.  
**Mitigation**: Legacy adapter isolated; T065/T070 require gold test vectors. Owner must provide at least one sanitized request/response vector before claiming compatibility.  
**Residual**: Medium until vectors are supplied; does not block V2 implementation.

### RISK-03: Performance targets are hardware-sensitive

**Risk**: 5,000 RPS target may differ on real infrastructure.  
**Mitigation**: Defined benchmark profile, artifacts and approval path; production capacity must be re-measured.  
**Residual**: Medium operational, not design blocker.

### RISK-04: Full WAF intentionally outside scope

**Risk**: Users may assume gateway alone provides DDoS/WAF protection.  
**Mitigation**: Spec and deployment docs require CDN/WAF/Ingress; NetworkPolicy and basic boundaries remain in gateway.  
**Residual**: Depends on deployment architecture.

### RISK-05: Dual auth/crypto increase complexity

**Risk**: Compatibility paths may remain indefinitely.  
**Mitigation**: route-explicit mode, separate adapters, metrics, deprecation runbook and no fallback bypass.  
**Residual**: Controlled.

### RISK-06: Runtime admission is not implemented yet

**Risk**: The finalized port and activation shape do not by themselves provide atomic
  runtime switching, persistence, schema validation or rollback recovery.
**Mitigation**: T022–T029 explicitly allocate mapper, JCS/checksum, SemVer watermark,
  exact version+checksum lookup, revalidation and bounded retention tests. This slice
  does not claim those behaviors.
**Residual**: High until Phase 3 implementation and integration evidence exist.

## 5. Duplication and ambiguity review

- No duplicate requirement IDs.
- `FR-031` streaming and `FR-021` response encryption are compatible through explicit validation rule.
- `FR-029` circuit breaker and `FR-025` Redis failure policy apply to different dependencies and are not duplicates.
- `FR-035` standard errors and `FR-036` legacy envelope are reconciled by route compatibility mode.
- “Production grade” is quantified by NFRs, deployment assets and evidence tasks.
- Phase 2 JSON/domain mapping has no duplicate legacy encryption switch; protocol cache is named `responseCacheEnabled` in both layers.
- **Status: PASS**

## 6. Environment placeholders

The following are intentionally unresolved values, not requirement ambiguities:

- hostnames, credentials, namespaces, topics, CORS origins, trusted proxy ranges
- actual OAuth issuer/audience
- actual channel keys and legacy test vectors
- real cluster sizing and alert destinations

Production values must remain external configuration. The repository owner explicitly authorizes local-VM Nacos/Redis/Kafka addresses and development credentials in `application-real-infra.yml`; they are test-only and excluded from production assets.

## 7. Implement readiness gates

Before writing production code, Codex must verify:

- [x] Spec has testable user scenarios and requirements.
- [x] Clarifications resolve architecture/security choices.
- [x] Plan defines stack, boundaries, tests and deployment.
- [x] Tasks cover all requirements and order dependencies.
- [x] Contracts exist for config/admin/error formats.
- [x] Version compatibility is fixed and T001/T002 evidence exists; Codex does not repeat version selection.
- [x] `.specify/feature.json` pins the active feature directory and the project constitution is populated.
- [x] Non-critical cache/docs, platform, scan, long performance and full fault exercises are marked `[RELEASE]`.
- [x] No requirement asks Codex to preserve known insecure behavior.
- [x] `mvn -B -ntp clean verify` passed on 2026-08-29 with 44 tests, JaCoCo 88.77% line coverage,
  Spotless clean and SpotBugs 0 findings.
- [x] Phase 2 admission regressions cover package-private trusted issuance, fencing ownership,
  hard limits/URI, HMAC pseudonyms, the real-infra workstation default and explicit local/test
  isolation for ordinary verification.

## 8. Final recommendation

**GO for Phase 3**. Phase 2 admission remediation is complete for the explicitly reopened
T007、T011、T015、T016、T017、T018、T021 contracts. T022 remains the next unchecked task
and was intentionally not implemented. Phase 3 should proceed in five independently gated
slices: T022–T024, T025, T026–T027, T028–T029, T030–T032. Legacy compatibility still cannot
be certified without sanitized golden vectors; runtime/schema behavior remains unverified until
those Phase 3 tasks pass.
Execute later implementation, performance, deployment evidence and `$speckit-converge`
only in an explicitly authorized follow-up.
