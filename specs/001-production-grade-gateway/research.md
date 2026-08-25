# Research and Technology Decisions

**Date**: 2026-08-25  
**Purpose**: 为 `plan.md` 提供可追溯的技术选择依据。Implement 必须优先使用官方 BOM 和官方文档，而不是手工拼版本。

## R-001 Spring Cloud Gateway runtime

**Decision**: 使用 Spring Cloud Gateway Server WebFlux starter，不使用 MVC 版本。

**Why**

- 完整 Gateway Server 能力。
- Reactor 适合高并发代理、WebSocket、SSE 和非阻塞下游调用。
- 官方支持 route predicates、filters、metrics、rate limiting、circuit breaker、retry 等能力。

**Official references**

- https://docs.spring.io/spring-cloud-gateway/reference/index.html
- https://docs.spring.io/spring-cloud-gateway/reference/spring-cloud-gateway-server-webflux/starter.html

## R-002 Version compatibility

**Decision**: T001 读取当日官方兼容矩阵，选择最新互相兼容的 GA 版本并锁定 BOM；默认候选为 Java 21 + Spring Boot 4.0.x/4.1.x + Spring Cloud 2025.1.x。若必须使用 Spring Cloud Alibaba/Nacos，必须选择其已发布 GA BOM 支持的组合，不得使用 SNAPSHOT 进入生产。

**Important current constraint**

- Spring Cloud 2025.1.2 支持 Spring Boot 4.0/4.1。
- Spring Cloud Alibaba 2025.1.0.0 已发布并支持 Boot 4 / Cloud 2025.1，但其 GA BOM 与最新 Boot 4.1 patch 可能存在发布时间差。
- 因此先做依赖矩阵验证和最小启动测试，再确定最终版本。

**Official references**

- https://spring.io/projects/spring-boot
- https://spring.io/projects/spring-cloud
- https://github.com/alibaba/spring-cloud-alibaba
- https://sca.aliyun.com/en/docs/2025.x/user-guide/nacos/advanced-guide/

## R-003 Authentication

**Decision**: Spring Security Reactive OAuth 2.0 Resource Server JWT 为默认；Legacy Session 为独立适配器。

**Why**

- 官方支持 JWT 与 opaque token。
- JWT decoder 可验证 issuer、exp、nbf 并自动使用 JWK 轮换。
- Scope 映射为 Authority，便于 route 级授权。

**Official references**

- https://docs.spring.io/spring-security/reference/reactive/oauth2/resource-server/index.html
- https://docs.spring.io/spring-security/reference/reactive/oauth2/resource-server/jwt.html

## R-004 Rate limiting

**Decision**: 领域层定义 `RateLimitEngine`，基础设施使用 Reactive Redis + Lua。可以复用 SCG `RequestRateLimiter` 的 KeyResolver 思路，但多维、失败模式、审计和旧系统深度窗口由自定义引擎实现。

**Why**

- 官方 RequestRateLimiter 返回 429，并支持响应式 KeyResolver。
- 自定义端口可测试并避免把 Redis 细节泄漏到领域层。

**Official reference**

- https://docs.spring.io/spring-cloud-gateway/reference/spring-cloud-gateway-server-webflux/gatewayfilter-factories/requestratelimiter-factory.html

## R-005 Circuit breaker and retry

**Decision**: Spring Cloud CircuitBreaker + Reactor Resilience4j；Retry 仅用于明确的幂等路径。

**Why**

- 官方 Gateway filter 支持 circuit breaker 与 fallback。
- Gateway retry 可按 method/status/exception 配置，但带 Body 的请求会增加缓存风险，必须严格限制。

**Official references**

- https://docs.spring.io/spring-cloud-gateway/reference/spring-cloud-gateway-server-webflux/gatewayfilter-factories/circuitbreaker-filter-factory.html
- https://docs.spring.io/spring-cloud-gateway/reference/spring-cloud-gateway-server-webflux/gatewayfilter-factories/retry-factory.html

## R-006 Metrics and tracing

**Decision**: 使用 Gateway 内置 metrics + Micrometer/Prometheus + Micrometer Tracing/OTLP；禁止高基数路径标签默认开启。

**Official reference**

- https://docs.spring.io/spring-cloud-gateway/reference/spring-cloud-gateway-server-webflux/global-filters.html

## R-007 CORS and security headers

**Decision**: CORS 采用白名单，支持全局和 route 覆盖；使用 SecureHeaders 基线并按实际前端 CSP 定制。

**Official references**

- https://docs.spring.io/spring-cloud-gateway/reference/spring-cloud-gateway-server-webflux/cors-configuration.html
- https://docs.spring.io/spring-cloud-gateway/reference/spring-cloud-gateway-server-webflux/gatewayfilter-factories/secureheaders-factory.html

## R-008 Actuator

**Decision**: 独立管理端口；生产只暴露最少端点并使用网络隔离和 Spring Security。

**Official reference**

- https://docs.spring.io/spring-boot/reference/actuator/endpoints.html

## R-009 Error representation

**Decision**: 默认使用 Spring `ProblemDetail` 兼容 RFC 9457 的 JSON；增加 `code`、`traceId`、`timestamp`、`routeId`。旧包装只作为路由兼容策略。

## R-010 Cryptography

**Decision**

- 新协议：AES-GCM 对 Body 进行认证加密；随机内容密钥通过 RSA-OAEP 或 KMS 等效机制封装。
- 请求签名：规范化请求串 + SHA-256 内容摘要 + 渠道密钥签名。
- 旧协议独立 adapter，记录弃用指标。

**Why**

- 直接 RSA 加密大 Body 性能差、长度受限且容易误用。
- AES-GCM 同时提供机密性与完整性。

## R-011 DDD-lite architecture

**Decision**: 单一部署单元，包级六边形边界，由 ArchUnit 强制。

```text
interfaces/adapters -> application -> domain
infrastructure implements domain/application ports
```

领域层不引用 WebFlux、Redis、Kafka、Nacos。Filter 负责协议转换，不负责业务决策。

## R-012 Testing and performance

**Decision**

- JUnit 5, Reactor Test, WebTestClient。
- Testcontainers Redis/Kafka；Nacos 使用容器或契约 stub，取决于 CI 资源。
- WireMock/MockWebServer 下游故障。
- ArchUnit 架构约束。
- k6 或 Gatling 性能基线，测试结果归档。
- 若 BlockHound 与选定 Reactor 兼容则启用，否则使用 JFR/线程名断言和静态规则。

## R-013 Deployment

**Decision**: 多阶段构建、非 root 镜像、只读根文件系统、Kubernetes probes、PDB、HPA、NetworkPolicy、优雅停机、OTLP/Prometheus 集成。
