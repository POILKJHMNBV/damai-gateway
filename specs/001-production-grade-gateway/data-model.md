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
- `anonymousFingerprint`（可选，必须隐私评审）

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

`RoutePolicyCandidate` contains only a bounded raw UTF-8 JSON string and is deliberately not a domain aggregate. `RoutePolicyValidationUseCase` accepts it, returns all schema and semantic `PolicyViolation` values in deterministic `path → code → message` order, and only a violation-free candidate may be mapped to `RoutePolicyBundle`. `ValidationResult.version` and `checksum` are optional because malformed JSON may prevent reading either field.

`ValidationResult.valid=true` 时 version 和 checksum 都必须存在且分别符合严格 SemVer
2.0.0 与小写 SHA-256 规则；元数据缺失只允许出现在 invalid 结果中。

### LegacyCompatibility

The JSON and domain fields are exactly `legacyErrorEnvelope`, `legacyIdentityHeaders` and `forceHttp200Errors`. They are sourced only from the route's `legacyCompatibility` object. Encryption is never sourced from this object.

### Activation and rollback

Normal `PUBLISH` carries a validated `RoutePolicyBundle` and compares SemVer precedence with the persisted highest accepted version. Equal version/equal checksum is idempotent; equal version/different checksum and lower versions are conflicts. Explicit `ROLLBACK` carries no bundle: it names a last-known-good snapshot whose version and checksum match exactly, the application reloads and revalidates it, and then atomically replaces the active snapshot without lowering the persisted highest-version watermark.

`RuntimeSnapshotStore` 的纯 Java 异步端口必须提供：当前 LKG 加载、version+checksum
精确历史加载、带正数上限的历史保存、最高已接受 SemVer 水位读取和不可降级保存。
历史保存超出上限时由 adapter 淘汰旧项；本阶段只定义并测试端口，不实现 adapter。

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

### GatewayAuditEvent

- `eventId`
- `occurredAt`
- `traceId`, `requestId`, `routeId`
- `eventType`
- `decisionCode`
- `subjectHash`, `clientIpHash`（按合规策略）
- `channelId`
- `status`
- `latencyMs`
- `policyVersion`
- `safeAttributes`

事件使用版本化 schema，Kafka key 默认 routeId 或 subject hash，不发布明文 Token/Body。

## 11. State stores

| Store | Data | TTL/retention |
|---|---|---|
| Local Caffeine | credentials/policies/JWK derived cache | minutes, bounded |
| Redis | legacy session, nonce, distributed rate state, temporary blocklist | seconds to hours |
| Nacos Config | route/policy bundle references | versioned |
| Local file | last-known-good encrypted or integrity-checked snapshot | latest N versions |
| Kafka | audit events | broker policy |

首版不使用关系数据库。
