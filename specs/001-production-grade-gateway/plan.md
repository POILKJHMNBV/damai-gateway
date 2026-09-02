# Implementation Plan: Production-Grade Damai API Gateway

**Branch**: `001-production-grade-gateway` | **Date**: 2026-08-25 | **Spec**: `spec.md`

## 1. Summary

从零实现一个单一部署、响应式、策略驱动的生产级 API Gateway。Spring Cloud Gateway 负责路由代理；DDD-lite 领域模型负责访问安全、流量治理、灰度发布和审计决策；所有 Redis、Kafka、Nacos、WebClient、密码学和 WebFlux 代码位于适配器层。通过版本化策略包和不可变快照实现动态配置，通过标准 JWT + 旧 Token 适配器实现兼容，通过非阻塞 Redis Lua、Resilience4j 和稳定哈希实现高并发治理。

## 2. Technical Context

- **Language**: Java 17 (`--release 17`)
- **Build**: Host Maven 3.8.4–3.x, Maven Enforcer
- **Framework**: Spring Boot 3.3.0, Spring Cloud 2023.0.2, Spring Cloud Gateway Server WebFlux
- **Discovery/Config**: Spring Cloud Alibaba 2023.0.1.0 with Nacos; static fallback
- **Security**: Spring Security Reactive OAuth2 Resource Server, Nimbus JWT, route policy authorization
- **State**: Redis reactive client, Caffeine bounded local cache
- **Events**: Kafka reactive/non-blocking producer integration
- **Resilience**: Spring Cloud CircuitBreaker + Resilience4j Reactor
- **Observability**: Micrometer, Prometheus, Micrometer Tracing/OpenTelemetry OTLP, structured JSON logs
- **Testing**: JUnit 5, Reactor Test, WebTestClient, ArchUnit, `real-infra` 本地虚拟机真实组件集成测试，WireMock/MockWebServer, k6/Gatling；Testcontainers 仅为可选替代，不是本工作站完成真实组件测试的前提
- **Deployment**: OCI container, Kubernetes + Helm
- **Project type**: Standalone web service, single deployable artifact

### 2.1 Fixed version baseline

T001/T002 已完成并由 `BASELINE-OVERRIDE.md` 与
`docs/adr/ADR-001-version-baseline.md` 固定。后续 Codex 不再重新选择版本；只有
用户明确修改基线或 POM/BOM 发生变化时才重跑版本准入。任何情况下都禁止使用
SNAPSHOT、手工覆盖不兼容大版本或关闭 compatibility verifier 来绕过问题。

## 3. Constitution/quality gates

- Security first, fail-closed for sensitive routes.
- No blocking work on Netty Event Loop.
- No ordinary ThreadLocal request state.
- Route behavior is policy driven and testable.
- Every bounded resource has explicit size/time limit.
- No secret/body/token logging.
- Correct HTTP status by default.
- Incremental phase completion; each coherent task slice runs `mvn -B -ntp clean verify`.
- Domain remains framework-free.
- Production readiness requires load/failure/deployment evidence, not only unit tests.
- JaCoCo `check` 在普通 verify 中强制生产代码行覆盖率不低于 85%；安全关键分支 95% 在对应功能 slice 和最终发布门禁增量核验。

## 4. Architecture

```mermaid
flowchart LR
    Client --> Edge[CDN/WAF/Ingress]
    Edge --> Gateway
    Gateway --> Services[Downstream Services]
    Gateway --> Redis
    Gateway --> Nacos
    Gateway --> IdP[OAuth2/OIDC IdP]
    Gateway --> Credential[Channel Credential Service]
    Gateway --> Kafka
    Gateway --> OTEL[OTLP Collector]
```

### 4.1 Package structure

```text
src/main/java/com/damai/gateway/
├── bootstrap/
│   ├── GatewayApplication.java
│   └── config/
├── domain/
│   ├── access/
│   ├── traffic/
│   ├── routing/
│   ├── release/
│   └── audit/
├── application/
│   ├── port/
│   │   ├── in/
│   │   │   ├── routing/
│   │   │   ├── access/
│   │   │   ├── traffic/
│   │   │   ├── release/
│   │   │   └── audit/
│   │   └── out/
│   └── service/        # 具体应用服务与包内可信协作类型
│       └── routing/    # 策略校验/激活实现、内部可信文档与内部命令
├── interfaces/
│   ├── config/       # Nacos/local 来源事件入站 adapter，调用 application use case
│   ├── filter/
│   ├── handler/
│   ├── admin/
│   └── mapper/
└── infrastructure/
    ├── nacos/
    ├── local/         # classpath/local 静态运维 source，不承载 LKG 持久化
    ├── redis/
    ├── kafka/
    ├── oauth/
    ├── crypto/
    ├── http/
    ├── cache/
    ├── resilience/
    ├── observability/
    └── persistence/
```

### 4.2 Dependency direction

```text
interfaces -> application -> domain
infrastructure -> application/domain ports
bootstrap wires all components
```

ArchUnit 必须阻止 `domain` 导入 Spring、Reactor、Redis、Kafka、Nacos 和 WebClient；允许 application 返回领域结果或 `CompletionStage`/自定义 async port，不直接携带 WebFlux request types。实际响应式组合主要在 interfaces/infrastructure。

## 5. Request processing pipeline

Filter 顺序必须用常量和架构测试固定：

1. `RequestIdAndTraceFilter`
2. `TrustedProxyAndHeaderSanitizationFilter`
3. `CorsAndPreflight`（尽量使用框架配置）
4. `RequestBoundaryFilter`（URI/Header/Body size、Content-Type）
5. `RoutePolicyResolutionFilter`
6. `ChannelContextFilter`
7. `ReplayProtectionFilter`
8. `RequestSignatureFilter`
9. `RequestDecryptionFilter`（仅允许的非流式路由）
10. Spring Security Authentication/Authorization
11. `TrafficGovernanceFilter`
12. `CanaryRoutingFilter`
13. `TrustedIdentityPropagationFilter`
14. Gateway route filters: timeout/circuit breaker/retry/cache
15. `ResponseEncryptionFilter`（仅显式安全场景）
16. `SecurityHeadersFilter`
17. `AccessLogAndMetricsFilter`
18. `AuditEventFilter`

注意：响应后处理按 Reactor 链逆序执行；实现必须通过测试确认真正顺序。

## 6. Routing and policy design

- 使用 `RoutePolicyBundle` 作为控制面输入，不直接把任意 Nacos 文本映射为在线 RouteDefinition。
- 校验分为：JSON Schema、字段、引用、路由冲突、危险 URI、协议冲突、安全默认、重试安全和性能限制。
- 外部 JSON contract 与领域模型一一对应：JSON 的 `*Millis` 映射为领域 `Duration`；`LegacyCompatibility` 只承载 `legacyErrorEnvelope`、`legacyIdentityHeaders`、`forceHttp200Errors`，加密只从 `SecurityPolicy` 的 request/response 两个方向读取。
- 公开校验入站端口接收有界原始 JSON 候选并只返回安全 `ValidationResult`；外部发布入站端口同样接收 raw JSON 与幂等键。`application.service.routing` 内部完整执行 schema、语义和 JCS/checksum 校验并按 path/code/message 收集全部违规；无违规时才在同包签发 package-private `ValidatedRoutePolicyDocument` 并创建 package-private 激活命令。公开端口不得暴露或接受可信文档、普通 `RoutePolicyBundle` 或内部激活命令。
- checksum 使用去除顶层 checksum 后的 RFC 8785/JCS UTF-8 canonical JSON；不物化 schema 默认值，数组顺序保留，摘要为小写 SHA-256。
- 版本使用 SemVer 2.0.0 precedence；T025 在应用编排中处理 admission 结果：正常发布必须高于持久化历史最高 precedence，precedence 相等（含仅 build metadata 不同）时只有同 checksum 才幂等；回滚必须显式指定匹配的可信历史快照且不降低历史版本水位。
- T025 负责 `RoutePolicyPublicationUseCase` 的 PUBLISH/ROLLBACK 编排、幂等、完整校验、SemVer admission、`GatewayRuntimeSnapshot` 与进程内 `AtomicReference`；其测试只使用 fake `RuntimeSnapshotStore`。T028 才提供真实 `RuntimeSnapshotStore` 与真实 `PolicyActivationIdempotencyStore` adapter，并负责原子提交、历史/LKG/最高水位、单调 revision、retention、损坏检测和重启恢复。
- `RuntimeSnapshotStore.commitPublication`/`commitRollback` 的原子提交是唯一线性化点，二者返回持久化 revision 和最终 active document，并共用同一单调 revision。应用层只能从该提交结果构造不可变 `GatewayRuntimeSnapshot`；`AtomicReference` 仅接受 revision 严格更高的候选，不按 SemVer 判定回滚覆盖，也不在提交前切换。
- 若持久化提交成功而幂等 `complete` 失败，应用服务不得 `release` claim；重试必须与持久化提交/活动状态对账后恢复，或命中同一幂等提交结果。只有提交前且无持久化副作用的瞬时失败才可安全释放。
- 成功幂等完成记录必须显式保存同一次提交的 `ActivationCommitReference`。T025 在 application
  内只生成一次 reference，并把同一 reference 传给快照原子提交与 `complete`；T028 只保存、
  校验和按传入 reference 查找 receipt，不得重复推导 application 私有 reference。幂等完成
  写入必须在一次原子操作中保证对应 receipt 的过期时间不早于完成记录的过期时间；无法满足
  时不得报告完成，且已发生快照提交时不得 release claim。
- `RoutePolicyPublicationUseCase` 返回带判别状态的应用结果：`IN_PROGRESS` 不携带终态 outcome/revision/`completedAt`，`COMPLETED` 才携带终态。`ACTIVATED`、`ROLLED_BACK`、`UNCHANGED` 必须携带持久化 revision，`StoredActivationResult` 保存该 revision 以保证重放一致。
- 每次成功或幂等快照提交必须在同一事务保存 commit receipt：不透明 `ActivationCommitReference`、原 outcome、revision、最终 document 与持久化 `committedAt`。receipt 即使在 active 被后续提交推进后仍可读取；TTL 不短于 activation completed TTL，并有有限正容量上限。冲突不携带 snapshot，也不伪造 receipt。
- 操作指纹使用固定 V1 domain 与逐字段 4-byte unsigned big-endian 长度前缀。PUBLISH 帧包含模式和精确 raw UTF-8 JSON；ROLLBACK 帧包含模式、严格 version 与 lowercase checksum；整帧 SHA-256，禁止字符串直接拼接。
- `GatewayRuntimeSnapshot` 位于 application model；只读查询端口返回 `Optional`，未初始化不构造默认策略。每个请求只在开始时读取一次 snapshot 对象，并贯穿整个请求，避免处理中途混用 revision。
- application 暴露 `GatewayRuntimeSnapshotRecoveryUseCase` 启动恢复入站用例。实现读取
  `RuntimeSnapshotStore.loadLastKnownGood()`，以精确 raw JSON 重新执行完整校验，按持久化
  revision 更新 T025 持有的同一个 application snapshot；空、不可用、非法或不高于当前
  revision 的结果不替换当前对象。恢复不提交 revision、不写 receipt、不创建或完成激活幂等
  记录；T029 生命周期协调器只依赖该 `port.in` 用例，interfaces 不依赖 `port.out`。
- 由 T028 管理独立的本地完整性校验 LKG 启动灾备镜像，带 checksum；启动时 Nacos/Redis 不可用可按受限恢复策略加载；T027 的静态 source 不写入该镜像。
- Discovery Locator 默认关闭；路由只来自已验证 bundle。

### 6.5 T030 route runtime contract and blocker

`contracts/t030-route-runtime-contract.md` 是 T030 的运行时契约。当前 contract closure 为
BLOCKED：`GatewayRoutePolicy.paths`/schema 只证明以 `/` 开头，不能证明其全部输出可由
Spring 6.1.8 `PathPatternParser` 解析；并且 T025 snapshot CAS 没有携带 revision 的
framework-neutral 安装通知。必须由用户显式重新授权 T023（必要时 T022 schema/vector）和
T025 的最小前置修复后，先做 fresh-session independent contract acceptance，再进入候选实现。

解阻后的设计固定为：`interfaces.routing` 的 `RouteDefinitionLocator` 每张完整表只读取一次
`GatewayRuntimeSnapshotQuery`；仅映射 enabled route，一条 policy 对应一条 definition，多 path
置于同一 Path predicate，methods 固定顺序且空集合展开七种安全方法，StripPrefix 仅正数生成，
empty/all-disabled 输出空表。若新增 application outbound notification port，接口位于
`application.port.out`，实现和刷新协调器位于 `infrastructure.gateway`；application/domain 不
依赖 Spring Gateway 类型。

刷新只发布 non-scoped `RefreshRoutesEvent`。协调器只允许一个 in-flight refresh，并把并发通知
合并到最高 revision；成功 `RefreshRoutesResultEvent` 后推进 Spring route-cache 可见 revision，
失败保持旧完整表。T025 持久化提交/application snapshot CAS 与 `CachingRouteLocator` 完整 cache
entry swap 是不同线性化事实。T031 只提供旧路径配置示例，T032 在 T030/T031 后最后执行；固定
顺序为 `T025 → T028 → T029 → T030 → T031 → T032`。T030 不验证 Nacos/Redis/Kafka 真实语义，
real-infra 为 N/A。

### 6.3 Phase 3 ownership boundaries

- `T026` 的 `infrastructure.nacos.NacosRoutePolicySource` 是只读 source adapter，只返回有界 raw JSON；不构造 domain、不调用 `RoutePolicyPublicationUseCase`、不修改 runtime snapshot。Nacos 配置变更的入站 adapter 放在 `interfaces.config`，由 T029 负责把事件交给发布用例。
- `T027` 的 `infrastructure.local` classpath/local source 只读取运维配置提供的静态 raw JSON。它使用与 T028 的持久化 LKG 镜像不同的文件/目录，不能写回该镜像，也不负责 runtime snapshot、历史或幂等状态恢复。
- `T028` 同时提供真实 `RuntimeSnapshotStore` 与真实 `PolicyActivationIdempotencyStore` adapter，只实现端口持久化语义。Redis 是集群共享 revision、历史、最高水位、receipt 和激活幂等状态的权威原子存储；本地完整性校验文件仅是独立的 LKG 启动灾备镜像，不是第二线性化点。T028 不重新实现 T025 的校验、admission、编排、幂等流程或进程内快照切换。
- `T029` 只连接 Nacos/local 来源事件、`RoutePolicyPublicationUseCase` 和失败指标/结构化日志/审计事件；失败或非法更新继续使用旧 snapshot。T029 不重新实现 source、校验器或 persistence。
- T029 只能通过 `AuditRecordingUseCase` 记录审计；`interfaces.config` 不得依赖
  `AuditEventPublisher`。application 的 `AuditRecordingService` 将判别式 `AuditFact` 一次性提交
  到有界 `tryPublish` 出口。T080 缺席时使用立即返回 `OUTLET_UNAVAILABLE` 的 provider；服务
  不缓存、不重试、不等待 Kafka。T029 根据结果写低基数 `auditRecordingStatus` 指标和安全日志，
  不递归审计出口失败。
- 控制面事实使用独立 `ControlPlaneAuditEvent`，不含 traceId/requestId/routeId/HTTP status/
  latency/request policyVersion；允许字段仅为有界 operation/outcome、安全 sourceReference/sequence、
  真实可读 configVersion/checksum 和持久化 revision。原始 sourceId 不是指标 tag，也不进入审计事实；raw JSON、地址、
  凭据和 checksum 之外的配置内容不进入日志或审计。
- T029 将合法来源事件的 exact sourceId 映射为 `ControlPlaneAuditSourceReference`：固定 domain 为
  `damai.gateway.route-policy.audit-source-reference.v1`，按 `[domain, exactSourceId]` 逐字段使用
  4-byte unsigned big-endian 长度和精确 UTF-8 字节计算 lowercase SHA-256，外部值为
  `source:v1:<64 位小写摘要>`；该映射覆盖既有 1～256 sourceId 值域，不收窄 `/`、`@` 或 Unicode。
  事实映射失败只记 `FACT_MAPPING_FAILURE`，不调用审计出口或改变发布结果；出口异常/null/无效结果才记
  `OUTLET_FAILURE`。
- T029 对 `AVAILABLE` source event 生成发布幂等键，固定 domain 为
  `damai.gateway.route-policy.source-event.v1`，帧字段严格为 `[domain, sourceId, exactRawJson]`。
  每个字段用精确 UTF-8 字节加 4-byte unsigned big-endian 长度前缀编码，整帧 SHA-256 输出小写
  十六进制键；sequence 只用于诊断，不进入键。相同 sourceId 与精确原文跨重启必须得到相同
  键；无候选状态不生成发布键。
- 普通 `mvn -B -ntp clean verify` 必须显式使用 `local`/`test` 并保持外部基础设施无关；需要证明 Nacos、Redis、Kafka 真实协议、原子性、持久化或故障语义的基础设施 slice，必须另行运行 `mvn -B -ntp verify -Preal-infra`，通过 `application-real-infra.yml` 连接仓库所有者的本地虚拟机组件。Docker/Testcontainers 仅为可选替代，不是完成门禁。真实组件测试必须使用唯一 namespace/key prefix/dataId/topic，只清理自身创建的数据并分别报告组件结果，禁止清空共享 Redis、覆盖共享 Nacos 配置或删除共享 topic。

### 6.4 Phase 3 provider → consumer contract matrix

| Contract | Provider / owner | Consumer | Required invariant | Planned task boundary |
|---|---|---|---|---|
| `ActivationCommitReference` association | T025 application publication service generates one opaque reference per activation attempt | `RuntimeSnapshotStore` commit/receipt lookup and `PolicyActivationIdempotencyStore.complete` | The same reference is passed to both stores; successful `StoredActivationResult` carries it; T028 never derives or parses it | T025 application orchestration; T028 persistence only |
| Receipt coverage at completion | T025 supplies bounded `ActivationCommitReceiptPolicy` and the reference-bearing result | T028 shared atomic persistence for receipt + idempotency completion | Completion atomically writes the success record and ensures `receiptExpiresAt >= completionRecordExpiresAt`; failure after durable commit never releases claim | T017/T025/T028 contract and implementation evidence |
| Startup recovery inbound use case | T025 application service owns `GatewayRuntimeSnapshotRecoveryUseCase` and the existing snapshot holder | T029 lifecycle coordinator invokes `application.port.in` only | Load LKG, rerun full validation, replace the same snapshot only by persisted revision; no new revision/receipt/idempotency record | Application recovery contract before T029; T029 lifecycle wiring |
| `RoutePolicySourceEvent` raw event | T026 Nacos source and T027 local source emit bounded `sourceId`, `sequence`, status and exact raw candidate | T029 config ingress/lifecycle coordinator | Source adapters do not validate, publish, or calculate activation keys; `sequence` is diagnostic only | T026/T027 providers; T029 consumer |
| T029 source-event idempotency key V1 | T029 application-facing coordinator computes `SHA-256(frame(domain, sourceId, exactRawJson))` | `RoutePolicyPublicationUseCase` as the activation idempotency key input | Fixed domain, UTF-8 exact bytes, 4-byte unsigned big-endian length framing; stable across restart; sequence excluded | T029 definition and T032 vector tests |
| Control-plane audit fact | domain `ControlPlaneAuditEvent` supplies a request-independent discriminant and typed `ControlPlaneAuditSourceReference` | T029 maps sourceId and constructs it; `AuditRecordingUseCase` accepts it; T080 serializes it | No fabricated HTTP/request fields; sourceId mapping is total over the existing 1–256 value domain; fixed event/decision/outcome mapping; raw sourceId absent from fact | T029 blocker remediation; T029 observation mapping |
| Bounded audit admission | application `AuditRecordingService` provides `AuditRecordingUseCase` | T029 interfaces consumer; T080 `AuditEventPublisher` provider when installed | Fact mapping failure is `FACT_MAPPING_FAILURE` before outlet invocation; missing outlet fails immediately; one non-blocking bounded try, no retry/cache; outlet statuses remain accepted/unavailable/saturated/failure | T029 application boundary; T080 Kafka transport |

### 6.1 Phase 2 contract closure

Phase 2 已完成。严格 SemVer 2.0.0 由领域值对象和 schema 共同执行，数字
prerelease 标识（例如 `01`）拒绝；checksum 只能是输入本身的小写 64 位 SHA-256
十六进制，不做大小写修正。外部 PUBLISH 请求携带有界原始 JSON，完整校验后签发
`ValidatedRoutePolicyDocument`；内部 `ActivateRoutePolicyCommand` 的 PUBLISH 只携带
该可信产物。ROLLBACK 只含目标 version、checksum 和幂等键，应用必须从
`RuntimeSnapshotStore` 精确加载原始 JSON 并走同一校验管线后激活。
`ReleaseTarget.versionLabel` 可选，traffic/canary map key 必须
等于对象内部 `policyId`，CONNECT/TRACE 无批准的内部场景而默认拒绝。

`RuntimeSnapshotStore` 仅定义纯 Java `CompletionStage` 端口：加载 LKG、按
version+checksum 精确加载保留原貌的历史 JSON、以单一原子操作提交有限历史/LKG/
最高水位/活动指针，以及提交不降低水位的显式回滚；它不接收或反序列化
`RoutePolicyBundle`。PUBLISH/ROLLBACK 共用持久化单调 revision；两个提交都返回 revision
与最终 active document，成为唯一线性化点。revisioned active snapshot 与同事务 commit
receipt 都保存持久化 `committedAt`；receipt 通过不透明 `ActivationCommitReference` 恢复原提交，
其 TTL 不短于 activation completed TTL 且条目数有界。
`PolicyActivationIdempotencyStore` 原子绑定幂等键与精确请求指纹，表达并发 claim、
完成重放、载荷冲突与仅限无副作用失败的安全释放，并以有限租约、TTL 和条目上限约束
状态。每次 claim/reclaim 返回新的 fencing token，complete/release 必须同时匹配键、
指纹和 token，租约过期的旧 owner 不得覆盖新 owner。`ValidatedRoutePolicyDocument`
的构造器和签发方法均保持包内可见。审计主体/IP 只使用版本化 HMAC-SHA-256 伪名
值对象；`application.yml` 按仓库所有者要求默认 real-infra，普通构建测试显式使用
local/test 并保持外部基础设施无关，生产显式使用 prod。统一资源硬上限以
spec 表、`DomainLimits` 和 schema 三方对齐。本阶段不实现任何 adapter。

### 6.2 Phase 3 implementation slices

Phase 3 按可独立验证的依赖切片推进，不跨片顺手实现：T022–T024 完成 schema format
assertion、raw JSON 映射/语义和 JCS checksum；T025 使用 fake store 完成 PUBLISH/ROLLBACK
应用编排、`IN_PROGRESS`/终态判别、成功 revision/幂等重放、V1 长度前缀指纹、commit receipt
恢复、revision 门控的 application snapshot 与单次请求读取；T026 只实现
`infrastructure.nacos.NacosRoutePolicySource` 的有界 raw JSON source；T027 只实现独立的
classpath/local 静态运维 source；T028 同时实现真实 `RuntimeSnapshotStore` 与
`PolicyActivationIdempotencyStore` adapter 的 Redis 权威原子持久化、共享 revision/
`committedAt`、历史/LKG/水位、receipt retention/容量、损坏检测和重启恢复；T029 在
`interfaces.config` 连接来源事件与 `RoutePolicyPublicationUseCase`，并接入失败指标、日志
和审计，不重新实现 source、校验器或 persistence。
T030–T032 最后按 T030 显式 RouteDefinition/route-cache 刷新、T031 旧路径配置示例、T032 最终
跨任务集成证据的顺序执行；当前 T030 受 6.5 所述 HIGH blocker 阻塞。
每片均以 `mvn -B -ntp clean verify` 通过为停止条件。

## 7. Authentication and authorization

### JWT path

- `issuer-uri`/JWK；验证 `iss`, `aud`, `exp`, `nbf`。
- claim → principal/scopes/roles 映射器可配置。
- 公共路由仍经过 Header 清理、边界检查和流量治理。

### Legacy path

- 独立 `LegacySessionAuthenticator` port。
- Token 解码/校验、Redis session 查找全部非阻塞。
- 仅 `LEGACY_SESSION` 或 `JWT_OR_LEGACY` 路由启用。
- 记录 legacy 使用指标，便于下线。

### Downstream identity

- 删除客户端所有内部身份 Header。
- 重新设置 `X-Internal-User-Id`, `X-Internal-Channel-Id`, `X-Internal-Scopes`, `X-Request-Id`。
- 使用内部 HMAC/JWT 或 TokenRelay 保护身份上下文；密钥来自 Secret Provider。
- 通过 NetworkPolicy 阻止客户端绕过网关直连服务。

认证策略没有无参构造或 PUBLIC 隐式默认；所有路由必须通过 JSON contract 显式绑定一个 `authenticationMode`。

## 8. Channel security and crypto

- `ChannelCredentialProvider`: Caffeine L1 → Redis L2 → WebClient credential service L3。
- 使用 single-flight 避免缓存击穿，所有 cache/timeout/bulkhead 有边界。
- `CanonicalRequestBuilder` 独立单元测试，规范 query 排序、header 选择、路径编码和 body digest。
- nonce Redis 原子占用；key 使用 channel + credential version + nonce hash。
- V2 envelope：AES-GCM，随机 IV，AAD 包含 route/channel/timestamp/nonce，wrapped key 使用 RSA-OAEP。
- Legacy V1 放在独立 adapter，不与 V2 分支交织。
- RSA/AES CPU 密集工作使用受控 bounded scheduler；通过压测决定并发上限。

## 9. Traffic governance

- `TrafficPolicyEvaluator` 构建一个或多个限制 key。
- `RedisLuaRateLimitEngine` 单次或受控批量脚本原子判断。
- 支持 token bucket + multi-window quotas。
- `LOCAL_FALLBACK` 使用每实例 Caffeine/原子 token bucket，仅作为降级，不声称全局精确。
- Reactor Bulkhead 不调用阻塞式 `Semaphore.acquire()`。
- 黑白名单从策略快照/Redis 获取；审计异步发布。

## 10. Resilience

- Netty connect/read/response timeout 使用全局 default + route metadata。
- CircuitBreaker 按 route/policy 命名，避免高基数实例名。
- Retry 默认只 GET/HEAD/OPTIONS，最大 1–2 次，总预算受响应超时约束。
- 对带 Body 请求重试前必须评估内存；默认禁止。
- fallback 只返回受控 Problem Details，不把下游异常文本传给客户端。

## 11. Gray release

- `CanaryPolicyEvaluator` 优先白名单，再百分比。
- 稳定 hash 输入为选定 identity + policy salt + routeId。
- 输出 `ReleaseTarget`，由自定义 `ServiceInstanceListSupplier`/LoadBalancer metadata 过滤实例。
- 不在 ThreadLocal 存储 exchange；使用 attributes/Context。

## 12. Error handling

- 使用统一 `GatewayProblemDetailFactory`。
- 400 参数/协议，401 未认证，403 验签/权限，404 无路由，409 重放/冲突，413 Body 过大，415 Content-Type，429 限流，502 下游协议，503 熔断/依赖不可用，504 超时。
- route `legacyErrorEnvelope=true` 时在最终边界转换为旧 JSON，但 HTTP status 是否保留由显式兼容项决定；默认保留标准 status。

## 13. Observability

- Gateway 内置 `spring.cloud.gateway.requests` 指标。
- 自定义指标：access decision、signature failure、replay、rate limit、bulkhead、config refresh、credential cache、audit publish、legacy usage。
- routeId/policyId/decisionCode 为允许标签；userId/IP/raw path 禁止成为默认标签。
- JSON access log 采样，错误请求 100% 记录，成功请求可采样。
- OTLP span 增加 routeId/policyVersion，不增加敏感值。

## 14. Management and docs

- Management server 独立端口；仅 health/readiness/liveness/prometheus/info。
- 内部管理 API 位于 `/internal/gateway/**`，要求管理 Scope + 网络限制/mTLS。
- 文档聚合只代理/聚合白名单服务的 OpenAPI，并可通过配置关闭。

## 15. Testing strategy

### Unit

- SemVer 合法/非法向量、precedence 与 build metadata 等价准入、checksum 64 字符大小写和空白边界、policy map key 对齐、CONNECT/TRACE 拒绝、可信文档绑定与普通 bundle 绕过回归、PUBLISH trusted/ROLLBACK 互斥载荷、ValidationResult/ActivationResult 可选元数据不变量、RuntimeSnapshotStore 原子异步方法和原始文档恢复、激活幂等 claim 的并发/重放/冲突状态、canonical request、policy candidate 全量稳定违规排序、access decision、SecretMaterial 清零、rate key、canary hash、ProblemDetail。

### Architecture

- domain independence、filter naming/order、禁止阻塞 API import/usage。

### Integration

- WebTestClient + mock downstream。
- Redis/Kafka 真实组件测试默认使用 `real-infra` 本地虚拟机；Testcontainers 仅在环境具备时作为可选替代。
- JWT/JWK 测试服务器。
- Nacos config/discovery 默认通过 `real-infra` 本地虚拟机集成测试；容器测试仅为可选替代。
- streaming/WebSocket/SSE 不聚合。

### Fault

- Redis timeout、Kafka unavailable、Nacos invalid bundle、credential service timeout、downstream reset/slow/error。

### Performance

- 本节属于发布准入，不阻塞常规功能开发。
- pass-through + JWT cache hit。
- signature + decrypt + rate limit。
- streaming。
- 30 分钟稳定性、短时 burst、优雅停机。

## 16. Deployment plan

本节属于发布准入。核心功能开发完成前只保留契约和配置接口，不要求日常任务构建
镜像、部署 Kubernetes 或执行滚动升级演练。

- Multi-stage build；runtime image 非 root。
- readOnlyRootFilesystem；临时目录单独挂载。
- resource requests/limits、HPA、PDB、anti-affinity、topology spread。
- readiness 在启动完成和有效策略可用后为 true。
- preStop + graceful shutdown。
- NetworkPolicy：只允许 ingress → gateway、gateway → approved dependencies/services、management 仅监控网络。
- secrets 通过 Vault/KMS/K8s Secret 注入，不进入 ConfigMap/镜像。

## 17. Phased delivery

### Development track

1. Foundation/version/architecture（已完成）
2. Domain models/application ports/architecture enforcement（Phase 2 已完成）
3. Routing/config snapshot
4. HTTP boundary/observability/error baseline
5. JWT + legacy auth + authorization
6. Channel credentials/signature/replay/encryption
7. Rate limiting/bulkhead/risk
8. Timeout/circuit breaker/retry/fallback
9. Canary/streaming and management operations
10. Event-loop、内存边界与安全回归开发门禁

### Release-admission track

1. 非关键响应缓存与 OpenAPI 聚合收口。
2. Container、Kubernetes、供应链与扫描资产。
3. 完整性能、30 分钟 soak、真实依赖故障和部署演练。
4. Runbook、最终 traceability、Converge 和发布证据归档。

每个开发阶段必须可运行、可测试、可回滚。`tasks.md` 中标记 `[RELEASE]` 的任务
不阻塞日常编码，只有用户明确要求发布准入时才执行；安全回归和响应式边界测试不得
因发布任务延期而省略。

## 18. Complexity tracking

| Complexity | Justification | Guardrail |
|---|---|---|
| Dual auth protocols | 保留旧客户端同时引入标准 JWT | route explicit mode + legacy metrics |
| Dual crypto protocols | 兼容旧协议并提供安全 V2 | independent adapters + deprecation |
| Nacos compatibility | 旧生态需要；Spring 版本发布节奏不同 | T001 BOM gate + no SNAPSHOT |
| Custom rate engine | 原业务需要多维/多窗口/失败模式 | domain port + Lua contract tests |
| Dynamic snapshot | 生产无停机配置更新 | immutable bundle + atomic swap + LKG |
