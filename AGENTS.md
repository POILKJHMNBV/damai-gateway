# Codex Repository Instructions

## Source of truth

Before editing code, read in order:

1. `specs/001-production-grade-gateway/BASELINE-OVERRIDE.md`
2. `specs/001-production-grade-gateway/spec.md`
3. `specs/001-production-grade-gateway/clarify.md`
4. `specs/001-production-grade-gateway/plan.md`
5. `specs/001-production-grade-gateway/data-model.md`
6. `specs/001-production-grade-gateway/tasks.md`
7. `specs/001-production-grade-gateway/implementation-handoff.md`

The baseline override wins only for runtime and dependency versions. Functional requirements remain governed by the existing specs.

## Fixed build baseline

- Java 17 only.
- Spring Boot 3.3.0.
- Spring Cloud 2023.0.2.
- Spring Cloud Alibaba 2023.0.1.0.
- Maven 3.8.4 or newer in the 3.x line, using the host `mvn` command.
- Do not upgrade or downgrade these versions unless the user explicitly changes the baseline.

## Required commands

- All platforms: `mvn -B -ntp clean verify`

Run `clean verify` after every coherent task slice. Never report completion when it fails.

## Spec Kit checklist compatibility

- Before modifying any Spec Kit-managed document, read the relevant `SKILL.md` completely.
- `specs/*/checklists/` may contain only pre-implementation requirement-quality gates.
- Do not place `ACC###` items, per-slice acceptance records or execution-time templates in `checklists/`.
- Dynamic acceptance evidence must use the status table in `implementation-handoff.md`; do not copy dynamic checkboxes from `requirements.md`.
- Governance items added to `requirements.md` must remain `[x]`; never create an execution-time unchecked item that can block `speckit-implement`.
- After changing governance documents, run the checklist compatibility check with `mvn -B -ntp -Dtest=SpecKitChecklistGovernanceContractTest test`, followed by the repository's required verification command.

## Scope discipline

- Implement only task IDs explicitly requested by the user.
- Do not implement adjacent features “for completeness.”
- Keep each change reviewable and reversible.
- Do not commit, push, rewrite Git history or change remote configuration unless explicitly asked.
- Preserve existing specs and update task evidence when behavior changes.

## Delivery gates and contract execution modes

Apply these gates to every implementation or defect-fix slice. A passing build is necessary but is not acceptance evidence by itself.

### Gate 1: Definition of Ready

Before editing production code, record the complete review chain:

`requirement → provider → consumer → port/type → persistence point → linearization point → failure sequence → test level → task ID → blocker`

- Confirm the exact task IDs authorized by the user and the dependency order from `tasks.md`.
- Identify every affected provider, consumer, port/type, persistence point and production linearization point.
- Enumerate relevant success and failure sequences, including crash, retry, concurrency, expiry, cancellation and restart windows where applicable.
- Select the narrowest test level that can prove each complete sequence, including required real-component evidence.
- Verify that existing contracts and ports can represent every required state, transition and recovery outcome.
- If a contract is missing, contradictory or unimplementable, stop before production edits and report the blocker. Do not silently alter an adjacent task or contract.

### Gate 1A: Contract Composability

Immediately after Definition of Ready, prove every affected provider → consumer boundary is composable:

- The provider's legal output set is a subset of the consumer's accepted input set; or a total, safe and deterministic transformation exists.
- Record a field matrix for every affected edge:
  `Field → provider validation/normalization → consumer acceptance → transformation → information loss → failure owner → boundary vectors → test`.
- Information loss must be explicit and must not discard facts needed for recovery, security, audit or externally observable correctness.

Classify each boundary failure as exactly one of:

- `INPUT_VALIDATION_FAILURE`
- `FACT/INTERNAL_MAPPING_FAILURE`
- `APPLICATION_PORT_FAILURE`
- `OUTBOUND_ADMISSION_FAILURE`
- `EXTERNAL_DELIVERY_FAILURE`

Fact construction, protocol mapping and internal-model incompatibility failures must not be classified as outbound admission or external delivery failures.
These labels are a governance evidence classification and do not rename production decision or metric codes. Map each runtime code to exactly one category at the recorded boundary and linearization point.

### High-risk contract triggers

Any one of the following requires cross-task contract closure before candidate implementation:

- adding or changing an application port;
- adding a provider → consumer connection;
- adding a consumer regex, enum, length or format constraint;
- identifier, checksum, canonicalization, serialization or fingerprint transformation;
- persistence, restart, TTL, fencing or linearization behavior;
- security, audit, identity or cryptography behavior.

### Execution modes

- An ordinary task with no cross-task contract change follows:
  `candidate implementation → fresh-session independent acceptance`.
- A task that hits any high-risk contract trigger follows:
  `contract closure → fresh-session independent contract acceptance → candidate implementation → fresh-session independent implementation acceptance`.
- Independent acceptance must reconstruct evidence from source requirements without implementation-session assumptions or reliance on existing `[x]` marks.

### Gate 2: Failure-Sequence-First Tests

- Derive tests from complete failure sequences, not only from class responsibilities or happy paths.
- Cross-task invariants require an end-to-end failure-sequence test spanning the actual provider and consumer boundary. Separate provider and consumer unit tests do not prove the combined invariant.
- Place assertions at the production linearization point and at externally observable outcomes.
- Do not treat mocks or fakes as evidence for real Nacos, Redis or Kafka protocol, atomicity, persistence or failure semantics.

### Gate 3: Evidence Mapping

For every acceptance invariant, record this mapping in task evidence:

`requirement/invariant → failure sequence → production linearization point → test method → executed report`

- Name concrete test methods and their executed Surefire/Failsafe or dedicated gate reports.
- Record the exact command and result for ordinary and, when required, real-infrastructure verification.
- `mvn -B -ntp clean verify` proves only that the tests it executed passed; it does not prove that required acceptance coverage exists.

### Gate 4: Independent Acceptance Review

- After implementation and verification, review the slice again from the source requirements without relying on the implementer's assumptions.
- Ignore existing `[x]` marks while reviewing. Reconstruct the complete review chain and compare it with production code, tests and executed reports.
- Classify findings as CRITICAL, HIGH, MEDIUM or LOW. Any CRITICAL or HIGH finding blocks completion.
- Within the explicitly authorized task IDs, correct implementation defects and rerun all affected gates.
- Stop and report contract gaps, contradictions, unimplementable ports, adjacent-task changes, baseline changes or other scope expansion. These require explicit authorization and must not be silently repaired.

### Completion rule

A task may be changed to `[x]` only when all of the following are true:

- authorized production implementation is complete;
- complete failure-sequence tests pass;
- `mvn -B -ntp clean verify` passes;
- any required `mvn -B -ntp verify -Preal-infra` evidence passes and reports each component separately;
- spec, clarify, plan, data model, contracts, tasks and implementation evidence remain consistent;
- the independent acceptance review has no unresolved CRITICAL or HIGH blocker.

A pre-existing `[x]` is only a recorded claim and never substitutes for independent acceptance evidence.

## Chinese comment requirements

- 新增或修改生产代码时，必须补充与代码复杂度匹配的中文注释；提交验证前由 Codex 自查注释是否仍与实现一致。
- 类、接口、枚举、record 等领域/应用类型必须有中文类注释，说明职责、边界以及重要的不变量或安全含义。
- 字段、record 组件、枚举常量必须用中文说明业务语义；涉及时间、容量、比例、状态码等值时，同时说明单位、范围或默认值。record 组件可统一使用类型 Javadoc 的 `@param` 说明。
- public/protected 方法以及承担业务规则的 package-private/private 方法必须有中文方法注释，按需说明入参、返回值、异常和副作用；纯委托、显而易见的访问器或 Java 重写样板无需重复解释。
- 方法中的鉴权、验签、脱敏、重试、流式处理、资源释放、失败模式和边界校验等关键业务分支，必须添加中文逻辑注释，重点解释约束原因和失败后果，不逐行翻译代码。
- 注释不得包含 Token、Cookie、nonce、密钥、明文请求体、生产地址或个人数据；不得用注释掩盖不清晰实现，也不得保留与代码不一致的说明。

## Architecture

Dependency direction:

`interfaces -> application -> domain`

`infrastructure -> application/domain ports`

Rules:

- `domain` is pure Java and must not import Spring, Reactor, Gateway, Redis, Kafka, Nacos or HTTP classes.
- `application` may depend on domain, but not on adapter implementations.
- `interfaces` contains inbound WebFlux/Gateway/management adapters only.
- `infrastructure` contains outbound adapters only.
- Gateway filters must be small, single-purpose and explicitly ordered.
- Do not create fake aggregates or repositories merely to imitate DDD.
- Do not place domain behavior in controllers, filters, configuration classes or Redis scripts.

## Reactive safety

Forbidden in request paths:

- `block()`, `blockOptional()`, `toFuture().get()`, `Future.get()`.
- `Thread.sleep()`.
- `RestTemplate`, blocking OpenFeign, Jedis or synchronous Redis templates.
- Unbounded queues, caches, retry loops or executor pools.
- Request state in `ThreadLocal` or MDC as the source of truth.
- Full aggregation of streaming, SSE, WebSocket or file responses.

Use Reactor cancellation/finalization semantics for resource release. Any CPU-heavy cryptography must have explicit limits and scheduler decisions backed by tests.

## Security

- Default deny.
- Never accept a client-controlled header that disables authentication, signature checks or authorization.
- Strip external internal-identity headers before creating trusted downstream headers.
- Do not log tokens, cookies, nonces, secrets, keys, request bodies or unredacted personal data.
- No production credentials, production-private URLs or production secret defaults in Git. The repository owner explicitly permits local-VM development addresses and credentials in `application-real-infra.yml`; never reuse them in production profiles or deployment assets.
- Nacos discovery locator must remain disabled; only explicit approved routes may be public.
- Retry non-idempotent requests only when the route explicitly allows it and an idempotency key is required.

## Gateway boundary

- This repository is an HTTP API gateway, not a BFF and not a Dubbo proxy.
- Do not add Dubbo, OpenFeign, JDBC, JPA, MyBatis or business-service API dependencies.
- Do not orchestrate order, inventory, payment or ticketing business workflows in the gateway.
- Request-time remote lookups must be justified by the spec; prefer immutable local snapshots refreshed asynchronously.

## Testing

### Workstation real infrastructure

- The tracked `application-real-infra.yml` contains the repository owner's local-VM Nacos, Redis and Kafka defaults so Codex can start and test without recreating environment variables.
- The repository owner requires `application.yml` to default to `real-infra` for workstation development. Ordinary build tests MUST explicitly select `local` or `test` and remain independent of external infrastructure.
- Treat those defaults as development-only. Environment variables may override them; production profiles and deployment assets must use Secret references.
- `mvn -B -ntp clean verify` must remain independent of external infrastructure.
- When Nacos, Redis or Kafka real protocol, atomicity, persistence or failure semantics are in scope, run `mvn -B -ntp verify -Preal-infra` with `application-real-infra.yml` against the repository owner's local-VM components; report each component's result separately.
- Docker and Testcontainers are optional alternatives for real-component integration tests in this repository, not completion prerequisites when the configured local-VM components are available.
- Real-component tests must use a unique namespace, key prefix, data ID or topic per run and clean up only resources created by that run. Never use `FLUSHDB`/`FLUSHALL`, overwrite shared Nacos configuration or delete Kafka topics not created by the test.

Every behavior change requires the narrowest useful test:

- Domain policy: unit test.
- Filter/handler: `WebTestClient` test.
- Adapter: integration test; infrastructure adapters that require real Nacos, Redis or Kafka semantics use the `real-infra` local-VM components by default, with Testcontainers only as an optional alternative.
- Package/dependency change: ArchUnit rule.
- Legacy protocol: golden test vector.
- Filter ordering: explicit order test.
- Blocking risk: BlockHound or equivalent evidence.

Do not lower assertions, disable tests or exclude coverage merely to make the build pass.
