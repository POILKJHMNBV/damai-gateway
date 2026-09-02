# Domain and Configuration Data Model

## 1. Architectural rule

以下对象是纯 Java 模型或接口。`domain` 不得导入 Spring Cloud Gateway、WebFlux、Redis、Kafka、Nacos、WebClient。

## 2. Routing model

### RoutePolicyBundle

| Field | Type | Rules |
|---|---|---|
| `version` | String | SemVer 2.0.0，不可为空；正常发布必须高于历史最高版本 |
| `issuedAt` | Instant | 必填 |
| `checksum` | String | 去除顶层 checksum 后的 RFC 8785/JCS UTF-8 canonical payload 的小写 SHA-256；领域包必填 |
| `routes` | List<GatewayRoutePolicy> | routeId 唯一 |
| `securityPolicies` | Map<String, SecurityPolicy> | 引用必须存在 |
| `trafficPolicies` | Map<String, TrafficPolicy> | 引用必须存在 |
| `resiliencePolicies` | Map<String, ResiliencePolicy> | 引用必须存在 |
| `canaryPolicies` | Map<String, CanaryPolicy> | 引用必须存在 |
| `defaults` | GatewayDefaults | 全局默认值，JSON `*Millis` 映射为 `Duration` |

Checksum canonicalization does not inject JSON Schema defaults: omitted optional properties remain omitted, object members are ordered by JCS, arrays retain their declared order, and the checksum member is excluded before hashing. The input checksum text itself must match lowercase `[a-f0-9]{64}`; uppercase or surrounding whitespace is invalid. A raw candidate may omit checksum while reporting schema violations; activation may not.

### GatewayRoutePolicy

| Field | Type | Notes |
|---|---|---|
| `routeId` | String | 稳定、低基数、可用于指标 |
| `uri` | URI | `lb://service` 或受限 `https://` |
| `order` | int | 冲突时显式排序 |
| `paths` | List<String> | 至少一个 |
| `methods` | Set<HttpMethod> | 空表示允许全部，但敏感路由应显式 |
| `stripPrefix` | int | 旧 `/damai/**` 可为 2 |
| `securityPolicyRef` | String | 必填 |
| `trafficPolicyRef` | String? | 可选 |
| `resiliencePolicyRef` | String | 必填或使用 default |
| `canaryPolicyRef` | String? | 可选 |
| `protocolPolicy` | ProtocolPolicy | Body/streaming/cache 限制 |
| `legacyCompatibility` | LegacyCompatibility | 旧错误包装、身份 Header 和 HTTP 200 兼容开关；不含加密字段 |
| `enabled` | boolean | false 时不发布 |

路由 methods 的空集合表示所有安全方法；CONNECT 和 TRACE 没有经批准的内部使用场景，
因此默认拒绝，不能通过 schema 或领域模型进入路由/重试策略。

### T030 Spring route runtime projection

`GatewayRoutePolicy` 到 Spring `RouteDefinition` 是 adapter projection，不向 domain 引入 Spring
类型。仅 `enabled=true` 投影；一个 policy 对应一个 definition；`routeId`、`URI`、`order` 精确
映射。所有 paths 必须作为一个 Path predicate 的参数以表达 OR；methods 作为一个 Method
predicate，并按 `GET, HEAD, OPTIONS, POST, PUT, PATCH, DELETE` 固定顺序输出，空集合展开全部
七种安全方法。`stripPrefix=0` 不生成 filter，正数生成一个同值 `StripPrefix` filter。

`GatewayRouteTableCandidate` 是契约层概念而非新增 domain 类型：它绑定一次
`GatewayRuntimeSnapshotQuery` 读取所得的 revision 与完整、有序 RouteDefinition 集合。empty
snapshot、空 routes 或全部 disabled 形成合法空表。映射失败没有 candidate，不得以空表或部分
表替换上一张可用表。

`GatewayRouteCacheRevision` 表示 Spring route cache 已成功完整替换后可见的 revision，与
`GatewayRuntimeSnapshot.revision` 不同。前者只在 successful `RefreshRoutesResultEvent` 后推进；
后者在 T025 application snapshot CAS 后可查询。并发刷新必须单飞并合并最高 revision，防止
route cache 倒退。

当前 projection 契约为 BLOCKED：既有 path 值域只要求以 `/` 开头，不是 Spring 6.1.8
PathPattern grammar 的可证明子集；且 snapshot 安装没有 revision notification seam。最小修复
归属和五条 Gate 1A 矩阵见 `contracts/t030-route-runtime-contract.md`。在该 blocker 解除前不得
创建上述 production adapter 或端口。

## 3. Access security model

### AuthenticationMode

- `PUBLIC`
- `JWT`
- `LEGACY_SESSION`
- `JWT_OR_LEGACY`

### SecurityPolicy

- `authenticationMode`（必填且无默认值：`PUBLIC | JWT | LEGACY_SESSION | JWT_OR_LEGACY`）
- `requiredScopes`
- `requiredRoles`
- `allowedChannels`
- `signatureMode`: `NONE | OPTIONAL | REQUIRED`
- `replayProtection`: boolean
- `requestEncryptionMode`: `NONE | LEGACY_V1 | HYBRID_V2`
- `responseEncryptionMode`: `NONE | LEGACY_V1 | HYBRID_V2`
- `internalRoute`: boolean
- `failureMode`: default `DENY`

请求/响应加密唯一来源是 `requestEncryptionMode` / `responseEncryptionMode`。`SecurityPolicy` 没有无参构造；`LegacyCompatibility` 不得出现 `legacyEncryption` 或其他加密别名。

### AccessRequest

纯领域输入：

- method, normalizedPath, normalizedQuery
- routeId
- channelId
- bearerTokenPresent
- signature metadata
- timestamp, nonce, contentDigest
- trustedClientIp
- requestedScopes/roles context

不包含 `ServerWebExchange`。

### AuthenticatedPrincipal

- `subject`
- `userId`
- `channelId`
- `tenantId`（可选）
- `roles`
- `scopes`
- `authenticationMethod`
- `tokenId`
- `expiresAt`

### AccessDecision

- `allowed`
- `decisionCode`
- `httpStatus`
- `principal`（允许时）
- `auditAttributes`（严格脱敏）

诊断文本只能输出允许标志、HTTP 状态和计数信息，不得输出 subject、userId、tenantId、channelId、roles、scopes、decisionCode 或审计属性键。

## 4. Channel credential model

### ChannelCredentialSet

- `channelId`
- `version`
- `status`: ACTIVE / GRACE / REVOKED
- `validFrom`, `validUntil`
- `signatureAlgorithm`
- `verificationKeyReference`
- `encryptionKeyReference`
- `legacyTokenSecretReference`
- `allowedClockSkew`
- `nonceTtl`

密钥值不进入领域对象日志；基础设施可使用安全句柄或短生命周期密钥对象。

## 5. Traffic model

### TrafficIdentity

- `routeId`
- `channelId`
- `principalId`
- `deviceId`
- `trustedClientIp`

### TrafficPolicy

- `policyId`
- `dimensions`: ordered list
- `tokenBucket`: replenishRate, burstCapacity, requestedTokens
- `quotas`: 多时间窗口限制
- `missingKeyAction`: DENY / FALLBACK_KEY
- `backendFailureMode`: FAIL_OPEN / FAIL_CLOSED / LOCAL_FALLBACK
- `localConcurrency`: maxConcurrent, maxWait, maxQueue
- `denyStatus`: 默认 429

### TrafficDecision

- ALLOW / REJECT / DEGRADED_ALLOW
- `policyId`
- `remaining`
- `retryAfter`
- `decisionCode`

`retryAfter` 只允许出现在 `REJECT` 结果；`ALLOW` 与 `DEGRADED_ALLOW` 不得携带重试提示，避免成功响应产生矛盾协议语义。

## 6. Resilience model

### ResiliencePolicy

- `connectTimeout`
- `responseTimeout`
- `circuitBreaker`: slidingWindow, failureThreshold, slowCallThreshold, openDuration
- `retry`: maxAttempts, methods, statuses, exceptions, backoff, jitter, totalBudget
- `fallback`: NONE / PROBLEM_DETAIL / FORWARD_INTERNAL
- `bulkheadRef`

Validation rule: POST/PUT/PATCH/DELETE retry requires explicit `allowNonIdempotent=true` and `requireIdempotencyKey=true`.

## 7. Canary model

### CanaryPolicy

- `policyId`
- `enabled`
- `percentage` 0..10000 basis points
- `whitelistSubjects`, `whitelistDevices`, `whitelistChannels`
- `hashKeyPriority`
- `stableSaltVersion`
- `stableTarget`, `canaryTarget`
- `missingIdentityAction`: STABLE / REJECT / RANDOM（生产默认 STABLE）

### ReleaseTarget

- `serviceId`
- `metadataSelector`
- `versionLabel`（可选观测/审计标签）

## 8. Protocol model

### ProtocolPolicy

- `streaming`: boolean
- `websocket`: boolean
- `maxRequestBytes`
- `maxResponseTransformBytes`
- `allowedRequestContentTypes`
- `responseTransformContentTypes`
- `responseCacheEnabled`: disabled by default
- `requestBodyRequired`

Validation rule: streaming/websocket routes cannot enable request/response body encryption or local response cache.

### Policy validation boundary

`RoutePolicyCandidate` contains only a bounded raw UTF-8 JSON string and is deliberately not a domain aggregate. The public `RoutePolicyValidationUseCase` accepts it and returns all schema, semantic and checksum `PolicyViolation` values in deterministic `path → code → message` order without exposing a trusted product. The same `application.service.routing.RoutePolicyValidationService` is invoked internally by publication; only a violation-free candidate may be mapped and signed as the package-private `ValidatedRoutePolicyDocument`. That internal trusted product retains the exact raw JSON, mapped immutable `RoutePolicyBundle`, and independently checked version/checksum; a normally constructed bundle is not that product and cannot populate internal PUBLISH. `ValidationResult.version` and `checksum` are optional because malformed JSON may prevent reading either field.

`ValidationResult.valid=true` 时 version 和 checksum 都必须存在且分别符合严格 SemVer
2.0.0 与小写 SHA-256 规则；元数据缺失只允许出现在 invalid 结果中。

### LegacyCompatibility

The JSON and domain fields are exactly `legacyErrorEnvelope`, `legacyIdentityHeaders` and `forceHttp200Errors`. They are sourced only from the route's `legacyCompatibility` object. Encryption is never sourced from this object.

### Activation and rollback

The external management request for `PUBLISH` carries a bounded raw JSON candidate and idempotency key through `RoutePolicyPublicationUseCase`. Its application service executes the complete schema, semantic, mapping and JCS/checksum pipeline, issues a package-private `ValidatedRoutePolicyDocument`, and creates a package-private activation command that accepts only that issued type. Neither internal type belongs to the public inbound port. Admission compares SemVer precedence with the persisted highest accepted watermark. Equal precedence—including versions differing only in build metadata—is one admission version: equal checksum is idempotent, while a different checksum is a conflict. Explicit `ROLLBACK` carries no candidate or bundle; it identifies a raw historical snapshot by exact version+checksum, which is loaded unchanged, revalidated and re-issued before activation without lowering the watermark.

`StoredRoutePolicyDocument` 保存严格 version、checksum 和未经反向序列化改写的原始
UTF-8 JSON，并执行与入站候选一致的 1 MiB 上限。`RuntimeSnapshotStore` 的纯 Java
异步端口提供 LKG/精确历史读取、正常发布的单一原子提交（有限历史、LKG、最高水位和
活动指针）以及不降低水位的原子回滚提交，禁止用多个可部分成功的 save 调用模拟事务；
该存储文档不含 `RoutePolicyBundle`，回滚不得从 bundle 反序列化恢复原始 JSON。

`RevisionedActiveSnapshot` 将持久化单调正整数 `revision` 与原子提交后最终确认的
`StoredRoutePolicyDocument`、持久化 `committedAt` 绑定；PUBLISH/ROLLBACK 共享同一
revision 序列，每次改变 active document 的成功提交严格递增，幂等命中复用既有 revision
和 committedAt。时间必须来自持久化提交事实，不得由应用层补造。

`SnapshotCommitResult` 是 PUBLISH/ROLLBACK 共用的提交结果，包含稳定 `outcome` 与可选
`RevisionedActiveSnapshot`。committed、idempotent/unchanged 必须携带存储最终确认的活动
快照；conflict 必须为空，禁止把未提交候选或其他 snapshot 暴露成提交事实。

`commitPublication` 和 `commitRollback` 均返回 `SnapshotCommitResult`。这两个原子提交是
PUBLISH/ROLLBACK 的唯一线性化点；T025 不得先更新内存再持久化，T028 的 adapter 不得在
提交之外另设可见生效点。

`ActivationCommitReference` 是与 idempotency key、operation fingerprint 分离的有界不透明
标识，不编码 version、checksum、revision 或存储位置。调用方只把它作为 commit receipt 的
精确查找键，不得解析或据其推断状态。

`SnapshotCommitReceipt` 由 `RuntimeSnapshotStore` 在快照原子提交的同一持久化事务中写入，
包含 `operationReference`、原 `SnapshotCommitOutcome`、`revision`、最终
`StoredRoutePolicyDocument` 与持久化 `committedAt`。成功提交和幂等命中保存 receipt；冲突
不携带 snapshot 且不得伪造 receipt。后续提交推进 active 后，仍可按 operation reference
恢复原提交结果。receipt TTL 不得短于 `ActivationIdempotencyPolicy.completedTtl`，并受有限
正最大条目数约束；容量回收不得删除仍受未过期完成记录引用的 receipt。

成功终态的 `StoredActivationResult` 还必须保存同一提交的
`ActivationCommitReference`，而不是由幂等键、fingerprint、version、checksum 或 revision
派生的替代值。T025 在 application 内生成该不透明引用，并将同一实例分别传入
`RuntimeSnapshotStore.commitPublication`/`commitRollback` 和
`PolicyActivationIdempotencyStore.complete`。T028 在完成幂等记录时以一次原子操作写入
完成记录并校验/延长对应 receipt，使 `receiptExpiresAt >= completionRecordExpiresAt`；
无法找到 receipt 或无法满足该覆盖关系时不得报告完成，也不得释放已经发生持久化提交的
claim。receipt 的延长仍受 `ActivationCommitReceiptPolicy` 的有限 TTL/容量上限约束。

`RoutePolicyPublicationResult` 是 `RoutePolicyPublicationUseCase` 的判别返回值：

- `status=IN_PROGRESS`：不含 `ActivationOutcome`、terminal result、revision 或 `completedAt`；
- `status=COMPLETED`：包含且只包含一个终态 `RoutePolicyActivationResult`。

不得用 `UNCHANGED`、`SOURCE_UNAVAILABLE` 或任意伪造 `completedAt` 表示处理中。
`RoutePolicyActivationResult` 的 `ACTIVATED`、`ROLLED_BACK`、`UNCHANGED` 必须携带持久化
revision；其他终态不得伪造 revision。

### Startup recovery inbound use case

`GatewayRuntimeSnapshotRecoveryUseCase` 是 application 层启动恢复入站契约，不是管理 HTTP
接口。其实现调用 `RuntimeSnapshotStore.loadLastKnownGood()`，取得
`RevisionedActiveSnapshot` 后对其中未经改写的 raw JSON 重新执行与发布相同的完整 schema、
映射、语义和 JCS/checksum 校验。校验通过时，以存储返回的 `revision` 和
`committedAt` 更新 T025 持有的同一个不可变 `GatewayRuntimeSnapshot` 读模型；revision
不高于当前值时保持当前对象不变。空、不可用或非法快照不得创建默认策略，并保留当前有效
snapshot。

启动恢复只读取持久化事实，不调用 `commitPublication`/`commitRollback`，不分配新 revision，
不写入 `SnapshotCommitReceipt`，也不创建、claim 或 complete 激活幂等记录。T029 的生命周期
协调器只能依赖该 `application.port.in` 用例触发恢复；interfaces 不得依赖
`application.port.out`，由 application service 在内部消费 `RuntimeSnapshotStore`。

`GatewayRuntimeSnapshot` 位于 application model 边界，是 T025 构造的进程内不可变读模型，
包含已验证 bundle、持久化 `revision`、`committedAt` 以及安全 version/checksum 元数据；它
不得进入 domain。只读 `GatewayRuntimeSnapshotQuery` 返回 `Optional<GatewayRuntimeSnapshot>`，
未初始化时为 empty，禁止制造默认策略。`AtomicReference<GatewayRuntimeSnapshot>` 仅在候选
revision 严格高于当前 revision 时 compare-and-set；SemVer 只用于正常发布准入，不能用于
判断显式回滚是否覆盖当前快照。请求调用方在请求开始时只查询一次，并以同一 snapshot 对象
贯穿请求；不得在路由、鉴权或治理阶段再次读取 `AtomicReference`。

`PolicyActivationIdempotencyStore` 原子绑定 8～128 字符幂等键与“模式 + 精确载荷”
指纹。并发 claim 必须只有一个 `CLAIMED` owner；其余同指纹调用先为 `IN_PROGRESS`，
完成后为带先前非敏感结果摘要的 `COMPLETED`，不同指纹为 `CONFLICT`。处理中租约、
终态 TTL 和最大条目数由 `ActivationIdempotencyPolicy` 约束为有限正值和硬上限；终态
在重启后可按 TTL 恢复。每次 claim 或租约到期后的 reclaim 都生成新的
`ActivationClaimToken`；complete/release 必须以键、指纹和 token 做原子 compare-and-set，
旧 token 不能完成或释放新 owner。只有存储原子提交尚未成功且未产生持久化副作用的瞬时
失败可以释放 claim；提交成功后即使 `complete` 失败也不得 release，重试必须对账
`SnapshotCommitResult`/当前持久化活动状态并安全补全幂等终态，或返回同一提交结果。

`StoredActivationResult` 对 `ACTIVATED`、`ROLLED_BACK`、`UNCHANGED` 保存与 commit receipt
一致的 `ActivationCommitReference` 和 revision；这些成功终态不得缺少 reference。完成重放
必须保持 outcome、version、checksum、reference、revision、decisionCode 和 `completedAt` 不变。
幂等完成写入必须原子保证 receipt 的有效期覆盖完成记录剩余 TTL，不能由 infrastructure
重新计算 reference。operation fingerprint 的预映像使用确定性 V1 字节帧：固定 domain 后，
每个字段为 4-byte unsigned big-endian 长度与字段原始字节。PUBLISH 字段为模式和精确 raw
UTF-8 JSON；ROLLBACK 字段为模式、严格 SemVer version 与 lowercase checksum；对完整帧
计算 SHA-256，禁止无长度边界的字符串拼接。

### Source and persistence adapter boundaries

- `T026` 的 `infrastructure.nacos.NacosRoutePolicySource` 只输出有界 raw JSON。它不构造 domain、不调用 `RoutePolicyPublicationUseCase`、不写入 runtime snapshot。Nacos 配置变更的入站 adapter 位于 `interfaces.config`，由 T029 负责调用发布用例并连接观测结果。
- `T027` 的 classpath/local source 是运维配置提供的只读静态灾备输入，位于独立的 local source 文件/目录；它与 T028 管理的持久化 LKG 镜像使用不同文件/目录，不承担写回、快照持久化或幂等恢复。
- `T028` 同时提供真实 `RuntimeSnapshotStore` 和真实 `PolicyActivationIdempotencyStore` adapter。adapter 只实现端口持久化语义，不实现 T025 的校验、SemVer admission、发布/回滚编排、幂等流程或进程内 `AtomicReference` 切换。
- Redis 是集群共享的 revision、历史、最高水位、commit receipt 和激活幂等状态的权威原子存储；本地完整性校验文件只作为 T028 的 LKG 启动灾备镜像，不能成为第二个线性化点。
- T029 只连接来源事件、发布用例、失败指标/日志/审计；source、校验器和 persistence 均由其既有任务提供，不在 T029 重复实现。
- T029 的来源事件幂等键只对 `AVAILABLE` 事件生成，固定使用
  `damai.gateway.route-policy.source-event.v1` domain，并按
  `[domain, sourceId, exactRawJson]` 顺序进行 4-byte unsigned big-endian 长度帧编码后计算
  小写 SHA-256。`sourceId` 和 raw JSON 均使用精确 UTF-8 字节；`sequence` 仅用于事件诊断，
  不进入键。相同 sourceId 与精确原文必须跨重启得到相同键，原文或来源变化必须得到不同键；
  EMPTY/REJECTED/UNAVAILABLE 等无候选事件不生成发布幂等键。

## 9. Error model

### GatewayProblemDetail

标准字段：`type`, `title`, `status`, `detail`, `instance`。

扩展字段：

- `code`
- `traceId`
- `requestId`
- `routeId`
- `timestamp`
- `retryAfterSeconds`（可选）
- `violations`（参数错误时）

不得包含栈、内部主机名、密钥、Token 或完整下游响应。

## 10. Audit model

### AuditFact

`AuditFact` 是判别式公共边界，只暴露 `eventId`、`occurredAt`、`eventType` 和
`decisionCode`。允许实现仅为请求态 `GatewayAuditEvent` 与控制面 `ControlPlaneAuditEvent`；
两者各自维持独立不变量，禁止通过把请求态字段改为 Optional 来兼容控制面。

### GatewayAuditEvent

- `eventId`
- `occurredAt`
- `traceId`, `requestId`, `routeId`
- `eventType`
- `decisionCode`
- `subjectHash`, `clientIpHash`：可选 `PseudonymousIdentifier(keyVersion, digest)`，digest
  只能是 HMAC-SHA-256 小写 64 位摘要，不能传入任意 String 或明文
- `channelId`
- `status`
- `latencyMs`
- `policyVersion`
- `safeAttributes`

事件使用版本化 schema，Kafka key 默认 routeId 或 subject hash，不发布明文 Token/Body。
`safeAttributes` 只接受按事件模型显式批准的键集合，不根据键名猜测敏感性；访问决定的
审计属性采用独立 allowlist，未知键一律拒绝。

### ControlPlaneAuditSourceReference

`ControlPlaneAuditSourceReference` 是控制面审计使用的安全来源引用值对象，不保存原始
`RoutePolicySourceEvent.sourceId`。它对固定 domain
`damai.gateway.route-policy.audit-source-reference.v1` 与精确 sourceId 逐字段编码：每字段
使用 4-byte unsigned big-endian 长度和精确 UTF-8 字节，对完整帧计算 lowercase SHA-256，
外部值固定为 `source:v1:<64 位小写摘要>`。输入沿用来源事件既有 1～256 字符边界，不 trim、
不收窄字符集；因此 `/`、`@`、Unicode、长度 1 和长度 256 均总能映射。相同 sourceId 跨
实例/重启得到相同引用，任一字节变化得到不同引用。

### ControlPlaneAuditEvent

| Field | Type | Rules |
|---|---|---|
| `eventId` | String | 1～128 个安全标识字符 |
| `occurredAt` | Instant | 必填 |
| `eventType` | AuditEventType | 仅 CONFIG_CHANGED / CONFIG_REJECTED / DEPENDENCY_FAILURE |
| `decisionCode` | AuditDecisionCode | 必须由 outcome 唯一确定 |
| `operation` | ControlPlaneAuditOperation | SOURCE_PUBLICATION / STARTUP_RECOVERY，低基数 |
| `outcome` | ControlPlaneAuditOutcome | 有界枚举，不携带自由文本原因 |
| `sourceReference` | ControlPlaneAuditSourceReference? | 仅来源发布存在；由 T029 从原始 sourceId 总定义映射，审计不保存原始值，也不作为指标 tag |
| `sourceSequence` | Long? | 仅来源发布存在的正数进程内序号，不是 revision |
| `configVersion`, `configChecksum` | String? | 同时存在或同时为空；只保存真实可读 SemVer 和原 checksum |
| `revision` | Long? | ACTIVATED/UNCHANGED/RECOVERED 的真实持久化正 revision；其他为空 |

本类型没有 traceId、requestId、routeId、HTTP status、latency、请求态 policyVersion 或通用
attributes map。raw JSON、checksum 之外的原始配置、凭据和地址没有字段通道。固定分类映射：

| Outcome | eventType | decisionCode |
|---|---|---|
| ACTIVATED | CONFIG_CHANGED | CONFIG_ACTIVATED |
| UNCHANGED | CONFIG_CHANGED | CONFIG_UNCHANGED |
| RECOVERED | CONFIG_CHANGED | CONFIG_RECOVERED |
| SOURCE_EMPTY | CONFIG_REJECTED | CONFIG_EMPTY |
| SOURCE_REJECTED / PUBLICATION_REJECTED / RECOVERY_REJECTED | CONFIG_REJECTED | CONFIG_REJECTED |
| SOURCE_UNAVAILABLE / PUBLICATION_FAILED / RECOVERY_FAILED | DEPENDENCY_FAILURE | DEPENDENCY_FAILURE |

`AuditRecordingService` 是 `AuditRecordingUseCase` 的 application provider。它只调用一次
`AuditEventPublisher.tryPublish(AuditFact)` 并映射 ACCEPTED/SATURATED/UNAVAILABLE；缺失 T080
publisher 时立即返回 OUTLET_UNAVAILABLE，adapter 异常或无效结果返回 OUTLET_FAILURE。服务
不缓存、不重试、不等待 broker、不写日志或指标；T029 负责观测，T080 负责有界 buffer、发送
timeout、Kafka 传输与真实组件证据。T029 在事实构造失败时只记录独立低基数
`FACT_MAPPING_FAILURE`，不调用该用例、不覆盖发布结果或 snapshot；`OUTLET_FAILURE` 仅表示
事实已构造后出口抛异常、返回 null 或返回无效出口结果。

## 11. Unified hard limits

领域构造器和 `contracts/route-policy.schema.json` 必须共同拒绝超限值：bundle 路由与
每类 policy 各 1,000；单路由 paths 16；小集合 64；quota windows 8；每类灰度白名单
10,000；metadata selectors 32；请求/可转换响应分别 1 GiB/16 MiB；连接/响应超时分别
30 秒/5 分钟；retry 最多 3 次、5 秒退避/抖动、30 秒总预算；熔断窗口 1,000、相关时长
5 分钟；令牌补充每秒 1,000,000，bucket/quota 1,000,000,000，quota window 7 天；
本地并发 100,000、等待 30 秒、queue 100,000。任何 adapter 都不得放宽这些边界。

## 12. Management operation registry

`ActivationOperation` 是有界持久状态，不是无期限内存 Map。默认处理中租约 10 分钟、
完成 TTL 24 小时、最大 10,000 条；容量耗尽时拒绝新 operation，不能驱逐处理中记录。
记录携带 acceptedAt/updatedAt/expiresAt；过期查询返回 404。重启恢复未过期终态，
非终态先按 activation idempotency key/result 对账；租约到期仍无终态证据时标记为
`COMPLETED + SOURCE_UNAVAILABLE + OPERATION_INTERRUPTED`，不得自行重放发布。

## 13. State stores

| Store | Data | TTL/retention |
|---|---|---|
| Local Caffeine | credentials/policies/JWK derived cache | minutes, bounded |
| Redis | legacy session, nonce, distributed rate state, temporary blocklist | seconds to hours |
| Nacos Config | T026 读取的有界、版本化 route/policy raw JSON source | source retention/version policy |
| Classpath/local source file | T027 的运维静态灾备 raw JSON 输入；只读且与 T028 LKG 路径分离 | operator-managed, bounded |
| Redis RuntimeSnapshotStore + PolicyActivationIdempotencyStore | 集群共享 active pointer、revision、历史、LKG 元数据、最高水位、commit receipt 和激活幂等状态 | authoritative atomic transactions/scripts; bounded retention/TTL |
| Local integrity-checked LKG mirror | T028 的启动灾备镜像；仅在 Redis 不可用/启动恢复场景使用 | latest bounded valid image; never a second linearization point |
| Kafka | audit events | broker policy |

首版不使用关系数据库。
