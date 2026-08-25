# Implementation Plan: Production-Grade Damai API Gateway

**Branch**: `001-production-grade-gateway` | **Date**: 2026-08-25 | **Spec**: `spec.md`

## 1. Summary

从零实现一个单一部署、响应式、策略驱动的生产级 API Gateway。Spring Cloud Gateway 负责路由代理；DDD-lite 领域模型负责访问安全、流量治理、灰度发布和审计决策；所有 Redis、Kafka、Nacos、WebClient、密码学和 WebFlux 代码位于适配器层。通过版本化策略包和不可变快照实现动态配置，通过标准 JWT + 旧 Token 适配器实现兼容，通过非阻塞 Redis Lua、Resilience4j 和稳定哈希实现高并发治理。

## 2. Technical Context

- **Language**: Java 21
- **Build**: Maven Wrapper, Maven Enforcer
- **Framework**: Spring Boot 4.x, Spring Cloud 2025.1.x, Spring Cloud Gateway Server WebFlux
- **Discovery/Config**: Nacos via mutually compatible Spring Cloud Alibaba GA BOM; static fallback
- **Security**: Spring Security Reactive OAuth2 Resource Server, Nimbus JWT, route policy authorization
- **State**: Redis reactive client, Caffeine bounded local cache
- **Events**: Kafka reactive/non-blocking producer integration
- **Resilience**: Spring Cloud CircuitBreaker + Resilience4j Reactor
- **Observability**: Micrometer, Prometheus, Micrometer Tracing/OpenTelemetry OTLP, structured JSON logs
- **Testing**: JUnit 5, Reactor Test, WebTestClient, ArchUnit, Testcontainers, WireMock/MockWebServer, k6/Gatling
- **Deployment**: OCI container, Kubernetes + Helm
- **Project type**: Standalone web service, single deployable artifact

### 2.1 Version gate

T001/T002 必须完成：

1. 读取官方 Spring Boot/Spring Cloud/Spring Cloud Alibaba 兼容矩阵。
2. 选择最新互相兼容的 GA BOM。
3. 创建最小 Gateway + Nacos + Redis 启动测试。
4. 生成 `docs/adr/ADR-001-version-baseline.md`。
5. 禁止使用 SNAPSHOT、手工覆盖不兼容大版本或关闭 compatibility verifier 来绕过问题。

## 3. Constitution/quality gates

- Security first, fail-closed for sensitive routes.
- No blocking work on Netty Event Loop.
- No ordinary ThreadLocal request state.
- Route behavior is policy driven and testable.
- Every bounded resource has explicit size/time limit.
- No secret/body/token logging.
- Correct HTTP status by default.
- Incremental phase completion; each phase runs `./mvnw verify`.
- Domain remains framework-free.
- Production readiness requires load/failure/deployment evidence, not only unit tests.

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
│   ├── access/
│   ├── traffic/
│   ├── routing/
│   ├── release/
│   └── management/
├── interfaces/
│   ├── filter/
│   ├── handler/
│   ├── admin/
│   └── mapper/
└── infrastructure/
    ├── nacos/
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
- 校验成功后构造不可变 `GatewayRuntimeSnapshot`，使用 `AtomicReference` 原子切换。
- 每个请求在开始时固定 snapshot version，避免处理中途策略变化。
- 保存最近有效快照到本地文件，带 checksum；启动时 Nacos 不可用可加载快照。
- Discovery Locator 默认关闭；路由只来自已验证 bundle。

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

- canonical request、policy validation、access decision、rate key、canary hash、ProblemDetail。

### Architecture

- domain independence、filter naming/order、禁止阻塞 API import/usage。

### Integration

- WebTestClient + mock downstream。
- Redis/Kafka Testcontainers。
- JWT/JWK 测试服务器。
- Nacos config/discovery 集成或容器测试。
- streaming/WebSocket/SSE 不聚合。

### Fault

- Redis timeout、Kafka unavailable、Nacos invalid bundle、credential service timeout、downstream reset/slow/error。

### Performance

- pass-through + JWT cache hit。
- signature + decrypt + rate limit。
- streaming。
- 30 分钟稳定性、短时 burst、优雅停机。

## 16. Deployment plan

- Multi-stage build；runtime image 非 root。
- readOnlyRootFilesystem；临时目录单独挂载。
- resource requests/limits、HPA、PDB、anti-affinity、topology spread。
- readiness 在启动完成和有效策略可用后为 true。
- preStop + graceful shutdown。
- NetworkPolicy：只允许 ingress → gateway、gateway → approved dependencies/services、management 仅监控网络。
- secrets 通过 Vault/KMS/K8s Secret 注入，不进入 ConfigMap/镜像。

## 17. Phased delivery

1. Foundation/version/architecture
2. Routing/config snapshot
3. HTTP boundary/observability/error baseline
4. JWT + legacy auth + authorization
5. Channel credentials/signature/replay/encryption
6. Rate limiting/bulkhead/risk
7. Timeout/circuit breaker/retry/fallback
8. Canary/streaming/cache/docs
9. Management/deployment/security supply chain
10. Performance/fault/convergence

每阶段必须可运行、可测试、可回滚；不得等到最后才补测试。

## 18. Complexity tracking

| Complexity | Justification | Guardrail |
|---|---|---|
| Dual auth protocols | 保留旧客户端同时引入标准 JWT | route explicit mode + legacy metrics |
| Dual crypto protocols | 兼容旧协议并提供安全 V2 | independent adapters + deprecation |
| Nacos compatibility | 旧生态需要；Spring 版本发布节奏不同 | T001 BOM gate + no SNAPSHOT |
| Custom rate engine | 原业务需要多维/多窗口/失败模式 | domain port + Lua contract tests |
| Dynamic snapshot | 生产无停机配置更新 | immutable bundle + atomic swap + LKG |
