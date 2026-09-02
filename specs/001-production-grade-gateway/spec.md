# Feature Specification: Production-Grade Damai API Gateway

**Feature Branch**: `001-production-grade-gateway`  
**Created**: 2026-08-25  
**Status**: Phase 3 T022–T029 complete; T030–T032 尚未完成
**Input**: 从零实现一个生产级 API Gateway，保留原网关的路由、服务发现、渠道验签、报文加解密、登录校验、接口限流、灰度路由、审计、文档聚合等能力；补齐现代网关常用能力；消除旧实现中的安全绕过、阻塞调用、ThreadLocal、错误限流、过度聚合响应体、错误 HTTP 语义等问题。

## Clarifications

### Session 2026-08-29

- Q: T025 与 T028 如何划分发布、回滚、运行时切换和持久化职责？ → A: T025 负责 `RoutePolicyPublicationUseCase` 的 PUBLISH/ROLLBACK 应用编排、幂等、校验、SemVer admission 结果处理、`GatewayRuntimeSnapshot` 与进程内 `AtomicReference`，并只用 fake `RuntimeSnapshotStore` 测试；T028 独占真实 `RuntimeSnapshotStore` 持久化 adapter 和真实 `PolicyActivationIdempotencyStore` adapter，负责原子提交、历史/LKG/最高水位、共享单调 revision、retention、损坏检测和重启恢复。持久化原子提交是两种动作的唯一线性化点，提交结果必须返回持久化 revision 与最终 active document；进程内快照只接受更高 revision。提交成功后幂等 `complete` 失败不得 `release`，重试必须恢复或命中已提交结果。

### Session 2026-08-30

- Q: T025 实施前，处理中状态、成功 revision、提交恢复凭据、操作指纹和请求快照读取还必须满足哪些契约？ → A: `RoutePolicyPublicationUseCase` 必须以独立状态区分 `IN_PROGRESS` 与终态，处理中不得伪造终态 outcome 或 `completedAt`；成功终态及幂等完成记录必须携带持久化 revision。`RuntimeSnapshotStore` 必须在快照提交事务内保存带不透明 `ActivationCommitReference` 的有界 commit receipt，以恢复原 outcome、revision、document 与 `committedAt`；receipt TTL 不短于 activation completed TTL。操作指纹使用 V1 域分隔、长度前缀的确定性字节帧。`GatewayRuntimeSnapshot` 属于 application model，只读查询返回 `Optional`；请求开始只读一次并贯穿全请求。revisioned snapshot 与 receipt 都携带持久化 `committedAt`。

### Session 2026-08-30 — Phase 3 task ownership correction

- `T026` 的 `NacosRoutePolicySource` 只能位于 `infrastructure.nacos`，职责是通过 Nacos 读取并输出有界、未经信任的 raw JSON；它不得构造 domain 对象，不得调用发布用例，也不得直接修改 runtime snapshot。
- Nacos 配置变更的入站 adapter 位于 `interfaces.config`。它接收来源事件、调用 `RoutePolicyPublicationUseCase`，并把结果交给应用边界；不得把应用编排或发布决策放进 `infrastructure`。
- `T027` 的 classpath/local source 是运维配置提供的只读静态灾备输入，仅输出有界 raw JSON。它使用与 `T028` 持久化 LKG 镜像不同的文件/目录和生命周期，不负责写回、持久化快照或恢复幂等状态。
- `T028` 同时实现真实 `RuntimeSnapshotStore` adapter 与真实 `PolicyActivationIdempotencyStore` adapter，只实现端口规定的持久化语义。它不得重新实现 `T025` 的校验、SemVer admission、发布/回滚编排、幂等流程或 `GatewayRuntimeSnapshot`/`AtomicReference` 运行时切换。
- `T029` 负责把 Nacos/local 来源事件、`RoutePolicyPublicationUseCase` 以及失败指标、结构化日志和审计事件连接起来；它不得重新实现 source、校验器或 persistence。来源失败/非法输入必须保留当前有效 snapshot 并按既定观测契约记录。
- Redis 是集群共享的 revision、历史、最高水位、commit receipt 和激活幂等状态的权威原子存储；T028 使用原子事务/脚本形成唯一线性化点。本地完整性校验文件只能作为 T028 管理的 LKG 启动灾备镜像，不得成为第二个线性化点，也不得与 T027 的静态输入共用文件或目录。
- 普通 `mvn -B -ntp clean verify` 必须保持外部基础设施无关；Nacos、Redis 等真实组件验证不改变普通构建的隔离边界。

### Session 2026-08-31 — Phase 3 cross-task contract closure

- `StoredActivationResult` 的成功终态必须显式携带生成该提交回执的 `ActivationCommitReference`；T025 在 application 内生成一次并把同一引用同时交给 `RuntimeSnapshotStore` 原子提交和幂等 `complete`。T028 只能持久化、校验和按调用方提供的引用查找 receipt，不得从幂等键、fingerprint、version、checksum 或 revision 重复推导 application 私有 reference。幂等完成写入时必须在同一原子操作中保证对应 receipt 的过期时间不早于该完成记录的过期时间；receipt 不存在、已过期或无法满足覆盖关系时，完成失败且不得释放已发生持久化提交的 claim。
- application 必须提供启动恢复入站用例 `GatewayRuntimeSnapshotRecoveryUseCase`。其实现调用 `RuntimeSnapshotStore.loadLastKnownGood()`，对返回的精确 raw JSON 重新执行完整 schema、映射、语义和 JCS/checksum 校验，并以持久化 `revision` 更新 T025 持有的同一个 `GatewayRuntimeSnapshot`；空、不可用或非法快照保留当前有效 snapshot。恢复不得分配新 revision、写入 receipt 或创建/完成幂等记录。T029 生命周期协调器只依赖该 `application.port.in` 用例调用恢复；interfaces 不得依赖 `application.port.out`。
- T029 对带候选的 `RoutePolicySourceEvent` 使用固定 `SOURCE_EVENT_KEY_V1_DOMAIN = "damai.gateway.route-policy.source-event.v1"` 生成来源事件幂等键：按 `[domain, sourceId, exactRawJson]` 顺序逐字段编码，每个字段使用精确 UTF-8 字节和 4-byte unsigned big-endian 长度前缀，对完整帧计算小写 SHA-256。`sequence` 不进入帧，只用于事件诊断和到达顺序；sourceId 与精确原文相同的事件必须跨重启得到相同键，任何原文空白或来源变化都必须改变键。EMPTY/REJECTED/UNAVAILABLE 等无候选事件不生成发布幂等键。
- 控制面审计不得直接保存 `RoutePolicySourceEvent.sourceId`。T029 使用 `ControlPlaneAuditSourceReference` 将固定域 `damai.gateway.route-policy.audit-source-reference.v1` 与精确 sourceId 组成逐字段 4-byte unsigned big-endian 长度前缀、精确 UTF-8 帧，计算 lowercase SHA-256，并以 `source:v1:<64 位小写摘要>` 保存。该映射对既有合法 sourceId 值域（包括 `/`、`@`、Unicode、长度 1 和 256）总定义；同一 sourceId 跨实例/重启稳定，任一字节变化则引用变化。`ControlPlaneAuditEvent` 的字段语义改为安全 `sourceReference`，不得在 toString、日志或指标中输出原始 sourceId。

### Session 2026-08-31 — Real-infrastructure integration testing

- Q: 后续集成测试是否全部依赖 `application-real-infra.yml`？ → A: 只有需要验证 Nacos、Redis、Kafka 等真实组件语义的基础设施集成测试才必须激活 `real-infra` 并直接连接仓库所有者的本地虚拟机组件；Docker/Testcontainers 不是此类测试的完成前提。普通单元、契约、ArchUnit、WebTestClient 测试及 `mvn -B -ntp clean verify` 必须显式使用 `local`/`test` 并保持外部基础设施无关。真实组件测试必须使用唯一测试命名空间、只清理自身数据并分别报告每个组件结果，禁止清空共享 Redis、覆盖共享 Nacos 配置或删除非本测试 Kafka topic。

### Session 2026-09-01 — T030 route runtime contract closure

- Q: T030 能否仅从既有 `GatewayRuntimeSnapshotQuery` 映射并刷新 Spring Gateway 4.1.4 路由？ → A: 不能，当前为 HIGH blocker。既有 path 只校验以 `/` 开头，不能证明全部合法输出可被 Spring 6.1.8 `PathPatternParser` 接受，而且 T025 的 snapshot CAS 没有携带 revision 的框架无关安装通知接缝。候选实现前必须由用户显式重新授权最小 T023/T025 前置修复；本切片不修改既有 Java、任务描述或完成状态。
- Q: T030 解阻后的 RouteDefinition 与刷新契约是什么？ → A: 仅 enabled route 一对一生成 definition；多 path 放入同一 Path predicate 作 OR；methods 固定顺序且空集合展开七种安全方法；StripPrefix 仅正数生成；空快照输出空表；每张表只查询一次 snapshot。application 成功安装后经 `application.port.out` 通知，`infrastructure.gateway` 以非 scoped `RefreshRoutesEvent` 单飞并合并最高 revision，成功 `RefreshRoutesResultEvent` 后才推进 route-cache 可见 revision，任何映射/刷新失败保留旧完整表。snapshot commit/CAS 与 route-cache swap 是两个不同线性化事实。

## 1. Scope

### 1.1 In scope

- 基于 Spring Cloud Gateway Server WebFlux 的独立网关服务。
- Nacos 服务发现与配置中心适配，提供本地静态配置回退。
- 版本化、可校验、可原子切换、可回滚的动态路由与策略配置。
- OAuth 2.0 Resource Server JWT 认证，以及兼容旧系统的 Redis Session/Legacy Token 认证适配器。
- 路由级 RBAC/Scope 授权。
- 渠道凭证缓存、请求验签、防重放、请求解密与响应加密。
- 原有加密协议兼容模式与新的混合加密协议。
- 多维度分布式限流、本地并发隔离、超时、熔断、安全重试与降级。
- 灰度/金丝雀路由、稳定分桶和白名单路由。
- 标准 HTTP 错误状态、Problem Details 错误响应，以及按路由启用的旧响应包装兼容模式。
- W3C Trace Context、结构化日志、Prometheus 指标、OpenTelemetry/Micrometer Tracing。
- Kafka 异步审计事件。
- Actuator 管理面隔离、内部管理 API、OpenAPI 文档聚合。
- WebSocket、SSE、文件上传下载与普通流式响应的安全透传。
- Docker、Kubernetes/Helm、CI、安全扫描、SBOM、性能压测和故障测试。

### 1.2 Out of scope

- 自建 OAuth 2.0/OIDC 授权服务器。
- 在 Java 网关中实现完整商业 WAF、DDoS 清洗或高级 Bot 检测；这些能力应由 CDN、云 WAF、Ingress 或 Service Mesh 提供。
- 图形化路由管理后台。
- 在网关中保存业务订单、节目、用户等业务数据。
- 在网关中实现业务幂等；网关只约束重试行为并透传 `Idempotency-Key`。
- 对 gRPC、Dubbo 等非 HTTP 协议进行协议转换；首版只支持 HTTP/1.1、HTTP/2、WebSocket 和 SSE。

## 2. User Scenarios & Acceptance

### US1 — Operator publishes routes safely (Priority P1)

运维人员能够通过 Nacos 或受保护的管理端点发布路由/策略包。网关必须先校验配置，只有完整有效的版本才可原子生效；无效版本不得影响当前流量，重启后可恢复最后一个有效版本。

**Acceptance**

1. 新策略包通过 JSON Schema 和语义校验后才可激活。
2. 激活过程对请求不可见，任何时刻只使用完整的旧版本或完整的新版本。
3. 拉取失败或新版本无效时继续使用 last-known-good 版本并告警。
4. 可查看当前生效版本、校验结果和最近失败原因。

### US2 — Client accesses a protected API (Priority P1)

客户端访问受保护路由时，网关清除伪造的内部头、验证 JWT 或旧 Token/Session、检查角色/Scope、生成可信身份上下文并转发下游。

**Acceptance**

1. 客户端自带的 `X-Internal-*`、`X-User-*`、旧 `no_verify` 等头会被删除。
2. 不存在任何由外部 Header 控制的免鉴权路径。
3. JWT 验证签名、issuer、audience、exp、nbf；JWK 可轮换。
4. 旧 Token 模式只在显式配置的兼容路由启用。
5. 未认证返回 401，无权限返回 403，不使用 HTTP 200 表示安全错误。

### US3 — Partner sends signed/encrypted requests (Priority P1)

第三方渠道能够按渠道凭证签名并加密请求。网关验证渠道、时间戳、nonce 和签名，解密业务体；响应按路由策略选择明文、旧协议加密或新协议加密。

**Acceptance**

1. nonce 在有效窗口内只能使用一次。
2. 时间戳超出允许偏差时拒绝请求。
3. 签名覆盖规范化后的方法、路径、查询、时间戳、nonce、内容摘要和渠道标识。
4. 凭证支持版本号、启用时间、过渡期和轮换。
5. 超大请求、流式请求、WebSocket/SSE 不允许进入全量 Body 聚合加密流程。

### US4 — Traffic spike is contained (Priority P1)

系统在抢票高峰时按照 route、channel、principal、IP、device 等维度组合限流，并使用本地并发隔离保护事件循环和下游。

**Acceptance**

1. Redis Lua 原子执行分布式令牌桶/配额判断。
2. 每个策略明确 `FAIL_OPEN`、`FAIL_CLOSED` 或 `LOCAL_FALLBACK`。
3. 默认缺少限流 key 时拒绝敏感路由，而不是静默放行。
4. 并发隔离不阻塞 Netty Event Loop，许可在响应式链终止时释放。
5. 限流返回 429、`Retry-After` 和可追踪的策略编号。

### US5 — Downstream failure is isolated (Priority P1)

下游超时、连接失败或错误率升高时，网关按照路由策略执行连接/响应超时、熔断和降级；仅对安全、幂等请求执行有限重试。

**Acceptance**

1. GET/HEAD 等幂等方法可按策略重试；POST 默认不重试。
2. POST 只有显式策略、`Idempotency-Key` 和可证明安全时才允许重试。
3. 熔断、超时和重试均有 route 级指标。
4. 降级响应保留正确 HTTP 状态和 traceId。

### US6 — Canary traffic is deterministic (Priority P2)

运维人员能够按用户、设备、渠道、Header 白名单或百分比配置灰度路由；同一稳定标识在策略版本不变时持续命中同一组。

**Acceptance**

1. 使用稳定哈希，不使用 ThreadLocal 保存请求上下文。
2. 灰度信息放入 `ServerWebExchange` attributes/Reactor Context。
3. 缺少稳定标识时按明确回退规则处理。
4. 可快速将灰度比例切回 0%，无需重启。

### US7 — Operations can observe and diagnose the gateway (Priority P1)

运维人员能够通过指标、日志、Trace 和健康检查定位路由、认证、限流、熔断、配置刷新和下游问题。

**Acceptance**

1. 暴露低基数 route 级指标，不把原始 URL、userId、IP 作为默认标签。
2. 日志为结构化 JSON，包含 traceId、routeId、status、latency、decision code，但不记录 Token、密钥或明文敏感 Body。
3. Actuator 使用独立管理端口，只暴露经过授权的必要端点。
4. readiness 能反映配置、Redis、服务发现等关键依赖的可用状态；liveness 不依赖外部服务。

## 3. Functional Requirements

### Routing and configuration

- **FR-001** 网关必须支持显式路由、路径改写、服务发现和 Spring Cloud LoadBalancer。
- **FR-002** 默认服务发现实现为 Nacos，必须提供本地静态 URI 的开发/灾备模式。
- **FR-003** 路由和策略必须以版本化 `RoutePolicyBundle` 发布并进行 schema、引用完整性和安全语义校验。
- **FR-004** 配置刷新必须原子切换，并保存 last-known-good 快照和校验失败信息。
- **FR-005** 路由必须支持 `/damai/{service}/**`、`StripPrefix=2` 等旧路径兼容配置，但不得把所有注册中心服务自动暴露到公网。

#### Policy bundle contract and lifecycle

- 外部 `contracts/route-policy.schema.json` 是 `RoutePolicyBundle` 的唯一 JSON contract。字段名、嵌套结构、布尔开关和字段来源必须一一映射；时间值在 JSON 中使用 `*Millis`，构造成领域 `Duration`，不能由适配器另造同义字段。
- `SecurityPolicy` 必须包含 `authenticationMode`，且值只能是 `PUBLIC`、`JWT`、`LEGACY_SESSION` 或 `JWT_OR_LEGACY`；领域模型没有无参认证策略。`LegacyCompatibility` 只包含 `legacyErrorEnvelope`、`legacyIdentityHeaders`、`forceHttp200Errors`，不拥有任何加密开关。
- 请求和响应加密唯一来源分别是 `SecurityPolicy.requestEncryptionMode` 与 `SecurityPolicy.responseEncryptionMode`。不得新增或读取 `LegacyCompatibility`、路由或协议对象中的第二套加密开关。
- 校验和是 `SHA-256` 的小写 64 位十六进制文本，计算输入为去掉顶层 `checksum` 字段后的整个 JSON 文档：UTF-8 编码，按 RFC 8785/JCS 规范化对象键和值，数组顺序保持不变，不注入 schema `default`，再计算摘要。候选文档在 schema 阶段可以没有 checksum；进入可激活的 `RoutePolicyBundle` 前必须有且校验通过。
- `version` 使用 SemVer 2.0.0。正常发布按 SemVer precedence 比较：只有高于历史最高已接受 precedence 的候选才能激活；precedence 相等（包括仅 build metadata 不同）的候选视为同一准入版本，只有 checksum 相同才作为幂等重复，否则冲突；低版本不得隐式回滚。
- 公开 `RoutePolicyValidationUseCase` 只执行 validate-only 并返回安全 `ValidationResult`，不得向 interfaces 或其他调用方暴露 raw JSON、领域 bundle 或可信产物。外部 `PUBLISH` 通过 `RoutePolicyPublicationUseCase` 提交有界 raw JSON 与 `idempotencyKey`；其 `application.service.routing` 实现先完成 schema、映射、语义和 JCS/checksum 全量校验，再在同包内部签发只读且 package-private 的 `ValidatedRoutePolicyDocument`，并创建 package-private `ActivateRoutePolicyCommand`。内部 PUBLISH 命令只能携带该可信产物，不能携带普通 `RoutePolicyBundle` 或 raw candidate，因此调用方不能绕过校验。外部 `ROLLBACK` 只能携带目标 `version`、目标 `checksum` 和 `idempotencyKey`，不得携带 bundle；应用层必须按 version+checksum 从可信本地历史快照加载精确原始 JSON，重新签发可信产物后原子替换 active snapshot。可信产物、内部激活命令、构造器和签发入口均不得成为 `application.port.in` 的公开契约。
- T025 的应用服务负责 PUBLISH/ROLLBACK 编排、幂等、完整校验、SemVer admission 结果处理、构造不可变 `GatewayRuntimeSnapshot` 和维护进程内 `AtomicReference`；它依赖 `RuntimeSnapshotStore` 端口，测试只使用 fake store，不实现真实持久化。T028 实现真实 `RuntimeSnapshotStore` 与真实 `PolicyActivationIdempotencyStore` adapter，并负责原子提交、历史、last-known-good、最高版本水位、retention、损坏检测和重启恢复。
- 已接受快照必须保留未经反向序列化改写的原始 JSON。`RuntimeSnapshotStore.commitPublication` 与 `commitRollback` 的原子提交分别是 PUBLISH 与 ROLLBACK 的唯一线性化点；正常发布必须在一次提交中更新有限历史、last-known-good、最高版本水位和活动指针，显式回滚只更新 last-known-good/活动指针且绝不降低最高版本水位。两种提交必须返回持久化单调 `revision` 与提交后最终 active document；PUBLISH 和 ROLLBACK 共用同一条 revision 序列。
- 进程内 `AtomicReference<GatewayRuntimeSnapshot>` 只能用提交结果中的最终 active document 构造候选快照，并且只在持久化 `revision` 严格高于当前 revision 时替换；不得按 SemVer 判断回滚能否覆盖，也不得在存储提交前切换。
- 激活幂等键必须与动作及精确载荷指纹原子绑定：同键同指纹在处理中返回处理中状态，完成后返回先前结果；同键不同指纹返回冲突。每次首次 claim 或租约到期后的重新 claim 都必须获得新的不透明 fencing token；`complete`/`release` 必须原子比较键、指纹和 token，旧 owner 即使稍后恢复也不能结束或释放新 owner 的租约。处理中租约、完成记录 TTL 和最大条目数均必须为有限正值。只有存储提交尚未成功的瞬时失败才可 `release`；一旦原子提交成功，即使幂等 `complete` 失败也不得 `release`，重试必须通过持久化提交/活动状态对账安全恢复，或命中同一幂等提交结果。
- `RoutePolicyPublicationUseCase` 的返回契约必须以独立 operation status 区分 `IN_PROGRESS` 与 `COMPLETED`。`IN_PROGRESS` 不得携带 `ActivationOutcome`、revision 或 `completedAt`，不得用 `UNCHANGED`、`SOURCE_UNAVAILABLE` 或伪造完成时间冒充处理中；只有 `COMPLETED` 才携带终态结果。
- `ACTIVATED`、`ROLLED_BACK`、`UNCHANGED` 等成功终态必须携带持久化 revision；幂等存储的 `StoredActivationResult` 对这些终态也必须保存同一 revision，完成重放不得改变 outcome、version、checksum、revision、decisionCode 或完成时间。
- `RuntimeSnapshotStore` 必须在活动快照原子提交的同一持久化事务内保存有界 commit receipt。receipt 使用与幂等键、请求指纹分离的不透明 `ActivationCommitReference`，并保存原提交的 outcome、revision、最终 `StoredRoutePolicyDocument` 和持久化 `committedAt`；即使活动快照已被后续提交推进，仍必须能按该 reference 恢复原提交事实。`RevisionedActiveSnapshot` 同样必须携带该持久化 `committedAt`，不得由应用层伪造。
- commit receipt 的 retention/TTL 不得短于 activation completed TTL，且必须有有限正最大条目数；容量耗尽不得静默形成无界状态或删除仍受完成记录引用的 receipt。
- 激活操作指纹的输入为版本化、域分隔且带长度前缀的确定性字节帧：固定 V1 domain 后，每个字段均以 4-byte unsigned big-endian 长度加精确字节编码。PUBLISH 字段为模式与未经改写的原始 UTF-8 JSON；ROLLBACK 字段为模式、严格 SemVer version 与 lowercase checksum。对整帧计算 SHA-256；禁止无长度边界的字符串直接拼接。
- `GatewayRuntimeSnapshot` 位于 application model 边界，不进入 domain；只读快照查询端口返回 `Optional<GatewayRuntimeSnapshot>`，未初始化时返回 empty，禁止制造默认策略。请求调用方必须在请求开始时只读取一次 snapshot 对象，并通过请求作用域上下文贯穿整个请求；同一请求不得反复读取底层 `AtomicReference`。
- T030 路由运行时契约见 `contracts/t030-route-runtime-contract.md`。当前 path 合法输出集合不是 Spring PathPattern consumer 输入集合的子集，且 snapshot 安装缺少 revision 通知接缝，因此契约状态为 BLOCKED。解阻前不得实施 T030；不得把 T030 的 Spring admission 当作首次 path 校验。未来解阻后只允许显式 enabled routes，并以完整表替换 Spring route cache；映射或刷新失败保留上一张完整表，Discovery Locator 始终关闭。
- `ReleaseTarget.versionLabel` 是可选观测元数据；`trafficPolicies` 与 `canaryPolicies` 的 map key 必须分别等于内部 `policyId`，该等式属于 schema 之后的语义校验。没有经批准的内部 CONNECT/TRACE 场景，因此路由和重试策略默认拒绝这两个方法。
- 策略校验入站边界接收有大小上限的原始 JSON 候选文档，先返回所有 schema/语义违规，再允许构造成领域包；违规项按 `path`、`code`、`message` 升序稳定排序，不能在首个错误处短路。版本或 checksum 尚不可读时在校验结果中省略对应字段。
- 对外 `ValidationResult` 只包含 valid、可安全读取的 version/checksum 摘要和稳定排序的违规项；可信 raw JSON 与 bundle 不进入管理响应。校验失败通过携带该安全结果的应用异常返回。

#### Phase 3 source and persistence boundaries

- `T026` 的 `infrastructure.nacos.NacosRoutePolicySource` 与 `T027` 的 classpath/local source 都是 source adapter，只能产生有界 raw JSON；它们不构造 domain、不写 runtime snapshot，也不承担发布编排。Nacos 变更事件的入站 adapter 放在 `interfaces.config`，由 T029 调用 `RoutePolicyPublicationUseCase`。
- `T027` 的静态运维灾备输入必须使用独立的文件/目录，不得复用 `T028` 的持久化 LKG 文件/目录。后者是启动恢复镜像，不是 source input。
- `T028` 的 Redis 持久化 adapter 对集群共享的 revision、历史、最高水位、receipt 和激活幂等状态提供权威原子语义；本地完整性校验 LKG 文件只用于启动灾备，不能形成第二个可见生效或线性化点。
- `T029` 只连接来源事件、发布用例与失败指标/日志/审计；无效更新或来源故障继续使用当前有效 snapshot，并把失败作为可观测结果传播。
- T029 的审计只能调用 `application.port.in.audit.AuditRecordingUseCase`，不得从
  `interfaces.config` 依赖 `AuditEventPublisher`。审计公共边界采用判别式 `AuditFact`：
  `GatewayAuditEvent` 继续强制请求态 trace/request/route/HTTP/policy 字段，独立的
  `ControlPlaneAuditEvent` 只表达来源发布与启动恢复，禁止伪造任何请求态字段。
- `AuditRecordingUseCase` 的 application provider 对审计出口只做一次非阻塞有界接纳尝试，
  不缓存、不重试、不等待 Kafka。T080 未安装时必须可注入显式 unavailable provider，并立即
  返回 `OUTLET_UNAVAILABLE`；出口饱和、不可用或异常分别返回稳定低基数状态，由 T029 写指标
  和安全结构化日志。不得静默成功，也不得为审计出口失败递归产生审计事件。
- `ControlPlaneAuditEvent` 只允许有界 operation/outcome、可选安全 sourceReference/sequence、真实可读的
  configVersion/checksum 和持久化 revision。原始 sourceId 只在 T029 映射阶段短暂存在，不得直接
  进入审计事实或成为指标 tag；raw JSON、
  checksum 之外的配置内容、凭据和地址不得进入指标、日志或审计。T080 负责 Kafka adapter、
  有界 buffer、发送 timeout、失败指标和真实 Kafka 证据；T029 不负责 broker 传输。
- T029 的可用来源事件必须先按 `contracts/phase3-cross-task-contracts.md` 计算稳定来源事件幂等键，再把原始候选与该键交给 `RoutePolicyPublicationUseCase`；source adapter 只提供 sourceId、sequence 和精确 raw JSON，不参与幂等键或提交回执生成。事实构造失败使用独立低基数 `FACT_MAPPING_FAILURE` 观测，不归类为 `OUTLET_FAILURE`；仅在事实成功构造后审计用例抛异常、返回 null 或返回 `OUTLET_FAILURE` 时记录出口失败。
- 启动恢复由 T029 生命周期协调器调用 `GatewayRuntimeSnapshotRecoveryUseCase` 完成；恢复服务只消费 `RuntimeSnapshotStore.loadLastKnownGood()` 的持久化事实并更新既有 application snapshot，不把恢复伪装成发布、回滚或来源事件。

统一硬上限由 `DomainLimits`、领域构造器与 JSON Schema 同时执行，外部策略不得提高：

| 范围 | 硬上限 |
|---|---:|
| 单 bundle 路由数 / 每类 policy 数 | 1,000 / 1,000 |
| 单路由 paths / 小集合 / quota windows | 16 / 64 / 8 |
| 灰度单类白名单 / target metadata selectors | 10,000 / 32 |
| 请求体 / 可聚合响应转换体 | 1 GiB / 16 MiB |
| connect / response timeout | 30 s / 5 min |
| retry 总尝试 / 单次 backoff-jitter / 总预算 | 3 / 5 s / 30 s |
| circuit sliding window / 相关时长 | 1,000 / 5 min |
| token replenish / bucket 或 quota | 1,000,000 每秒 / 1,000,000,000 |
| quota window | 7 天 |
| 本地并发 / 等待 / queue | 100,000 / 30 s / 100,000 |

路由 URI 的 schema 必须启用 `format: uri` assertion；领域语义只允许 `lb`/`https`、有效 host，且拒绝 user-info、query 和 fragment。

### Request trust boundary

- **FR-006** 网关必须在所有认证逻辑之前删除外部可伪造的内部 Header。
- **FR-007** 网关必须生成/透传 W3C `traceparent`，并生成独立 `requestId`。
- **FR-008** 网关必须只信任来自配置的可信代理地址，并按可信代理链解析客户端 IP。
- **FR-009** 网关必须支持全局和路由级 CORS 白名单、Header/URI/Body 大小限制和 Content-Type 约束。
- **FR-010** 网关必须配置安全响应头，并允许路由级覆盖。

### Authentication and authorization

- **FR-011** 默认认证模式必须是 Spring Security Reactive OAuth 2.0 Resource Server JWT。
- **FR-012** JWT 必须验证 issuer、audience、签名、exp 和 nbf，并支持 JWK 自动轮换与短时缓存。
- **FR-013** 必须提供路由级旧 Token + Redis Session 兼容适配器，且默认关闭。
- **FR-014** 必须支持 PUBLIC、JWT、LEGACY_SESSION、JWT_OR_LEGACY 四种显式认证模式。
- **FR-015** 必须支持 route 级 scopes、roles 和可插拔授权策略。
- **FR-016** 必须向下游传播受信任身份；旧 `userId/channelCode` Header 可兼容输出，但必须由网关覆盖并附带内部完整性保护。

### Channel security and cryptography

- **FR-017** 必须按 channelId 获取版本化凭证，使用本地 Caffeine、Redis 和远程凭证服务三级缓存，全部采用非阻塞调用。
- **FR-018** 必须支持渠道请求签名、规范化串、内容摘要、时间戳和 nonce 防重放。
- **FR-019** 必须支持旧加密协议兼容模式，且只在指定路由/渠道启用。
- **FR-020** 新协议必须采用对称认证加密（AES-GCM）加密 Body，并使用 RSA-OAEP 或等效密钥封装，不得直接使用 RSA 加密大 Body。
- **FR-021** 响应加密只能对显式启用、非流式、允许 Content-Type 且小于阈值的响应执行。
- **FR-022** 密钥和凭证不得硬编码或写入日志，必须支持版本、轮换和吊销。

### Traffic governance

- **FR-023** 必须实现 route/channel/principal/IP/device 等维度的可组合分布式限流。
- **FR-024** 限流 Redis 操作必须通过 Reactive Redis + Lua 原子执行。
- **FR-025** 每条限流策略必须指定 Redis 异常时的失败模式。
- **FR-026** 必须实现非阻塞本地并发隔离，并为排队/拒绝设置上限。
- **FR-027** 必须支持黑白名单、临时封禁和风险事件发布，但不在请求线程同步写数据库。

### Resilience and protocol handling

- **FR-028** 必须支持全局默认和 route 级连接超时、响应超时。
- **FR-029** 必须使用 Spring Cloud CircuitBreaker + Resilience4j 实现熔断和 fallback。
- **FR-030** 必须实现仅限安全方法的重试策略，并限制次数、总时长、退避和抖动。
- **FR-031** 必须支持 WebSocket、SSE、文件上传下载和流式响应透传，相关路由不得聚合完整 Body。
- **FR-032** 必须为可缓存的匿名 GET 路由提供显式 opt-in 的本地响应缓存；认证/私有响应默认禁止缓存。

### Gray release and response model

- **FR-033** 必须支持按白名单、channel、principal/device 稳定哈希和百分比进行灰度路由。
- **FR-034** 灰度上下文必须使用 exchange attributes/Reactor Context，不得使用普通 ThreadLocal。
- **FR-035** 默认错误响应必须采用正确 HTTP 状态和 Problem Details 扩展字段。
- **FR-036** 必须为旧客户端提供按路由启用的 Legacy Error Envelope 兼容模式。

### Audit, observability, management

- **FR-037** 必须发布认证失败、验签失败、重放、限流、熔断、配置变更等审计事件到 Kafka；发送失败不得无限阻塞请求。
- 配置生命周期审计的固定映射为：成功激活、幂等未变、启动恢复分别使用
  `CONFIG_CHANGED/CONFIG_ACTIVATED`、`CONFIG_CHANGED/CONFIG_UNCHANGED`、
  `CONFIG_CHANGED/CONFIG_RECOVERED`；来源空使用 `CONFIG_REJECTED/CONFIG_EMPTY`；来源拒绝、
  发布拒绝和恢复校验拒绝使用 `CONFIG_REJECTED/CONFIG_REJECTED`；来源不可用、发布异常/
  `SOURCE_UNAVAILABLE` 和恢复存储失败使用 `DEPENDENCY_FAILURE/DEPENDENCY_FAILURE`。
  `IN_PROGRESS` 只产生低基数进行中指标/安全日志，不伪造终态审计；恢复 `EMPTY`/`STALE` 只产生
  无变化观测，恢复 `INVALID` 产生拒绝审计，`STORE_UNAVAILABLE`/异常产生依赖失败审计。
- **FR-038** 必须提供 Micrometer 指标、Prometheus、Micrometer Tracing/OpenTelemetry 和结构化访问日志。
- **FR-039** 必须提供 liveness、readiness、startup 与受保护的管理端点。
- **FR-040** 必须提供内部路由/策略查看、校验、刷新和状态 API，不直接在网关中实现多人审批 UI。
- **FR-041** 必须提供受保护的 OpenAPI 文档聚合能力，并允许完全关闭。

异步配置 operation registry 必须有界：处理中租约默认 10 分钟，完成记录 TTL 默认 24 小时，最大记录数默认 10,000。容量耗尽不得驱逐处理中记录，必须拒绝新操作；过期 operation 查询返回 404。重启后恢复未过期终态，非终态先与持久化幂等结果对账；租约结束仍无可证明终态时转为 `SOURCE_UNAVAILABLE/OPERATION_INTERRUPTED`，不得自动重复激活。

### Engineering and deployment

- **FR-042** 领域层不得依赖 `ServerWebExchange`、Redis、Kafka、WebClient、Nacos 或 Spring Cloud Gateway 类型。
- **FR-043** 请求主链不得包含 `Future.get()`、`Thread.sleep()`、阻塞 Feign、RestTemplate、同步 Redis 或阻塞式 Semaphore 获取。
- **FR-044** 必须提供单元、架构、契约、集成、故障和性能测试。
- 需要证明 Nacos、Redis、Kafka 真实协议、原子性、持久化或故障语义的基础设施集成测试，必须通过 `application-real-infra.yml`/`real-infra` profile 连接仓库所有者提供的本地虚拟机组件，并以 `mvn -B -ntp verify -Preal-infra` 作为独立于普通构建的验证门禁；Docker/Testcontainers 可作为可选替代工具，但不得成为完成这些测试的必要条件。测试数据必须使用每次运行唯一的 namespace/key prefix/dataId/topic，并只清理本次运行创建的资源；禁止 `FLUSHDB`/`FLUSHALL`、覆盖共享配置或删除共享 topic。普通 `mvn -B -ntp clean verify` 继续显式使用 `local`/`test`，不得连接外部基础设施。
- **FR-045** 必须提供非 root 容器、Kubernetes/Helm、资源限制、HPA、PDB、NetworkPolicy、优雅停机和滚动发布配置。
- **FR-046** CI 必须执行 Maven Verify、依赖漏洞扫描、SBOM、镜像扫描和关键性能回归。

## 4. Non-Functional Requirements

- **NFR-001 Availability**: 生产部署目标不低于 99.95%，单实例失败不应造成整体不可用。
- **NFR-002 Added latency**: 在约定基准环境中，普通代理 + JWT cache hit 场景网关新增延迟 p95 ≤ 10 ms、p99 ≤ 25 ms；签名/解密场景 p99 ≤ 60 ms。
- **NFR-003 Throughput**: 4 vCPU/4–8 GiB 单实例基准场景至少 5,000 RPS，30 分钟测试错误率 < 0.1%，CPU 持续 < 75%，无持续堆增长；最终生产容量必须以实际硬件复测。
- **NFR-004 Reactive safety**: 关键测试必须证明 Netty Event Loop 上不存在已知阻塞 I/O；线程池、队列、缓存均有上限。
- **NFR-005 Security**: 默认拒绝、最小权限、密钥轮换、日志脱敏、供应链扫描和内部管理面隔离。
- **NFR-006 Maintainability**: 单一职责 Filter；DDD-lite 边界；普通 `mvn -B -ntp clean verify` 必须以 JaCoCo 强制生产代码行覆盖率 ≥ 85%。安全关键策略分支覆盖率 ≥ 95% 按相应安全功能 slice 增量执行，并在最终发布门禁汇总，不能通过降低断言或排除代码达标。
- **NFR-007 Observability**: 指标默认低基数；任何拒绝决定都具有稳定 decisionCode 和 traceId。
- **NFR-008 Recovery**: 配置失败时 1 秒内保持旧版本继续服务；优雅停机在 30 秒窗口内停止接收新请求并完成在途请求。

## 5. Key Entities

详见 `data-model.md`。核心对象包括：

- `RoutePolicyBundle`
- `GatewayRoutePolicy`
- `ValidatedRoutePolicyDocument`
- `SnapshotCommitResult`
- `GatewayRuntimeSnapshot`
- `ChannelCredentialSet`
- `AccessRequest` / `AccessDecision`
- `AuthenticatedPrincipal`
- `TrafficIdentity` / `TrafficPolicy` / `TrafficDecision`
- `ResiliencePolicy`
- `CanaryPolicy` / `ReleaseTarget`
- `AuditFact`
- `GatewayAuditEvent`
- `ControlPlaneAuditEvent`
- `GatewayProblemDetail`

## 6. Success Criteria

- **SC-001** `tasks.md` 中所有任务完成，`$speckit-converge` 无新增缺口。
- **SC-002** 所有 FR/NFR 均有自动测试、配置验证或人工演练证据。
- **SC-003** 安全测试证明 `no_verify`、伪造 userId、伪造 Forwarded Header 等路径无法绕过控制。
- **SC-004** 阻塞检测与负载测试未发现 Event Loop 阻塞和无界资源增长。
- **SC-005** 路由无效更新、Redis/Kafka/Nacos/下游故障均按文档化失败策略运行。
- **SC-006** 性能基线满足 NFR-002/NFR-003，或在 `analyze.md`/Converge 输出中记录经负责人批准的调整。
- **SC-007** Docker/Kubernetes 部署通过滚动升级、实例终止、配置回滚和依赖故障演练。

## 7. Assumptions

- 目标项目为 Maven 项目，可由 Codex调整为标准单应用结构。
- 默认包名使用 `com.damai.gateway`；若现有项目 groupId 不同，Codex应在首个任务中统一替换。
- 生产默认运行在 Linux 容器/Kubernetes；本地开发支持 Windows。
- Nacos、Redis、Kafka、OAuth issuer、凭证服务和密钥管理系统由外部提供。
- 仓库所有者授权 `application-real-infra.yml` 保存本地虚拟机的 Nacos、Redis、Kafka 地址和开发凭据，并要求 `application.yml` 默认激活 `real-infra` 以便工作站开发；普通构建测试必须显式使用 `local`/`test` 并保持外部基础设施无关。这些值不是生产配置，不得复制到 `application-prod.yml`、镜像或部署清单。FR-022 的硬编码禁令继续适用于渠道密钥、身份密钥和全部生产凭据。
- 完整 WAF、L3/L4 DDoS 和 TLS 边缘卸载由基础设施层负责；网关仍支持直接 TLS 与内部 mTLS 配置。
