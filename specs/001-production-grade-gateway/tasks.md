# Tasks: Production-Grade Damai API Gateway

**Input**: `spec.md`, `clarify.md`, `plan.md`, `research.md`, `data-model.md`, `contracts/*`  
**Rule**: `[P]` 可与同阶段其他 `[P]` 任务并行；`[USx]` 映射到 spec 用户场景；`[DEV-GATE]` 是对应功能完成后必须执行的开发门禁；`[RELEASE]` 仅在用户明确要求发布准入时执行，不阻塞常规编码进度。除明确说明外，路径相对于仓库根目录。每个 coherent task slice 运行一次外部基础设施无关的 `mvn -B -ntp clean verify`；需要证明 Nacos、Redis、Kafka 真实组件语义的基础设施 slice 或 phase 收口还必须运行 `mvn -B -ntp verify -Preal-infra`，通过 `application-real-infra.yml` 连接本地虚拟机组件。Docker/Testcontainers 仅为可选替代，不是完成前提。真实组件测试使用唯一测试命名空间并只清理自身数据，禁止清空共享 Redis、覆盖共享 Nacos 配置或删除非本测试 Kafka topic；每个组件结果分别报告。

## Phase 1 — Baseline, versions, build and governance

- [x] T001 按 `BASELINE-OVERRIDE.md` 验证 Java 17、Spring Boot 3.3.0、Spring Cloud 2023.0.2、Spring Cloud Alibaba 2023.0.1.0 与本机 Maven 3.8.4+ 的固定组合；在 `docs/adr/ADR-001-version-baseline.md` 记录证据和风险。
- [x] T002 使用选定 BOM 创建最小启动测试，证明 Gateway、Nacos Discovery/Config、Reactive Redis 和 Actuator 可共同启动；不得使用 SNAPSHOT 或关闭 compatibility verifier。
- [x] T003 校正父 POM、Java 17 compiler release、UTF-8、reproducible build 和 Maven Enforcer 规则；使用本机 `mvn`，不要求 Maven Wrapper。
- [x] T004 [P] 配置并验证 Surefire/Failsafe、JaCoCo、ArchUnit 与 Spotless/SpotBugs 所需的构建质量层；CycloneDX 仅在独立 `sbom` Profile 中运行。依赖漏洞扫描不纳入本阶段，记录为生产准入阶段暂缓事项，不配置 OWASP、Snyk、Trivy 或其他扫描插件。
- [x] T005 [P] 配置并验证与固定 Boot 3.3.0/Java 17 基线兼容的 Spotless 和 SpotBugs，禁止一次性格式化无关文件。
- [x] T006 创建 `src/main/java/com/damai/gateway/bootstrap/GatewayApplication.java` 和最小 `application.yml`。
- [x] T007 [2026-08-29 user decision reopened] 创建 `application-local.yml`、`application-test.yml`、`application-prod.yml`；仓库所有者要求 `application.yml` 默认 `real-infra` 以便工作站真实组件开发，普通构建测试显式使用 `local`/`test`，生产显式使用 `prod` 且生产秘密只允许环境/secret reference。仓库所有者授权 `application-real-infra.yml` 保存本地虚拟机地址和开发凭据；`ProfileSafetyContractTest` 固化默认 profile 与构建隔离边界。
- [x] T008 创建 `docs/architecture/architecture.md`，同步 plan 中包边界、Filter 顺序和信任边界图。
- [x] T009 创建项目级 `AGENTS.md` 或补充现有文件，写入非阻塞、安全、测试和变更边界规则。
- [x] T010 建立最小 CI 基础流水线，仅运行 `mvn -B -ntp clean verify`；不运行 `real-infra`、SBOM、依赖漏洞扫描、Docker、镜像或 Kubernetes 工作流。

## Phase 2 — Domain, application ports and architecture enforcement

- [x] T011 [P] [Phase 2 admission remediation reopened] 收口 `domain/routing` 中 `RoutePolicyBundle`、`GatewayRoutePolicy`、`ProtocolPolicy`、`LegacyCompatibility` 不可变模型：Java 与 JSON Schema 严格遵守 SemVer 2.0.0 和小写 64 位 SHA-256 输入；路由/策略/paths/body 等使用 `DomainLimits` 与 schema 一致的硬上限；URI schema 执行 format，领域拒绝 user-info/query/fragment；traffic/canary map key 必须等于内部 `policyId`；无批准场景时拒绝 CONNECT/TRACE。补充版本、checksum、方法、URI、上限和标识对齐向量。
- [x] T012 [P] 创建并 remediation `domain/access` 中 `AuthenticationMode`、`SecurityPolicy`、`AccessRequest`、`AuthenticatedPrincipal`、`AccessDecision`；SecurityPolicy 无 PUBLIC 无参默认，诊断文本不得泄露身份或权限信息。
- [x] T013 [P] 创建 `domain/access` 中 `ChannelCredentialSet`、credential version/status/value objects，不在 `toString` 暴露秘密。
- [x] T014 [P] 收口 `domain/traffic` 中 `TrafficIdentity`、`TrafficPolicy`、`TrafficDecision`、`BackendFailureMode`：仅保留 route/channel/principal/device/trusted IP 维度，删除未获隐私评审的匿名指纹；`retryAfter` 只允许 REJECT，ALLOW/DEGRADED_ALLOW 禁止携带。
- [x] T015 [P] [Phase 2 admission remediation reopened] 收口 `domain/routing`/`release` 中 `ResiliencePolicy`、`CanaryPolicy`、`ReleaseTarget`；retry/timeout/circuit/token/quota/bulkhead/whitelist/metadata 全部使用统一硬上限，灰度 hash key 必须唯一。
- [x] T016 [P] [Phase 2 admission remediation reopened] 收口 `domain/audit/GatewayAuditEvent` 和事件类型/decision code 枚举；审计与访问属性分别采用显式安全键 allowlist；subject/IP 只能使用带 keyVersion 的 HMAC-SHA-256 `PseudonymousIdentifier`，诊断文本不得输出摘要。
- [x] T017 [2026-08-30 T025 prerequisite contract closure reopened] 只收口纯 Java `CompletionStage` 出站端口与值对象，不创建 adapter。实现证据：新增脱敏 `ActivationCommitReference`、有界 `ActivationCommitReceiptPolicy` 与不可变 `SnapshotCommitReceipt`；`RuntimeSnapshotStore.commitPublication`/`commitRollback` 接收 reference 与 receipt policy，在快照原子提交中保存 receipt，并通过 `loadCommitReceipt` 异步恢复原 outcome/revision/最终 document/`committedAt`，不依赖当前 active；TTL 不短于幂等完成 TTL 且 TTL/容量均有硬上限。`RevisionedActiveSnapshot` 增加持久化 `committedAt`，`StoredActivationResult` 增加可选 revision 并强制成功终态存在。`OutboundPortsTest`、`RuntimeSnapshotStoreContractTest`、`IdempotencyPortContractTest` 覆盖签名、active 推进后回执恢复和 receipt/reference/幂等键脱敏；`ArchitectureRulesTest` 保持端口无框架依赖。本次未实施 T025/T028。
- [x] T018 [2026-08-30 T025 prerequisite contract closure reopened] 只收口 application.port.in 契约，不创建发布/激活实现。实现证据：新增 `PublicationExecutionStatus` 与判别式 `RoutePolicyPublicationResult`；`IN_PROGRESS` 不携带 terminal result，`COMPLETED` 强制携带。`RoutePolicyActivationResult` 新增可选 revision，`ACTIVATED`/`ROLLED_BACK`/`UNCHANGED` 强制同时存在 version/checksum/正 revision/`completedAt`，`REJECTED`/`CONFLICT`/`SOURCE_UNAVAILABLE` 不伪造 revision。外部 PUBLISH 仍只以有界 raw JSON 作为不受信输入，所有公开返回值均不暴露 raw JSON、`RoutePolicyBundle`、`ValidatedRoutePolicyDocument` 或内部激活命令。`ApplicationContractsTest` 与 `RoutePolicyPublicationContractTest` 覆盖执行态、revision 不变量、公开边界及 admin contract 对齐。
- [x] T019 [P] 创建 ArchUnit 测试，禁止 domain/application 依赖 WebFlux、Gateway、Redis、Kafka、Nacos、WebClient 和 infrastructure。实现证据：`ArchitectureRulesTest` 保留 domain 仅依赖 Java/domain 与 domain 不依赖外层的既有断言，新增 application 禁止 WebFlux/Gateway/Redis/Kafka/Nacos/WebClient、interfaces、infrastructure，interfaces 禁止 application.port.out，application.service 仅允许 application.port.in/out、domain 和 Java 且允许空包，infrastructure 禁止 application.service/interfaces 的分层断言。
- [x] T020 [P] 创建 ArchUnit/静态规则，禁止生产代码使用 `RestTemplate`、OpenFeign、`Future.get`、`Thread.sleep`、同步 RedisTemplate 和普通请求 ThreadLocal。实现证据：`ArchitectureRulesTest` 覆盖 RestTemplate/OpenFeign/Jedis/同步 RedisTemplate、JDBC/JPA/MyBatis/Dubbo 依赖，Future.get/join（含 toFuture().get）、Thread.sleep/join、Reactor block/blockOptional、Semaphore acquire/acquireUninterruptibly，以及 ThreadLocal/InheritableThreadLocal；生产类使用 test-excluded importer 检查，既有断言未删除或放宽。
- [x] T021 [2026-08-29 user decision reopened] 为 T007、T011、T015–T018 收口并更新契约测试：补充签发入口非公开、普通 bundle 不可绕过、旧 fencing token 不可 complete/release、默认 profile 为 real-infra 且普通 verify 上下文显式 local/test 等证明，并覆盖统一硬上限、URI format/语义、HMAC 伪名与脱敏、激活/快照/SecretMaterial 及架构边界。验证命令为 `mvn -B -ntp clean verify`；本任务不实施 T022+。

## Phase 3 — Route policy bundle, Nacos and atomic runtime snapshot [US1]

> **Current status (2026-09-01 T029 independent acceptance)**: T017、T018、T022–T029 保持完成；T030–T032 尚未实施。
>
> **Contract amendment (2026-08-31)**: 提交 `0961779` 仅把 CL-079、CL-080、CL-081 写入规范和 contracts，未修改 Java、未实施 T029；T025/T028 的既有实现证据不能替代新增的 reference 关联、完成时 receipt TTL 覆盖、启动恢复入站用例和 source-event V1 key 证据。

> **Execution-boundary amendments**: T025/T028 后续实现必须让成功 `StoredActivationResult` 显式携带 T025 生成的 `ActivationCommitReference`，并由 T028 在幂等完成写入的同一原子操作中保证对应 receipt 有效期覆盖完成记录剩余 TTL。所谓“不允许 T028 re-hash reference”，是禁止 infrastructure 根据幂等键、fingerprint、version、checksum、revision 或其他业务字段重新推导逻辑 reference；允许对 application 已提供的不透明 reference 做确定性、脱敏、有界的 Redis field 编码，但 receipt 与幂等完成记录必须保存并恢复原始逻辑 reference。T025 还必须提供 `GatewayRuntimeSnapshotRecoveryUseCase`；T029 生命周期协调器只能通过该 `application.port.in` 用例触发恢复。T029 自身提供 source-event V1 key 的窄金样，T032 最后提供跨任务集成证据。

- [x] T022 [US1] 将 `contracts/route-policy.schema.json` 复制到 resources，使用 JSON Schema Draft 2020-12 且显式开启 format assertion；先将有界 raw JSON 映射为 schema 输入，验证严格 SemVer/checksum/方法白名单/date-time/URI format，并测试合法与非法向量。仅 schema 阶段不得构造 domain。实现证据：runtime schema 与 contract 内容一致；`application.service.routing.Draft202012SchemaValidator` 固定 V202012、关闭 fail-fast/default 注入并显式断言 date-time/URI format；同包测试覆盖合法、非法、硬上限和 schema-only 非领域构造边界。
- [x] T023 [2026-08-29 robustness reopened] [US1] 实现 raw JSON→domain 映射与语义校验：`*Millis`→`Duration`、唯一 routeId、引用存在、traffic/canary map key=内部 policyId、URI scheme 白名单、路径冲突、Discovery Locator 禁止、CONNECT/TRACE 拒绝及 streaming/crypto/cache 冲突；测试全量稳定违规排序。实现证据：`application.service.routing.RoutePolicyValidationService` 实现公开 validate-only 端口，先汇总 schema/JsonNode 语义，再仅在零违规时映射 domain；同包内部方法才可签发 package-private 可信文档。测试覆盖合法映射、毫秒转换、非法/篡改输入、跨路由 path+method 冲突、全量 path/code/message 稳定排序和 malformed JSON 安全摘要；本次补充单根 JSON、固定严格 parser flags、ObjectMapper 注入边界以及错误容器/元素类型安全收集。
- [x] T024 [US1] 实现 RFC 8785/JCS canonicalization 与 checksum 计算/比较：去除顶层 checksum、UTF-8、键排序、数组顺序保留、不注入 schema default；校验结果必须比较原始小写 64 位摘要；补充 canonical 金样和篡改测试。实现证据：`application.service.routing.JcsCanonicalizer` 使用 RFC 8785/ECMAScript NumberToJSON 实现，严格排除顶层 checksum 并以常量时间比较小写 SHA-256；同包测试覆盖 RFC 金样、binary64 极值、固定 checksum、嵌套 checksum、数组顺序、大小写和篡改；ArchUnit 固化 public port 与 service 实现边界。架构修正后 `mvn -B -ntp clean verify` 通过，58 tests、JaCoCo、Spotless、SpotBugs 全部通过。
- [x] T025 [2026-08-31 CL-079/CL-080 production closure reopened] [US1] 保留既有 PUBLISH/ROLLBACK、完整校验、SemVer admission、激活幂等、V1 操作指纹、歧义提交对账、revision 门控和单次请求 snapshot 读取要求，仅补齐 application 所属生产契约。明确验收条件：application 为每次激活尝试只生成一次新的不透明 `ActivationCommitReference`，不得从幂等键、fingerprint、version、checksum 或 revision 推导，并将同一逻辑 reference 同时传给 `RuntimeSnapshotStore.commitPublication`/`commitRollback` 与 `PolicyActivationIdempotencyStore.complete`；`ACTIVATED`/`ROLLED_BACK`/`UNCHANGED` 的 `StoredActivationResult` 必须显式携带该 reference，完成重放保持 reference、outcome、version、checksum、revision、decisionCode、`completedAt` 全部不变。application 还必须提供 `GatewayRuntimeSnapshotRecoveryUseCase` 及实现：仅调用 `RuntimeSnapshotStore.loadLastKnownGood()`，对精确 raw JSON 重新执行完整 schema、映射、语义和 JCS/checksum 校验，只按更高的持久化 revision/`committedAt` 更新 T025 持有的同一个 `GatewayRuntimeSnapshot`；空、不可用、非法或陈旧输入保留当前 snapshot，且恢复不得提交、分配 revision、写 receipt 或创建/claim/complete 幂等记录。测试只使用 fake store，明确覆盖 reference 单次生成与双端同值传递、成功重放、提交后 complete 失败不 release，以及恢复的有效/空/不可用/非法/陈旧边界。本任务不得实现真实 persistence 或 T029 wiring。实现证据：`RoutePolicyPublicationService` 移除 key/fingerprint reference 派生，为同进程未完成操作维护受幂等容量约束的随机不透明 reference，并将同一对象值传入快照 commit、receipt 对账恢复和成功 complete；成功 `StoredActivationResult` 强制 revision/reference 同时存在，非成功终态强制二者同时为空，公开管理结果未增加 reference。新增 `GatewayRuntimeSnapshotRecoveryUseCase`、有界判别结果与同一 service 实现，只读 `loadLastKnownGood`，复用完整校验和现有 `AtomicReference` 的更高 revision CAS；empty、invalid checksum/schema/semantic、stale、store failure 保留当前 snapshot且无任何 commit/幂等写。fake-store 测试与 ArchUnit 覆盖 reference 不变量/重放/同值贯穿/complete 失败不 release、恢复矩阵、只读副作用和入站端口实现归属；未修改 Redis adapter、Nacos/local source、RouteDefinition 或运行时基线。`mvn -B -ntp clean verify` 通过，119 tests、JaCoCo、Spotless、SpotBugs 全部通过。
- [x] T026 [2026-08-30 lifecycle/event-seam remediation reopened] [US1] 在 `infrastructure.nacos` 实现 `NacosRoutePolicySource`：使用 `spring.config.import`/监听机制读取 Nacos，并且只输出有界 raw JSON；不使用 bootstrap.yml 旧机制，不构造 domain，不调用 `RoutePolicyPublicationUseCase`，不直接修改 runtime snapshot。测试 source 的有界性、更新顺序和非法 raw 输入不会绕过后续校验管线。实现证据：`infrastructure.nacos.NacosRoutePolicySource` 通过当前 Alibaba `ConfigService.getConfigAndSignListener` 在 Spring 生命周期启动阶段完成初始读取/监听，复用 `RoutePolicyCandidate.MAX_UTF8_BYTES` 进行无额外大数组分配的 UTF-8 上限检查，保留非空 raw 原文并对空/超限输入安全处理；首次监听注册失败后恢复真实未运行状态，允许后续生命周期重试。新增 `application.port.in.routing.RoutePolicySourceEvent`/status 作为框架无关 source-event 接缝，仅在保存 latest 后发布有界不可信候选或 EMPTY/REJECTED/UNAVAILABLE 状态，不调用发布用例；事件消费者异常不会撤销已接受 raw 或打断 listener，供 T029 后续入站 adapter 消费。`application-real-infra.yml` 使用 `spring.config.import` 引入同一 dataId，未使用 bootstrap.yml。10 个本地 mock ConfigService 测试及应用契约测试覆盖合法、空、超限、重复、字段/回调乱序、非法 raw、事件顺序、状态载荷不变量、失败后重试及事件交接失败隔离；未连接真实 Nacos。
- [x] T027 [US1] 在独立的 `infrastructure.local` 实现 classpath/local policy source，作为运维配置的静态灾备 raw JSON 输入；其文件/目录必须与 T028 的持久化 LKG 镜像分离，不写回 runtime snapshot 或幂等状态。测试 source 切换、边界大小和与持久化 LKG 的路径/职责隔离；所有来源仍统一进入 raw JSON→schema→domain 路径。实现证据：新增 `infrastructure.local.LocalRoutePolicySource`，仅在生命周期/显式重载阶段读取 `classpath:`/`file:`，以 1 MiB 分块上限和 UTF-8 `REPORT` 解码输出有界、不可信原文；复用 `RoutePolicySourceEvent`，保存 latest 后再发布 AVAILABLE/EMPTY/REJECTED/UNAVAILABLE，其他状态不携带候选，事件消费者异常与 source 生命周期隔离。配置使用独立的 `damai.gateway.route-policy.local.*` 和 `route-policy/static-disaster-recovery.json`，不依赖 T028 LKG、runtime snapshot 或幂等存储；source 切换保持稳定 sourceId 与有界进程内 sequence。`LocalRoutePolicySourceTest` 覆盖合法 classpath raw、空、超限保留、malformed UTF-8、source 切换、重复事件、事件消费者失败、缺失资源、共同 raw 校验管线和路径/职责隔离。未实施 T028 的持久化、Redis、幂等或发布编排。
- [x] T028 [2026-08-31 cross-task persistence closure reopened] [US1] 保留 Redis 作为集群共享 revision、历史、LKG/活动指针、最高水位、commit receipt 和激活幂等状态权威原子存储的既有职责，只实现端口持久化语义。明确验收条件：receipt 与成功幂等完成记录必须持久化并恢复 application 提供的原始逻辑 `ActivationCommitReference`，reference 关联必须跨重启与 claim reclaim 保持可恢复，不能依赖进程内状态；infrastructure 不得根据幂等键、fingerprint、version、checksum、revision 等重新推导或替换逻辑 reference，但可对该不透明 reference 做确定性、脱敏、有界的 Redis field 编码。`complete` 必须在同一原子操作中校验 key/fingerprint/fencing token、reference 对应 receipt 存在且逻辑未过期，并写入成功结果，同时保证 `receiptExpiresAt >= completionRecordExpiresAt`；缺失、过期或无法在有界策略内覆盖时安全失败，已发生 snapshot 提交的 claim 不得 release。ROLLBACK 的 version+checksum 精确历史成员检查必须与 active/LKG/revision 切换在同一线性化脚本内完成，消除脚本外预读的竞态；PUBLISH/ROLLBACK 继续共享单调 revision 且回滚不降低最高水位。`committedAt` 在 Java 契约、codec、Redis state、receipt 和 Lua 输入/输出间必须保持一致的 `Instant` 语义与毫秒精度表示，幂等命中不得补造或改变。receipt 查询、容量清理和重放必须执行逻辑过期，已到期数据即使尚未物理清理也不得返回。独立 LKG 镜像不得成为第二线性化点：只在 Redis 不可用的受限启动恢复边界使用，不得掩盖 Redis 权威状态损坏；镜像写入须完整性校验、原子替换，并在并发/乱序完成下只保留更高 revision。测试必须覆盖原始 reference 跨重启/reclaim round-trip 与安全 field 编码、complete+TTL 覆盖原子性、rollback 历史竞态、`committedAt` 类型往返、receipt 逻辑过期、LKG 边界及并发安全。不得重新实现 T025 的校验、admission、发布/回滚或幂等编排、`GatewayRuntimeSnapshot` 或进程内 `AtomicReference`。实现证据：提交 Lua 以 Redis TIME 生成整数 epoch-millis，并在同一线性化点原子提交 revision、active/LKG、历史、最高水位及保存原始 reference 的 receipt；Java codec 严格拒绝 committedAt 的文本、小数、缺失、负数和溢出，commit result、receipt 与 LKG 恢复同值。ROLLBACK Lua 每次重试均原子比较 version、checksum 和 exact raw JSON，历史缺失、淘汰或不一致安全拒绝。激活 complete Lua 原子比较 key digest、完整 fingerprint、fencing token 与原始 reference，同时验证 receipt/index、逻辑有效期及有界容量，必要时延长 receipt 以覆盖 completed TTL；field 仍使用 SHA-256 脱敏，完成记录恢复原始 reference。receipt 查询使用 Redis TIME 原子逻辑过期并清理 hash/index。LKG 镜像实现 MAX_MIRROR_BYTES 精确边界、MAX+1 拒绝、唯一临时文件、有界清理和 revision 防倒退，镜像失败不回滚 Redis 事实。14 个本地 adapter 测试覆盖严格 codec 与镜像边界/并发；`RedisRuntimeStoreIT` 通过 `real-infra` 从 `application-real-infra.yml` 连接真实 Redis，以每测试唯一 key prefix 且仅清理自身数据，10 tests、0 failures/errors/skipped，覆盖 Lua committedAt 三路径一致、rollback 淘汰竞态、complete TTL 覆盖、无后续 commit 的 receipt 到期清理、active 推进后原 reference 恢复以及损坏 receipt/reference/expiry index 安全失败。最终 `mvn -B -ntp clean verify` 通过（122 tests，JaCoCo、Spotless、SpotBugs 全部通过）；`mvn -B -ntp -Preal-infra -Dit.test=RedisRuntimeStoreIT verify` 通过并由 Failsafe 确认真实 IT 实际执行。
  - **真实组件门禁**：T028 的 Redis Lua、原子提交、TTL、跨重启/reclaim 与并发语义必须在 `real-infra` profile 下连接 `application-real-infra.yml` 指向的本地虚拟机 Redis 验证，并运行 `mvn -B -ntp verify -Preal-infra`；没有 Docker 不构成阻塞，也不得以未运行的 Testcontainers 作为完成证据。测试使用每次运行唯一 key prefix，只清理该 prefix 下自身创建的数据，禁止 `FLUSHDB`/`FLUSHALL`。普通 `mvn -B -ntp clean verify` 仍须独立通过且不连接真实组件。
- [x] T029 [US1] 在 `interfaces.config` 实现 Nacos/local 来源事件入站 adapter，并将带候选事件交给 `RoutePolicyPublicationUseCase`；生命周期恢复只能调用 `GatewayRuntimeSnapshotRecoveryUseCase` 这一 `application.port.in`，不得直接依赖或调用 `application.port.out`。对 `AVAILABLE` 事件实现 `SOURCE_EVENT_KEY_V1_DOMAIN = "damai.gateway.route-policy.source-event.v1"`，严格按 `[domain, sourceId, exactRawJson]` 的精确 UTF-8 字节与 4-byte unsigned big-endian 长度前缀计算小写 SHA-256，排除 sequence；相同 sourceId/原文跨重启稳定，来源或任一原文字节变化则键变化，EMPTY/REJECTED/UNAVAILABLE 不生成发布键。控制面审计不得直接保存原始 sourceId；新增 `ControlPlaneAuditSourceReference`，使用固定 domain `damai.gateway.route-policy.audit-source-reference.v1` 和 `[domain, exactSourceId]` 的精确 UTF-8 长度帧计算 lowercase SHA-256，外部值为 `source:v1:<64 位小写摘要>`，对既有合法 1～256 sourceId（包括 `/`、`@`、Unicode、长度边界）总定义映射。`ControlPlaneAuditEvent` 只接受安全 `sourceReference`，不得伪造请求态 trace/request/route/HTTP/policy 字段或调用 `AuditEventPublisher`。composition root 在 T080 缺席时注入立即返回 OUTLET_UNAVAILABLE 的 `AuditRecordingService`，安装 T080 后注入其有界 publisher；事实构造失败单独记录 `FACT_MAPPING_FAILURE`，不调用审计出口、不覆盖已完成发布或当前 snapshot；事实构造成功后根据 accepted/unavailable/saturated/failure 写低基数指标与安全日志，不静默成功、不递归审计。连接来源失败/非法 bundle 与失败指标、结构化日志、审计事件，失败时保留旧 snapshot；原始 sourceId 仅用于 T029 映射，不能进入审计/日志/指标，raw JSON、地址、凭据和 checksum 之外的配置内容禁止进入日志/审计。AVAILABLE 终态、EMPTY、REJECTED、UNAVAILABLE、发布异常及恢复失败严格按 data-model 映射；IN_PROGRESS 与恢复 EMPTY/STALE 只做非终态/无变化观测。不得重新实现 source、校验器、persistence 或 Kafka。T029 自身测试必须提供 source-key V1 窄金样、审计来源引用金样及事件委托/恢复用例委托/事实映射失败归属/审计出口不可用/饱和证据，不承担跨任务集成、真实 Kafka、历史 retention 或 rollback watermark 测试。独立验收修复 `publish` 误返 `ROLLED_BACK` 时把回滚 revision 带入发布失败事实、从而误归类 `FACT_MAPPING_FAILURE` 的缺陷；现改为不携带伪造发布元数据的 `PUBLICATION_FAILED` 审计，并由 `publicationInProgressSuccessRejectionConflictAndDependencyFailureAreObserved` 覆盖该契约违例序列。最终 `mvn -B -ntp clean verify` 通过（159 tests，0 failure/error/skipped；JaCoCo、Spotless、SpotBugs 通过）。real-infra 为 N/A：本任务不验证 Nacos/Redis/Kafka 协议、原子性、持久化或 broker 传输。

  | Acceptance evidence | Status | Evidence / reason |
  |---|---|---|
  | Authorized task IDs and dependency order | PASS | 仅 T029；T025/T028 前置完成，T030–T032 未实施 |
  | Complete requirement-to-blocker review chain | PASS | 已从 FR-003/004/037/038、NFR-004/007/008 重建 provider/consumer/port/persistence/linearization/failure sequence/test level 链 |
  | Ports represent all required states and recovery outcomes | PASS | publication、recovery、audit 判别状态可表达完整矩阵，无契约修改 |
  | Complete failure-sequence and cross-task tests | PASS | T029 窄完整序列均通过；T032 最终跨任务证据按契约后置，不是 T029 前置 |
  | Requirement-to-executed-report evidence mapping | PASS | 具体方法见 `implementation-handoff.md` 的 T029 final independent acceptance evidence |
  | `mvn -B -ntp clean verify` and executed reports | PASS | 2026-09-01 17:38 +08:00；159 tests 全通过；报告位于 `target/surefire-reports/` |
  | Required per-component real-infrastructure evidence | N/A | T029 不声明真实 Nacos/Redis/Kafka 协议、原子性、持久化或传输语义 |
  | Cross-artifact consistency | PASS | spec/clarify/plan/data-model/tasks/contracts/handoff 状态与 T029 边界一致 |
  | Independent acceptance review without CRITICAL/HIGH findings | PASS | 1 个 HIGH 实现缺陷已在 T029 范围内修复并重验；无剩余 CRITICAL/HIGH |
  | Authorized-scope-only change review | PASS | 仅 T029 协调器、测试和当前状态/证据；未实施 T030–T032 |
- [ ] T030 [US1] **BLOCKED: prerequisite re-authorization required**。按 `specs/001-production-grade-gateway/contracts/t030-route-runtime-contract.md` 在 `interfaces.routing` 实现一次 snapshot 读取的显式 `RouteDefinitionLocator` 投影，并在 `infrastructure.gateway` 实现 application 安装通知、non-scoped `RefreshRoutesEvent` 单飞/最高 revision 合并、`RefreshRoutesResultEvent` 结果关联和完整 route-cache 替换；仅 enabled route 一对一映射，多 path 为一个 OR Path predicate，methods 固定顺序且 empty 展开七种安全方法，StripPrefix 仅正数生成，empty/all-disabled 输出空表，Discovery Locator 始终 disabled。使用 production bean graph、实际 `RoutePredicateHandlerMapping`/`WebTestClient` 和契约中命名的方法证明 publication/rollback/recovery、stale/duplicate/concurrent revision、mapping/refresh failure 只暴露完整旧表或完整新表。候选实现前必须先由用户显式重新授权并完成 T023（必要时 T022）path grammar 与 T025 提交前校验/安装通知最小修复，再通过 fresh-session independent contract acceptance；当前不得实施且 checkbox 保持 `[ ]`。real-infra N/A。
- [ ] T031 [US1] 在独立示例配置与相应验证中证明 `/damai/{service}/**` + `StripPrefix=2` 可由 T030 契约映射，不硬编码具体服务；本任务只负责配置示例和证明，不实现或承担 snapshot 通知、Spring refresh、route-cache swap 或并发 revision 协调，必须在 T030 完成后执行。
- [ ] T032 [US1] 在 T030、T031 完成后最后编写 Phase 3 跨任务集成证据：除既有 Draft 2020-12 format、bundle schema/语义/JCS、SemVer precedence、V1 操作指纹、执行态、revision/receipt/LKG/回滚/单次 snapshot 读取与错误更新场景外，验证同一 application reference 贯穿提交与幂等完成、receipt TTL 原子覆盖、启动恢复只经 `application.port.in`、T029 source-event V1 key 到 `RoutePolicyPublicationUseCase` 的端到端传递，以及 T030 从已安装 revision 到 Spring 完整 route-cache swap、失败保旧表和 T031 legacy path 的真实请求匹配。T029/T030 已提供的窄测试不在本任务重复实现。

## Phase 4 — HTTP boundary, error model and observability baseline [US2][US7]

- [ ] T033 [P] [US7] 实现 `GatewayProblemDetailFactory` 和 `contracts/problem-details.schema.json` 契约测试。
- [ ] T034 [US2] 实现 `TrustedProxyAndHeaderSanitizationFilter`：删除 no_verify、X-Internal-*、X-User-* 及配置的内部头。
- [ ] T035 [US2] 实现可信代理解析器，只接受配置代理链产生的 Forwarded/X-Forwarded 信息。
- [ ] T036 [US7] 实现 W3C traceparent 透传、requestId 生成和 Reactor/Micrometer context 绑定。
- [ ] T037 [US2] 配置全局/route CORS 白名单，禁止 `* + credentials` 组合。
- [ ] T038 [US2] 实现 Header、URI、query、Body 大小和 Content-Type 边界；使用框架 RequestSize 能力和受控 Body 读取。
- [ ] T039 [US2] 配置 SecureHeaders 基线和 route 级 CSP/Permissions-Policy 覆盖。
- [ ] T040 [US7] 实现全局异常处理：400/401/403/404/409/413/415/429/502/503/504 正确状态。
- [ ] T041 [US7] 实现 route 级 Legacy Error Envelope 兼容转换，默认不改变标准 HTTP status。
- [ ] T042 [US7] 接入 Gateway/Micrometer/Prometheus 指标，禁止 raw path、userId、IP 高基数标签。
- [ ] T043 [US7] 实现结构化访问日志与敏感 Header 脱敏，默认不记录 Body/Token/secret。
- [ ] T044 [US7] 接入 Micrometer Tracing/OTLP，span 仅增加 routeId、policyVersion、decisionCode 等安全属性。
- [ ] T045 编写 Header 伪造、代理 IP、CORS、Body limit、错误状态和日志脱敏测试。

## Phase 5 — JWT, legacy authentication, authorization and identity propagation [US2]

- [ ] T046 [US2] 配置 Reactive Spring Security OAuth2 Resource Server JWT，验证 issuer、audience、exp、nbf 和签名。
- [ ] T047 [US2] 实现 claim → `AuthenticatedPrincipal` 映射器和可配置 userId/roles/scopes claim。
- [ ] T048 [US2] 实现 route policy authorization manager，支持 PUBLIC/JWT/LEGACY_SESSION/JWT_OR_LEGACY。
- [ ] T049 [US2] 实现 scope/role 校验和稳定 decisionCode。
- [ ] T050 [US2] 实现 `ReactiveLegacySessionRepository`，使用 Reactive Redis，不阻塞 Event Loop。
- [ ] T051 [US2] 实现旧 Token 解析/验证 adapter；默认关闭，只在兼容路由启用。
- [ ] T052 [US2] 实现认证选择器：JWT 优先规则、错误合并和禁止降级绕过。
- [ ] T053 [US2] 实现 `TrustedIdentityPropagationFilter`，覆盖内部身份 Header 并附带内部签名或 TokenRelay。
- [ ] T054 [US2] 实现内部签名 key rotation/SecretProvider 适配器，禁止将 key 写入配置和日志。
- [ ] T055 [US2] 增加 legacy auth 使用率和失败原因指标，发布所有认证失败审计事件并使用稳定 decisionCode，支持未来下线。
- [ ] T056 [US2] 编写 JWK 轮换、过期/错误 audience、scope/role、旧 session、伪造身份 Header 和绕过回归测试。

## Phase 6 — Channel credentials, signature, replay and payload crypto [US3]

- [ ] T057 [US3] 实现 Caffeine L1 credential cache，设置最大条目、TTL、刷新和统计。
- [ ] T058 [US3] 实现 Reactive Redis L2 credential cache，序列化不保存可避免的明文秘密。
- [ ] T059 [US3] 实现 WebClient L3 credential service adapter，配置 timeout/circuit breaker/bulkhead。
- [ ] T060 [US3] 实现 credential single-flight，防止并发 cache miss 击穿。
- [ ] T061 [US3] 实现 active/previous credential version 与 grace window 轮换逻辑。
- [ ] T062 [US3] 实现 `CanonicalRequestBuilder`，规范 method/path/query/selected headers/timestamp/nonce/body digest。
- [ ] T063 [US3] 实现 signature verifier，使用配置算法白名单，禁止弱算法和降级。
- [ ] T064 [US3] 实现 Reactive Redis nonce store，原子 `put-if-absent + TTL`；重复/过期返回 409/403 明确 code。
- [ ] T065 [US3] 实现 `LEGACY_V1` request decrypt/response encrypt adapter，独立包并增加弃用指标。
- [ ] T066 [US3] 实现 `HYBRID_V2` AES-GCM request decrypt：IV、tag、AAD、wrapped key 和大小限制验证。
- [ ] T067 [US3] 实现 `HYBRID_V2` response encrypt，只对允许 Content-Type/大小/非流式路由执行。
- [ ] T068 [US3] 为 CPU 密集 crypto 创建 bounded scheduler/bulkhead，验证取消和超时释放资源。
- [ ] T069 [US3] 实现 channel/security metadata 解析，禁止客户端通过 Header 改变 route 的 signature/encryption requirement；验签失败、nonce 重放和 crypto 拒绝必须发布审计事件。
- [ ] T070 [US3] 编写 canonicalization 金样测试、nonce 并发测试、credential 轮换、篡改、错误 tag、超大 Body、旧/新协议互操作测试，并断言验签/重放/crypto 失败审计不含明文标识或密钥材料。

## Phase 7 — Distributed rate limiting, local bulkhead and risk events [US4]

- [ ] T071 [US4] 设计并版本化 Redis key 格式，避免可注入分隔符和无限 key cardinality。
- [ ] T072 [US4] 实现 Reactive Redis Lua token bucket，返回 allowed/remaining/retryAfter。
- [ ] T073 [US4] 实现多时间窗口 quota Lua 或单次原子批处理，避免多次非原子往返。
- [ ] T074 [US4] 实现 route/channel/principal/IP/device 可组合 KeyResolver，缺 key 行为由策略决定。
- [ ] T075 [US4] 实现 FAIL_OPEN、FAIL_CLOSED、LOCAL_FALLBACK，并为敏感 route 提供安全默认。
- [ ] T076 [US4] 实现本地 fallback limiter，明确仅为每实例近似限制并限制缓存大小。
- [ ] T077 [US4] 实现 Reactor 兼容 local bulkhead/并发隔离；不得在 Event Loop 阻塞获取许可。
- [ ] T078 [US4] 实现临时 blocklist/allowlist 策略和 Reactive Redis adapter。
- [ ] T079 [US4] 限流拒绝返回 429、Retry-After、policyId/decisionCode，兼容模式按 route 转换 Body。
- [ ] T080 [US4] 实现 `AuditEventPublisher` Kafka adapter，序列化判别式 `AuditFact`（请求态 `GatewayAuditEvent` 与控制面 `ControlPlaneAuditEvent`），以非阻塞 `tryPublish` 返回有界接纳结果；实现有限 buffer、发送 timeout、broker 失败指标和不阻塞策略。真实 Kafka 协议、传输、失败和恢复证据只属于 T080，必须通过 `real-infra` 使用唯一 topic 验证；不得要求 T029 实现或证明 Kafka 传输。
- [ ] T081 [US4] 发布 rate-limit、blocklist、degraded-allow 等安全审计事件，敏感标识哈希/脱敏。
- [ ] T082 [US4] 编写 Lua 并发原子性、Redis timeout 三种 failure mode、bulkhead 取消/超时/许可释放和 429 契约测试。

## Phase 8 — Timeout, circuit breaker, retry and fallback [US5]

- [ ] T083 [US5] 配置 Reactor Netty 全局 connect/response timeout 和连接池上限。
- [ ] T084 [US5] 实现 route 级 timeout metadata adapter，并验证非法/无限 timeout 被拒绝。
- [ ] T085 [US5] 接入 Spring Cloud CircuitBreaker Reactor Resilience4j，按稳定 route/policy 名称配置。
- [ ] T086 [US5] 实现 circuit breaker fallback handler，输出受控 503/Problem Details。
- [ ] T087 [US5] 实现 retry policy adapter：默认 GET/HEAD/OPTIONS，最大尝试、总预算、backoff/jitter。
- [ ] T088 [US5] 非幂等 retry 必须检查 route explicit flag 和 `Idempotency-Key`，否则配置校验失败。
- [ ] T089 [US5] 禁止对 streaming/WebSocket/SSE 和超阈值 Body 启用 retry。
- [ ] T090 [US5] 接入 timeout/circuit/retry/fallback 指标和 trace event；熔断打开/拒绝必须发布稳定 decisionCode 的审计事件并验证脱敏字段。
- [ ] T091 [US5] 使用 mock downstream 测试 connection reset、slow response、5xx、half-open、retry exhaustion 和取消传播。

## Phase 9 — Canary routing, streaming, cache and docs [US6]

- [ ] T092 [US6] 实现 `CanaryPolicyEvaluator`：白名单优先、basis-point 百分比、稳定 salt/version。
- [ ] T093 [US6] 实现稳定 identity 选择和 hash；缺少 identity 默认 stable target。
- [ ] T094 [US6] 实现基于服务实例 metadata 的 `ServiceInstanceListSupplier`/LoadBalancer 过滤。
- [ ] T095 [US6] 灰度结果写 exchange attributes/Reactor Context，不使用 ThreadLocal。
- [ ] T096 [US6] 实现灰度快速归零和配置刷新测试，验证同一 identity 稳定命中。
- [ ] T097 实现 protocol routing：WebSocket、SSE、文件上传下载、streaming 标记和 Body filter bypass。
- [ ] T098 [RELEASE] 实现匿名 GET route opt-in local response cache；认证/private/no-store 响应禁止缓存。
- [ ] T099 [RELEASE] 实现 cache key 安全策略，禁止 Authorization/Cookie 泄漏和无界变体。
- [ ] T100 [RELEASE] 实现受保护 OpenAPI 聚合/代理，服务白名单、timeout、缓存和生产关闭开关。
- [ ] T101 编写 WebSocket/SSE/大文件流式测试，证明不聚合全量响应并保持 backpressure。

## Phase 10 — Management plane, health and configuration operations [US1][US7]

- [ ] T102 [US7] 配置独立 management port 和 Spring Security 管理链，只暴露必要 Actuator 端点。
- [ ] T103 [US7] 实现 liveness（仅进程内部）、readiness（有效策略/关键依赖）和 startup probes。
- [ ] T104 [US1] 实现 `GET /internal/gateway/status`、routes、policies 只读端点，以及 `GET /internal/gateway/operations/{operationId}` 异步刷新状态端点；状态端点报告 active 的持久化 revision/`committedAt`，operation 必须区分 `IN_PROGRESS` 与 `COMPLETED`，前者不输出 outcome/revision/operation reference/`committedAt`/`completedAt`，成功终态输出 receipt 对应的 revision、不透明 operation reference 和持久化 `committedAt`。operation registry 默认 10 分钟处理中租约、24 小时完成 TTL、10,000 条容量，过期返回 404，容量耗尽不驱逐处理中记录。
- [ ] T105 [US1] 实现 `POST /internal/gateway/policies/validate`，只校验不激活。
- [ ] T106 [US1] 实现 `POST /internal/gateway/policies/refresh`，要求管理 scope、审计和幂等保护；返回 202 时提供 operationId、acceptedAt/expiresAt；重启恢复未过期终态，非终态先与幂等结果对账，已发生快照提交时必须按不透明 operation reference 查询同事务 commit receipt 并恢复原 outcome/revision/document/`committedAt`；只有无法由幂等结果或 receipt 证明终态时，才安全结束为 `SOURCE_UNAVAILABLE/OPERATION_INTERRUPTED`，不得自动重放激活或借用该终态表示处理中。
- [ ] T107 [US7] 管理 API 绑定网络限制/mTLS 或可信代理规则，禁止从公网普通 route 访问。
- [ ] T108 [US7] 实现配置版本、last-known-good、最近刷新失败和依赖状态指标。
- [ ] T109 编写管理认证、端口隔离、health 语义、非法 refresh 和审计测试；覆盖 operation 容量、TTL/404、处理中租约、处理中禁止终态字段、成功 revision/operation reference/`committedAt`、重启终态恢复、active 已推进后的 receipt 对账、孤儿非终态安全结束及无界状态回归。

## Phase 11 — Release admission A: supply chain, container and Kubernetes assets

本 Phase 全部为 `[RELEASE]`，不属于常规功能开发默认范围。

- [ ] T110 [RELEASE] 创建多阶段 `Dockerfile`，使用非 root 用户、最小 runtime、固定基础镜像 digest 策略。
- [ ] T111 [RELEASE] 创建 `.dockerignore`，确保源码秘密、IDE 文件、测试数据和 Git 元数据不进入镜像。
- [ ] T112 [RELEASE] 创建 Helm chart/Kubernetes manifests：Deployment、Service、ConfigMap、Secret refs。
- [ ] T113 [RELEASE] 配置 requests/limits、HPA、PDB、anti-affinity/topology spread 和滚动策略。
- [ ] T114 [RELEASE] 配置 readOnlyRootFilesystem、drop capabilities、seccomp、non-root、临时卷。
- [ ] T115 [RELEASE] 配置 liveness/readiness/startup、preStop、graceful shutdown 和 termination grace period。
- [ ] T116 [RELEASE] 创建 NetworkPolicy：Ingress→Gateway、Gateway→Nacos/Redis/Kafka/IdP/services/OTLP，管理端口仅监控网段。
- [ ] T117 [RELEASE] 创建示例 Secret/Vault/KMS 接入文档，示例值全部为占位符。
- [ ] T118 [RELEASE] CI 生成 CycloneDX SBOM，执行依赖与容器扫描并设置严重级别门禁。
- [ ] T119 [RELEASE] CI 增加 secret scanning、许可证检查和构建产物 checksum/provenance。
- [ ] T120 [RELEASE] 编写 Docker/Kubernetes smoke test、滚动升级、Pod kill 和配置回滚演练脚本。

## Phase 12 — Development safety gates and release admission B

- [ ] T121 [RELEASE] 创建 k6/Gatling 场景：普通代理+JWT cache hit，输出 p50/p95/p99、RPS、错误、CPU、内存。
- [ ] T122 [RELEASE] 创建签名+nonce+解密+分布式限流场景，验证 NFR-002 crypto 延迟。
- [ ] T123 [RELEASE] 创建 burst、30 分钟 soak、连接中断和优雅停机场景。
- [ ] T124 [RELEASE] 验证单实例 4 vCPU 基准达到 NFR-003；未达到时先 profile/JFR 优化，再记录经批准的目标调整。
- [ ] T125 [DEV-GATE] 执行 Event Loop 阻塞检测；优先 BlockHound，若不兼容则使用 JFR/线程断言替代并记录 ADR。
- [ ] T126 [DEV-GATE] 执行内存/Body 聚合测试，证明超大/streaming 请求不会造成无界内存增长。
- [ ] T127 [DEV-GATE] 执行安全回归：no_verify、伪造身份头、伪造 Forwarded、replay、签名篡改、算法降级、CORS、Actuator 暴露。
- [ ] T128 [RELEASE] 执行 Redis/Kafka/Nacos/credential service/IdP 完整故障演练，验证每条 failure policy。
- [ ] T129 [RELEASE] 生成运维 Runbook：告警、路由回滚、credential rotation、Redis 故障、Kafka 积压、证书/JWK 问题。
- [ ] T130 [RELEASE] 更新 README：本地启动、配置、开发、测试、部署和安全注意事项。
- [ ] T131 [RELEASE] 运行 `mvn -B -ntp clean verify`、镜像扫描、集成测试、性能测试并将结果归档到 `build/reports` 或 CI artifacts。
- [ ] T132 [RELEASE] 对照 FR-001..FR-046、NFR-001..NFR-008 更新 traceability evidence，确保无未实现需求。
- [ ] T133 [RELEASE] 运行 `$speckit-converge`；若追加任务，继续 Implement/Converge，直至无缺口。

## Dependencies and execution order

- T001–T010 是全部工作的前置。
- T011–T021 为所有业务 phase 的领域/端口基础。
- T022–T032 路由 snapshot 完成后，后续 Filter 才可从稳定 policy 读取配置；T026/T027 只提供 source，T028 只提供两个真实 store adapter，T029 才把来源事件接入发布用例与失败观测。
- Phase 3 校正后的顺序为 T025 → T028 → T029 → T030 → T031 → T032：T029 提供 source-event V1 key 的窄金样；T030 完成显式 RouteDefinition 与完整 route-cache 刷新；T031 只完成旧路径配置示例；T032 最后提供跨任务集成证据。当前 T030 受 path grammar 与 snapshot 安装通知 HIGH blocker 阻塞，必须先取得用户对既有前置任务最小修复的显式重新授权。
- T033–T045 HTTP 边界必须先于认证和 crypto 上线。
- T046–T056 必须先于 T057–T070 中依赖 principal/channel 的策略。
- T071–T091 可以在认证/crypto 完成后由不同 Agent 并行开发，但共享 Filter 顺序和 Problem Details 契约。
- T092–T097、T101–T109 依赖 route snapshot 和 security foundation；T098–T100 延后到发布准入，不阻塞 T101–T109。
- T125–T127 是开发安全门禁，在相关功能完成后即可执行，不依赖 T110–T124。
- T098–T100、T110–T124、T128–T133 都是 `[RELEASE]`；只有用户明确要求发布准入时才执行。

## Parallelization guidance

- 常规开发可并行：T011–T016、T019–T020；T033/T042/T043/T044；T057–T060；T072–T078。
- 发布阶段可并行：T098–T100、T110–T119、T121–T124。
- 不可由多个 Agent 同时修改：runtime snapshot 激活器、全局 Filter order 常量、SecurityWebFilterChain、主 `application.yml`、route schema。
- 子 Agent 可做只读审计、测试编写和独立 adapter；主 Agent 负责集成。
