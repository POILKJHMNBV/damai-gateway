# Clarification Record: Production-Grade Gateway

**Date**: 2026-08-25  
**Status**: Resolved with implementation defaults  
**Rule**: 下列决定已转写到 `spec.md`、`plan.md` 和 `tasks.md`。除“环境值”外，不存在阻塞 Implement 的 `NEEDS CLARIFICATION`。

## 1. Product and scope decisions

| ID | Question | Resolved decision | Rationale |
|---|---|---|---|
| CL-001 | 是重构旧代码还是重写？ | 在新项目从零实现；只保留外部能力与必要兼容协议。 | 避免把旧阻塞、ThreadLocal 和巨型 Filter 结构带入新系统。 |
| CL-002 | 是否实现授权服务器？ | 否。网关只作为 OAuth 2.0 Resource Server。 | 身份签发与边缘代理职责分离。 |
| CL-003 | 是否实现完整 WAF/Bot/DDoS？ | 否。网关实现请求边界、限额、黑白名单和基础风控；完整 WAF/DDoS 放在 CDN/Ingress。 | Java 应用网关不适合承担网络层清洗。 |
| CL-004 | 是否需要图形化管理后台？ | 不需要；提供内部只读/校验/刷新 API 和版本化配置契约。 | 首版控制范围，保留与未来控制面集成的接口。 |
| CL-005 | DDD 做到什么程度？ | DDD-lite：安全、流量、发布、审计建模；HTTP/Redis/Kafka/Nacos 留在适配器。 | 避免过度领域化网关技术细节。 |

## 2. Runtime and stack decisions

| ID | Question | Resolved decision | Rationale |
|---|---|---|---|
| CL-006 | WebFlux 还是 MVC？ | Spring Cloud Gateway Server WebFlux。 | 高并发代理、流式协议和响应式生态。 |
| CL-007 | Java 版本？ | 固定 Java 17，生产代码使用 `--release 17`。 | 与已验收的运行基线一致。 |
| CL-008 | Spring 版本如何选择？ | 固定 Spring Boot 3.3.0、Spring Cloud 2023.0.2、Spring Cloud Alibaba 2023.0.1.0；后续不得自行选择“最新 GA”。 | T001/T002 已完成 BOM 和共同启动验证。 |
| CL-009 | 构建工具？ | 使用主机 `mvn`，版本为 3.8.4 或更新的 3.x；禁止 Maven 4。 | 与固定构建基线和 CI 命令一致。 |
| CL-010 | 服务发现？ | Nacos 为默认适配器；本地静态 URI 为开发/灾备模式。 | 保留旧系统能力并支持无 Nacos 测试。 |

## 3. Routing and configuration decisions

| ID | Question | Resolved decision | Rationale |
|---|---|---|---|
| CL-011 | 是否开启 Discovery Locator 自动暴露全部服务？ | 否。只允许显式路由或经过白名单表达式的服务。 | 防止内部服务意外公网暴露。 |
| CL-012 | 动态配置来源？ | Nacos Config 为主；classpath/bootstrap 最小配置；本地 last-known-good 快照。 | 动态发布与故障恢复兼顾。 |
| CL-013 | 如何防止半配置生效？ | `RoutePolicyBundle` 完整校验后用不可变快照原子替换。 | 请求只看到完整版本。 |
| CL-014 | 旧路由如何兼容？ | 通过配置保留 `/damai/{service}/**` 和 StripPrefix 语义，不把兼容逻辑硬编码到业务类。 | 兼容且可逐步下线。 |

| CL-045 | 策略包 checksum 如何计算？ | 对去掉顶层 `checksum` 的完整 JSON 使用 RFC 8785/JCS 规范化，UTF-8 编码后计算 SHA-256，并以小写 64 位十六进制保存；不注入 schema 默认值，数组顺序保持不变。 | 消除不同 JSON 排版、键顺序和默认值处理造成的校验和歧义，并避免循环依赖。 |
| CL-046 | 版本如何比较？ | `version` 使用 SemVer 2.0.0 precedence；正常发布必须高于历史最高已接受版本，相同版本只有 checksum 相同才幂等，其他情况拒绝。 | 防止旧包重放和同版本内容替换。 |
| CL-047 | 回滚如何触发？ | 只能显式使用 `ROLLBACK`，目标必须是本地 last-known-good 中版本与 checksum 均匹配的快照；回滚仍重新校验，且不降低历史最高版本水位。 | 既支持快速恢复，又避免低版本候选隐式绕过发布门禁。 |
| CL-048 | 校验何时构造领域包？ | `RoutePolicyValidationUseCase` 接收有界原始 JSON 候选，先完成 schema 校验并收集全部违规，再在无违规时构造 `RoutePolicyBundle`；结果按 path/code/message 稳定排序，元数据不可读时为空。 | 让格式错误也能得到完整、可重复的管理诊断。 |
| CL-049 | 加密配置由哪个对象负责？ | 只有 `SecurityPolicy.requestEncryptionMode` 和 `responseEncryptionMode` 负责请求/响应加密；`LegacyCompatibility` 只负责旧错误包装、旧身份 Header 和 HTTP 200 兼容。 | 消除两套加密开关导致的矛盾配置和来源不明。 |
| CL-050 | 激活动作如何携带数据？ | `PUBLISH` 携带已经通过校验的 `RoutePolicyBundle`；`ROLLBACK` 只携带目标 version、checksum 和 idempotency key，bundle 必须为空。应用按 version+checksum 精确读取本地历史快照并重新校验。 | 防止调用方伪造回滚内容或绕过重新校验。 |
| CL-051 | RuntimeSnapshotStore 最小能力是什么？ | 纯 Java 异步端口必须支持 LKG、version+checksum 精确历史查找、有限历史保留、最高已接受 SemVer 水位读写；水位写入原子拒绝降级。 | 让回滚恢复与发布门禁可表达且不绑定 Redis/文件实现。 |
| CL-052 | ReleaseTarget.versionLabel 是否必填？ | 可选，仅用于观测和审计；serviceId 与 metadataSelector 才是目标选择条件。 | 与领域构造器和 JSON contract 统一。 |
| CL-053 | 策略 map key 与 policyId 是否重复？ | 保留二者以区分外部引用和内部对象字段，但要求 trafficPolicies/canaryPolicies 的 map key 严格等于内部 policyId，并在语义校验中拒绝不一致。 | 消除别名引用导致的策略错配。 |
| CL-054 | CONNECT/TRACE 是否开放？ | 默认拒绝 CONNECT 和 TRACE；当前 specs 没有可测试的内部使用场景，因此 schema、领域路由和重试契约均不接受它们。 | 避免意外开放隧道或诊断能力。 |

## 4. Authentication and trust decisions

| ID | Question | Resolved decision | Rationale |
|---|---|---|---|
| CL-015 | 主认证方式？ | OAuth 2.0 JWT，使用 issuer/JWK。 | 标准化、支持轮换和 Scope。 |
| CL-016 | 是否保留旧 Token + Redis 登录态？ | 保留为路由级可选适配器，默认关闭。 | 兼容旧客户端但不污染默认路径。 |
| CL-017 | 是否允许 Header 免鉴权？ | 绝不允许。公共/内部路由由受版本控制的路由策略决定。 | 消除 `no_verify` 绕过。 |
| CL-018 | 下游如何信任 userId/channel？ | 网关删除外部同名 Header，重新生成可信 Header；使用网络隔离和内部签名/Token Relay。 | 防止绕过网关伪造身份。 |
| CL-019 | 如何解析客户端 IP？ | 只信任配置的代理链；直接客户端提供的 Forwarded Header 不可信。 | 防止 IP 限流绕过。 |

## 5. Signature, replay, encryption decisions

| ID | Question | Resolved decision | Rationale |
|---|---|---|---|
| CL-020 | 旧 RSA 协议是否保留？ | 作为 `LEGACY_V1` 路由/渠道模式保留并设弃用指标。 | 满足兼容目标。 |
| CL-021 | 新协议是什么？ | AES-GCM 加密 Body + RSA-OAEP/等效方式封装临时密钥；签名使用现代 SHA-256 方案。 | 避免直接 RSA 加密大 Body。 |
| CL-022 | 如何防重放？ | timestamp + nonce + 内容摘要；Redis `SET NX EX`/Lua 原子占用。 | 可验证且分布式一致。 |
| CL-023 | 是否对所有请求/响应聚合 Body？ | 否。只有显式路由、允许 Content-Type 且低于阈值时转换。流式协议永不聚合。 | 保护内存和协议正确性。 |
| CL-024 | 凭证如何轮换？ | 每个渠道有 active/previous 版本和生效窗口；缓存 key 包含版本。 | 无停机轮换。 |

## 6. Traffic and resilience decisions

| ID | Question | Resolved decision | Rationale |
|---|---|---|---|
| CL-025 | 限流算法？ | Redis Lua 原子令牌桶/配额组合；支持多维 key。 | 支持突发和周期配额。 |
| CL-026 | Redis 故障时怎么办？ | 每条策略明确 FAIL_OPEN、FAIL_CLOSED、LOCAL_FALLBACK；抢票/登录/支付默认 CLOSED 或 LOCAL_FALLBACK。 | 不把故障行为藏在 catch 中。 |
| CL-027 | 本地并发限制如何实现？ | Reactor 兼容 Bulkhead，不阻塞 Event Loop，终止时释放。 | 修复旧 Semaphore 生命周期错误。 |
| CL-028 | 是否重试 POST？ | 默认不重试；只有显式允许且带 Idempotency-Key 时才可重试。 | 防止重复业务操作。 |
| CL-029 | Sentinel 还是 Resilience4j？ | 使用 Spring Cloud CircuitBreaker + Resilience4j；不同时维护 Sentinel。 | 减少重复治理栈。 |
| CL-030 | 限流/熔断错误状态？ | 429/503/504 等标准状态，并包含 Problem Details。 | 符合 HTTP、监控和客户端语义。 |

## 7. Gray release and protocol decisions

| ID | Question | Resolved decision | Rationale |
|---|---|---|---|
| CL-031 | 灰度分桶依据？ | userId/deviceId/channel/IP 中按策略优先级选择稳定 key；Murmur/xxHash 等稳定哈希。 | 同一用户稳定命中。 |
| CL-032 | 灰度上下文存哪里？ | `ServerWebExchange` attributes 和 Reactor Context。 | 不使用 ThreadLocal。 |
| CL-033 | WebSocket/SSE/下载如何处理？ | 明确标记 streaming；绕过 Body 解密/响应加密/缓存，只做可安全执行的认证与限流。 | 保持流协议。 |
| CL-034 | 响应缓存默认是否开启？ | 关闭；仅匿名 GET、明确 Cache-Control 和路由 opt-in。 | 防止泄漏私有响应。 |

## 8. Observability and operations decisions

| ID | Question | Resolved decision | Rationale |
|---|---|---|---|
| CL-035 | Trace 标准？ | W3C Trace Context + Micrometer Tracing/OTLP。 | 标准跨系统追踪。 |
| CL-036 | 日志是否记录 Body？ | 默认不记录；仅记录摘要、大小和 decisionCode，敏感 Header 强制脱敏。 | 降低泄漏风险。 |
| CL-037 | 审计如何落地？ | Kafka 异步发布，有界缓冲与失败指标；不得等待无限回调。 | 请求路径解耦。 |
| CL-038 | Actuator 如何开放？ | 独立管理端口，默认只开放 health/prometheus/info，管理网络+认证。 | 减少攻击面。 |
| CL-039 | 文档聚合是否公网开放？ | 否，仅内部启用；生产可关闭。 | 避免暴露 API 面。 |

## 9. Quality and deployment decisions

| ID | Question | Resolved decision | Rationale |
|---|---|---|---|
| CL-040 | 测试策略？ | 单元 + ArchUnit + WebTestClient + Testcontainers + 故障测试 + k6/Gatling。 | 覆盖逻辑、边界和运行特性。 |
| CL-041 | 阻塞检测？ | 首选 BlockHound（若与选定 Reactor 兼容）；否则使用 JFR/线程断言和静态禁止列表。 | 不把工具兼容性变成阻塞项。 |
| CL-042 | 部署目标？ | OCI 非 root 容器 + Kubernetes/Helm。 | 生产可运维。 |
| CL-043 | 是否需要数据库？ | 首版不需要。Redis 保存短期状态，Nacos 保存配置，Kafka 保存审计流。 | 网关无业务持久化。 |
| CL-044 | 性能目标如何定义？ | 使用 spec 中给出的统一基准环境和两类场景；上线前必须按真实硬件复测。 | 目标可自动验证且不冒充真实容量。 |

## 10. Environment values to supply later (non-blocking)

除仓库所有者授权的 `application-real-infra.yml` 本地虚拟机开发默认值外，以下生产值不得硬编码；实现时使用配置占位符和 Secret reference：

- OAuth issuer URI、audience、JWKS 缓存策略。
- Nacos server、namespace、group、认证信息。
- Redis 集群地址和 TLS。
- Kafka bootstrap servers、审计 topic、Schema Registry（若使用）。
- Channel credential service URL。
- Vault/KMS/Kubernetes Secret 选择。
- 可信代理 CIDR/正则、CORS 域名白名单。
- 管理端口、管理网段和管理客户端凭证。
- 生产 SLO 告警阈值与压测机器规格。

本地虚拟机默认值只用于 Codex 开发验证，不得复制到生产 profile、镜像或部署清单。其余值只影响部署，不改变领域与应用设计，因此不阻塞 `$speckit-implement`。
