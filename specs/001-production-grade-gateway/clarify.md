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
| CL-046 | 版本如何比较？ | `version` 使用 SemVer 2.0.0 precedence；正常发布必须高于历史最高已接受 precedence。precedence 相等（包括仅 build metadata 不同）视为同一准入版本，只有 checksum 相同才幂等，否则拒绝。 | 防止用 build metadata 绕过水位，并阻止同准入版本内容替换。 |
| CL-047 | 回滚如何触发？ | 只能显式使用 `ROLLBACK`，目标必须是本地 last-known-good 中版本与 checksum 均匹配的快照；回滚仍重新校验，且不降低历史最高版本水位。 | 既支持快速恢复，又避免低版本候选隐式绕过发布门禁。 |
| CL-048 | 校验何时构造领域包？ | 公开 `RoutePolicyValidationUseCase` 接收有界原始 JSON 候选，只返回按 path/code/message 稳定排序的安全结果；应用内部由同一 `RoutePolicyValidationService` 完成 schema、语义和 JCS/checksum 校验，只有无违规时才构造领域包并签发 package-private `ValidatedRoutePolicyDocument`，其中绑定精确 raw JSON、`RoutePolicyBundle` 和已验证 version/checksum。元数据不可读时为空。 | 让格式错误得到完整诊断，同时禁止普通 bundle 冒充完整校验产物，并避免可信产物泄漏到公开端口。 |
| CL-049 | 加密配置由哪个对象负责？ | 只有 `SecurityPolicy.requestEncryptionMode` 和 `responseEncryptionMode` 负责请求/响应加密；`LegacyCompatibility` 只负责旧错误包装、旧身份 Header 和 HTTP 200 兼容。 | 消除两套加密开关导致的矛盾配置和来源不明。 |
| CL-050 | 激活动作如何携带数据？ | 外部 `RoutePolicyPublicationUseCase` 的 PUBLISH 命令只携带有界 raw JSON 和 idempotency key；其应用服务内部完成验证后创建 package-private `ValidatedRoutePolicyDocument` 与 package-private `ActivateRoutePolicyCommand`，内部 PUBLISH 只能携带该可信产物。外部 ROLLBACK 只携带目标 version、checksum 和 idempotency key，candidate/bundle 必须为空，并按精确历史 raw JSON 重新校验。 | 不让 interfaces 或其他调用方构造、持有或回传“已验证”对象，从类型边界消除激活绕过。 |
| CL-051 | RuntimeSnapshotStore 最小能力是什么？ | 纯 Java 异步端口保存精确原始 JSON，支持 LKG 与 version+checksum 历史读取；正常发布以单一原子操作提交有限历史、LKG 和不可降低水位，回滚只更新 LKG/活动指针且不降低水位；读取结果不得由 bundle 反序列化重建。 | 消除分步写入导致的部分成功、恢复歧义和水位回退，并确保回滚可重新走完整校验。 |
| CL-052 | ReleaseTarget.versionLabel 是否必填？ | 可选，仅用于观测和审计；serviceId 与 metadataSelector 才是目标选择条件。 | 与领域构造器和 JSON contract 统一。 |
| CL-053 | 策略 map key 与 policyId 是否重复？ | 保留二者以区分外部引用和内部对象字段，但要求 trafficPolicies/canaryPolicies 的 map key 严格等于内部 policyId，并在语义校验中拒绝不一致。 | 消除别名引用导致的策略错配。 |
| CL-054 | CONNECT/TRACE 是否开放？ | 默认拒绝 CONNECT 和 TRACE；当前 specs 没有可测试的内部使用场景，因此 schema、领域路由和重试契约均不接受它们。 | 避免意外开放隧道或诊断能力。 |
| CL-055 | 激活幂等如何定义？ | 幂等键与模式及精确载荷的 SHA-256 指纹原子绑定；并发下同键同指纹只能有一个 claim owner，其余返回处理中，完成后重放原结果；同键不同指纹冲突。每次 claim/reclaim 签发新的 fencing token，complete/release 必须原子匹配键、指纹和 token，旧 owner 不得修改新租约。处理中租约、完成 TTL 和条目数均有有限正上限，终态可在重启后按 TTL 恢复，只有无持久化副作用的瞬时失败可释放 claim。 | 防止重复激活、键复用覆盖、租约过期后的旧 owner 覆盖、重启丢失语义和无界幂等状态。 |
| CL-056 | 管理刷新为何返回 202？ | 刷新是异步操作；`202 Accepted` 必须返回 operationId，并提供受相同权限保护的 operation status 查询。operation registry 默认处理中租约 10 分钟、完成 TTL 24 小时、最多 10,000 条，过期查询 404，容量耗尽不驱逐处理中记录而拒绝新操作。重启恢复未过期终态；非终态先与持久化幂等结果对账，租约结束仍无可证明终态时完成为 `SOURCE_UNAVAILABLE/OPERATION_INTERRUPTED`，不得自动重放激活。 | 让调用方能够区分排队、处理中、成功、拒绝与冲突，并使异步状态在容量、过期和重启下可预测。 |
| CL-057 | JSON Schema format 是否只作注解？ | 否。T022 使用 Draft 2020-12，并显式开启 format assertion；date-time、URI 等声明必须在测试向量中真正拒绝非法值。 | 避免校验器默认只注解 format 而未执行约束。 |
| CL-058 | 普通启动默认连接真实基础设施吗？ | 是。仓库所有者要求 `application.yml` 默认 `real-infra`，方便工作站直接使用本地虚拟机 Nacos、Redis、Kafka；普通构建测试必须显式使用 `local`/`test`，生产必须显式使用 `prod` 且不得继承开发值。 | 兼顾真实组件开发效率、构建可重复性和生产配置隔离。 |
| CL-059 | 策略数值只校验下限吗？ | 否。`DomainLimits`、领域构造器和 schema 使用同一硬上限：路由/每类策略 1,000，paths 16，小集合 64，quota windows 8，白名单 10,000，request/transform body 1 GiB/16 MiB，连接/响应超时 30 秒/5 分钟，retry 3 次/5 秒退避/30 秒预算，令牌或配额、本地并发/队列等均按 spec 表约束。 | 防止合法格式的极端配置造成内存、等待、重试或状态空间失控。 |
| CL-060 | 审计主体和客户端地址如何脱敏？ | 只能使用带 keyVersion 的 HMAC-SHA-256 伪名值对象；摘要为小写 64 位十六进制，诊断文本不得输出版本或摘要，任意 String/明文不得进入事件字段。 | 普通 SHA-256 对低熵标识可被字典反查，类型边界必须阻止误传明文。 |
| CL-061 | T025 与 T028 如何划分职责？ | T025 只负责 `RoutePolicyPublicationUseCase` 的 PUBLISH/ROLLBACK 应用编排、幂等、完整校验、SemVer admission 结果处理、`GatewayRuntimeSnapshot` 和进程内 `AtomicReference`，并使用 fake `RuntimeSnapshotStore` 测试；T028 才实现真实 `RuntimeSnapshotStore` 与真实 `PolicyActivationIdempotencyStore` adapter，独占原子提交、历史/LKG/最高水位、retention、损坏检测和重启恢复。 | 防止应用编排任务提前实现基础设施细节，也避免持久化任务重新实现发布规则。 |
| CL-062 | 发布与回滚在哪里完成线性化和运行时切换？ | `RuntimeSnapshotStore.commitPublication`/`commitRollback` 的原子提交是各自动作唯一线性化点，必须返回持久化单调 revision 与提交后最终 active document；PUBLISH/ROLLBACK 共用同一 revision。`AtomicReference` 只接受 revision 更高的提交结果，不按 SemVer 决定回滚覆盖。 | 持久化顺序成为跨并发和重启的一致事实，回滚旧 SemVer 仍能以更新 revision 安全生效。 |
| CL-063 | 持久化成功但幂等 complete 失败时能否 release？ | 不能。只有持久化提交前的无副作用瞬时失败可 release；提交成功后必须保留 claim，重试通过持久化提交/活动状态对账恢复，或命中同一幂等提交结果。 | 防止已生效发布被释放后再次执行，造成双重提交或错误覆盖。 |
| CL-064 | 发布用例如何表达处理中？ | 返回契约使用独立 operation status 区分 `IN_PROGRESS` 与 `COMPLETED`；处理中不携带 outcome、revision 或 `completedAt`，不得借用 `UNCHANGED`、`SOURCE_UNAVAILABLE` 或伪造完成时间。 | 防止调用方把尚未完成的操作缓存或审计为终态。 |
| CL-065 | 哪些结果必须携带 revision？ | `ACTIVATED`、`ROLLED_BACK`、`UNCHANGED` 等成功终态必须携带持久化 revision；`StoredActivationResult` 保存同一 revision，完成重放必须返回一致结果。 | 让内存切换、管理响应和幂等重放引用同一个持久化提交事实。 |
| CL-066 | 提交后如何在 active 已推进时恢复原操作？ | `RuntimeSnapshotStore` 在快照原子提交同一事务内保存 commit receipt；receipt 以独立不透明 `ActivationCommitReference` 索引并保存原 outcome、revision、最终 document 与持久化 `committedAt`。 | 仅查看当前 active 无法证明较早操作的真实提交结果。 |
| CL-067 | commit receipt 如何保留？ | receipt TTL 不得短于 activation completed TTL，并设置有限正最大条目数；容量策略不得删除仍受未过期完成记录引用的 receipt，也不得形成无界状态。 | 保证幂等完成记录有效期内可恢复，同时控制持久化容量。 |
| CL-068 | 激活操作指纹如何编码？ | 使用固定 V1 domain；每个字段按 4-byte unsigned big-endian 长度前缀加精确字节编码后整体 SHA-256。PUBLISH 编码模式与原始 UTF-8 JSON；ROLLBACK 编码模式、严格 version 与 lowercase checksum；禁止直接字符串拼接。 | 域分隔与长度边界消除不同字段组合产生同一字节串的歧义。 |
| CL-069 | GatewayRuntimeSnapshot 属于哪一层？ | 位于 application model 边界；只读查询端口返回 `Optional<GatewayRuntimeSnapshot>`，未初始化返回 empty，不制造默认策略。 | 保持 domain 纯净，并让启动未就绪状态显式可见。 |
| CL-070 | 请求应读取几次运行时快照？ | 请求开始时只读取一次 snapshot 对象，并通过请求作用域上下文贯穿全请求；不得在同一请求中反复读取 `AtomicReference`。 | 防止一次请求混用不同 revision 的路由和安全策略。 |
| CL-071 | revisioned snapshot 与 receipt 的时间来自哪里？ | `RevisionedActiveSnapshot` 和 commit receipt 都保存持久化 `committedAt`；该时间由原子提交事实产生，应用层不得用当前时间补造。 | 恢复、审计和幂等重放必须使用同一可信提交时间。 |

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
| CL-040 | 测试策略？ | 单元 + ArchUnit + WebTestClient + 真实组件集成 + 故障测试 + k6/Gatling；按 CL-082，真实 Nacos/Redis/Kafka 默认通过 `real-infra` 连接本地虚拟机，Testcontainers 仅为可选替代。 | 覆盖逻辑、边界和运行特性，同时避免把 Docker 作为工作站完成门禁。 |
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

## 11. Phase 3 task ownership correction (2026-08-30)

| ID | Question | Resolved decision | Rationale |
|---|---|---|---|
| CL-072 | T026 的 Nacos source 属于哪一层？ | `NacosRoutePolicySource` 固定位于 `infrastructure.nacos`，只读取并输出有界 raw JSON；不得构造 domain、调用发布用例或直接修改 runtime snapshot。 | 保持 source adapter 与应用发布编排、运行时切换的边界。 |
| CL-073 | Nacos 配置变更如何进入应用？ | Nacos 变更的入站 adapter 固定位于 `interfaces.config`，由其调用 `RoutePolicyPublicationUseCase`；`infrastructure` 不承担应用编排。该连接与失败指标、日志、审计由 T029 负责。 | 防止 outbound/source adapter 反向承载 application orchestration。 |
| CL-074 | T027 的 classpath/local source 与 T028 的 LKG 有何关系？ | T027 只提供运维配置的只读静态灾备 raw JSON，并使用与 T028 持久化 LKG 镜像不同的文件/目录和职责；不写回、不持久化、不恢复幂等状态。 | 防止静态 source 与持久化恢复状态互相覆盖或形成隐含第二存储。 |
| CL-075 | T028 真实 adapter 的范围是什么？ | T028 同时实现真实 `RuntimeSnapshotStore` 和真实 `PolicyActivationIdempotencyStore` adapter，只实现端口持久化语义；不重新实现 T025 的校验、SemVer admission、发布/回滚或幂等编排。 | 让应用规则由 T025 唯一拥有，基础设施只提供存储原子性。 |
| CL-076 | T029 是否实现 source、校验或 persistence？ | 否。T029 只连接来源事件、`RoutePolicyPublicationUseCase`、失败指标/日志/审计，并在失败或非法更新时保持旧 snapshot。 | 将故障传播和可观测性收口，避免重复实现已有组件。 |
| CL-077 | 集群共享状态的权威存储是什么？ | Redis 是 revision、历史、最高水位、commit receipt 和激活幂等状态的权威原子存储；本地完整性校验文件仅为 T028 管理的 LKG 启动灾备镜像，不是第二线性化点，且不得与 T027 文件/目录复用。 | 保证跨实例一致性并保留无 Redis 启动时的有限灾备能力。 |
| CL-078 | 普通构建是否依赖真实基础设施？ | 否。普通 `mvn -B -ntp clean verify` 必须保持外部基础设施无关；真实 Nacos/Redis 验证单独进行。 | 保持构建可重复和与外部环境隔离。 |
| CL-079 | 成功幂等完成记录如何关联提交回执？ | `StoredActivationResult` 的成功终态显式携带由 T025 application 生成的 `ActivationCommitReference`；同一引用同时传给快照原子提交和幂等 `complete`。T028 只保存/查找该引用，并在完成写入的原子操作中保证 receipt 过期时间不早于完成记录过期时间；不得由 infrastructure 重复推导 reference。 | 防止幂等完成记录无法证明其对应的提交事实，或因 receipt 提前过期导致提交后恢复失效。 |
| CL-080 | 启动恢复如何进入 application？ | 定义 `GatewayRuntimeSnapshotRecoveryUseCase` 入站用例：读取 `RuntimeSnapshotStore.loadLastKnownGood()`，对精确 raw JSON 重新执行完整校验，按持久化 revision 更新同一个 application `GatewayRuntimeSnapshot`；不产生新 revision、receipt 或幂等记录。由 T029 生命周期协调器调用，interfaces 不依赖 `application.port.out`。 | 让启动恢复复用完整安全校验且不伪造一次发布，保持 interfaces 与持久化端口的依赖方向。 |
| CL-081 | T029 如何生成来源事件幂等键？ | 固定 domain `damai.gateway.route-policy.source-event.v1`；对 sourceId 与精确 raw UTF-8 JSON 逐字段采用 4-byte unsigned big-endian 长度帧，整帧计算小写 SHA-256。sequence 只用于诊断，不进入键；相同来源和原文跨重启必须得到相同键，无候选状态不生成发布键。 | 消除事件重排、进程重启和 JSON 排版差异之外的歧义，并避免 source adapter 与发布幂等规则重复实现。 |
| CL-082 | 没有 Docker 时，真实组件集成测试使用什么环境？ | 采用方案 A：只有需要验证 Nacos、Redis、Kafka 真实组件语义的基础设施集成测试才激活 `real-infra`，通过 `application-real-infra.yml` 直接连接仓库所有者的本地虚拟机组件；Docker/Testcontainers 不是完成前提。普通单元、契约、ArchUnit、WebTestClient 测试和 `clean verify` 仍显式使用 `local`/`test` 并保持外部基础设施无关。真实组件测试使用唯一命名空间且只清理自身数据，禁止清空共享 Redis、覆盖共享 Nacos 配置或删除非本测试 Kafka topic；各组件结果分别报告。 | 在无 Docker 的工作站上仍取得真实协议和原子性证据，同时保持普通构建可重复并保护共享开发基础设施。 |
| CL-083 | T029 如何在不依赖 port.out 的前提下记录控制面审计？ | 使用判别式 `AuditFact` 公共边界；请求态 `GatewayAuditEvent` 的全部强校验保持不变，控制面使用独立 `ControlPlaneAuditEvent`。T029 只调用 `AuditRecordingUseCase`，其 application provider 再调用 `AuditEventPublisher`。 | 类型边界阻止伪造 HTTP 请求字段，同时保持 `interfaces -> application -> domain`。 |
| CL-084 | T080 未实施时审计用例如何注入和失败？ | application 提供无缓存、无重试的 `AuditRecordingService`；composition root 在没有 publisher 时注入显式 unavailable provider，每次立即返回 `OUTLET_UNAVAILABLE`。安装 T080 后注入其有界 `tryPublish` adapter。T029 按 accepted/unavailable/saturated/failure 记录低基数指标和安全日志，禁止静默成功或递归审计。 | 让 T029 可先实施且不会以无界内存补偿缺失 Kafka，也不会把基础设施端口暴露给 interfaces。 |
| CL-085 | 配置生命周期事件如何映射审计和观测？ | ACTIVATED/UNCHANGED/RECOVERED 分别映射 CONFIG_CHANGED + CONFIG_ACTIVATED/CONFIG_UNCHANGED/CONFIG_RECOVERED；EMPTY 映射 CONFIG_REJECTED + CONFIG_EMPTY；来源/发布/恢复校验拒绝映射 CONFIG_REJECTED + CONFIG_REJECTED；来源不可用、发布异常或 SOURCE_UNAVAILABLE、恢复存储失败映射 DEPENDENCY_FAILURE + DEPENDENCY_FAILURE。IN_PROGRESS、恢复 EMPTY/STALE 仅记录低基数状态观测，不伪造终态审计。 | 保持结果可检索且不会为尚未完成或未发生变化的动作制造完成事实。 |
| CL-086 | sourceId 和配置内容可进入哪些观测面？ | 原始 sourceId 只在 T029 映射为安全 `ControlPlaneAuditSourceReference` 时短暂存在，禁止作为审计字段或指标 tag；指标只使用 operation/source status/outcome/audit recording status 等枚举。raw JSON、checksum 之外的原始配置、凭据和地址不得进入日志或审计。 | 控制日志泄漏和指标基数。 |
| CL-087 | 合法 sourceId 如何兼容控制面审计字段？ | 新增 `ControlPlaneAuditSourceReference`。固定 domain 为 `damai.gateway.route-policy.audit-source-reference.v1`，帧为 `[domain, exactSourceId]`，每字段采用 4-byte unsigned big-endian 长度与精确 UTF-8 字节，摘要为 lowercase SHA-256，外部值为 `source:v1:<64 位小写摘要>`。T029 只在事实构造阶段完成总定义映射；`ControlPlaneAuditEvent` 只接受 typed `sourceReference`，事实映射失败计 `FACT_MAPPING_FAILURE`，不调用出口、不改变发布结果或 snapshot。 | 保留 T026/T027 的 1～256 sourceId 值域，同时消除审计安全标识正则与来源事件合法域不兼容的 HIGH blocker。 |
| CL-088 | T030 是否已具备可实施的 path provider→consumer 契约？ | 否，HIGH blocker。schema/domain 只验证以 `/` 开头，Spring Gateway 4.1.4 在 admission 时使用 Spring 6.1.8 `PathPatternParser`，两者值域不可证明可组合。path 必须在 T025 持久化提交前由框架无关、有界、确定性的兼容 grammar 校验；需未来显式重新授权 T023（必要时连同 T022 schema/vector）和 T025 的最小修复，本切片不改其实现、描述或完成状态。 | 防止已持久化并 application-CAS 激活的 snapshot 到 Spring admission 才首次失败。 |
| CL-089 | snapshot 安装如何触发并线性化 Spring route cache 刷新？ | 解阻后的最小契约是在 `application.port.out` 定义 framework-neutral 安装通知，T025 仅在更高 revision snapshot CAS 成功后用于 publication、rollback、startup recovery；`infrastructure.gateway` 单飞发送非 scoped `RefreshRoutesEvent` 并合并最高 pending revision，成功 `RefreshRoutesResultEvent` 后才推进可见 route revision。通知/刷新失败保留旧完整 route cache。snapshot durable commit/application CAS 与 Spring cache whole-entry swap 是不同事实。 | Spring 事件无 revision；无单飞/合并会发生并发刷新乱序倒退，scoped refresh 失败路径也不满足完整表保留。 |
| CL-090 | T030/T031/T032 的最终职责和顺序是什么？ | T030 独占显式 RouteDefinition 映射、刷新协调和真实请求匹配证明；T031 只提供 `/damai/{service}/**` + `StripPrefix=2` 配置示例与证明，不承担刷新；T032 必须在 T030/T031 后最后执行。Phase 3 顺序固定为 `T025 → T028 → T029 → T030 → T031 → T032`。 | 防止把刷新机制转移到示例任务或在运行时适配器完成前执行跨任务收口。 |
