# Domain and Configuration Data Model

## 1. Architectural rule

以下对象是纯 Java 模型或接口。`domain` 不得导入 Spring Cloud Gateway、WebFlux、Redis、Kafka、Nacos、WebClient。

## 2. Routing model

### RoutePolicyBundle

| Field | Type | Rules |
|---|---|---|
| `version` | String | 单调或语义化版本，不可为空 |
| `issuedAt` | Instant | 必填 |
| `checksum` | String | 对 canonical payload 的 SHA-256 |
| `routes` | List<GatewayRoutePolicy> | routeId 唯一 |
| `securityPolicies` | Map<String, SecurityPolicy> | 引用必须存在 |
| `trafficPolicies` | Map<String, TrafficPolicy> | 引用必须存在 |
| `resiliencePolicies` | Map<String, ResiliencePolicy> | 引用必须存在 |
| `canaryPolicies` | Map<String, CanaryPolicy> | 引用必须存在 |
| `defaults` | GatewayDefaults | 全局默认值 |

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
| `legacyCompatibility` | LegacyCompatibility | 旧错误/头/加密开关 |
| `enabled` | boolean | false 时不发布 |

## 3. Access security model

### AuthenticationMode

- `PUBLIC`
- `JWT`
- `LEGACY_SESSION`
- `JWT_OR_LEGACY`

### SecurityPolicy

- `authenticationMode`
- `requiredScopes`
- `requiredRoles`
- `allowedChannels`
- `signatureMode`: `NONE | OPTIONAL | REQUIRED`
- `replayProtection`: boolean
- `requestEncryptionMode`: `NONE | LEGACY_V1 | HYBRID_V2`
- `responseEncryptionMode`: `NONE | LEGACY_V1 | HYBRID_V2`
- `internalRoute`: boolean
- `failureMode`: default `DENY`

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
- `versionLabel`

## 8. Protocol model

### ProtocolPolicy

- `streaming`: boolean
- `websocket`: boolean
- `maxRequestBytes`
- `maxResponseTransformBytes`
- `allowedRequestContentTypes`
- `responseTransformContentTypes`
- `responseCache`: disabled by default
- `requestBodyRequired`

Validation rule: streaming/websocket routes cannot enable response body encryption or local response cache.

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
