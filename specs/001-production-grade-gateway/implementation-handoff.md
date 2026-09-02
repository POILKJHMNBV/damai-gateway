# Codex Implementation Handoff Prompt

将下面内容作为后续 Codex 会话的首条消息：

```text
你正在一个已完成 Phase 1 与 Phase 2 契约基础的 Java 网关项目中工作。请把
specs/001-production-grade-gateway/
视为本次实现的唯一 SDD 权威输入。

在修改代码前：
1. 先阅读仓库中所有适用的 AGENTS.md，再严格按其中顺序读取 BASELINE-OVERRIDE.md、spec.md、clarify.md、plan.md、data-model.md、tasks.md、implementation-handoff.md；随后按任务需要读取 research.md、analyze.md、contracts/* 和 checklists/requirements.md。
   修改任何 Spec Kit 管理文档前，必须完整读取相关 `SKILL.md`。`checklists/` 只能保存预实施（pre-implementation）需求质量检查项；动态验收证据只能写入本文件的状态表；requirements checklist 新增治理项必须保持 `[x]`，不得制造阻塞 `speckit-implement` 的执行期未勾选项。
2. 检查现有 pom.xml、groupId、包结构、Git 状态和 .specify/.agents/skills。
3. T001–T021 已完成并有测试证据；除非用户明确重新打开指定任务，不得重复实现。
4. Java 17、Spring Boot 3.3.0、Spring Cloud 2023.0.2、Spring Cloud Alibaba 2023.0.1.0 与 Maven 3.x 基线固定，不得重新选择或升级。
5. 未经测试不得声称完成。
6. Phase 3 当前治理状态：T017、T018、T022–T029 保持完成；T025 已完成 CL-079 application 生产者和 CL-080 恢复用例；T028 已由提交 `601123e` 完成真实 Redis/LKG 持久化收口及 real-infra Redis 证据；T029 已于 2026-09-01 通过独立验收。T030–T032 为未完成，不得重新实现 T025/T028/T029，且不得把提交 `0961779` 的文档契约单独当作 T029 生产实现证据。

开始任何生产修改前，必须先选择下述执行模式、通过对应门禁并把结论写入当前切片证据：
1. Definition of Ready：按 `requirement → provider → consumer → port/type → persistence point → linearization point → failure sequence → test level → task ID → blocker` 完成全链路盘点；确认用户授权 task ID、依赖顺序、失败序列和测试层级，并验证端口能表达要求。端口不可实现、契约缺失或矛盾时，在生产修改前停止并报告。
2. Contract Composability：Definition of Ready 后立即对每条 provider→consumer 边界证明 provider 合法输出集合是 consumer 可接受输入集合的子集，或存在总定义、安全、确定性的转换。逐边记录字段矩阵：`Field → provider validation/normalization → consumer acceptance → transformation → information loss → failure owner → boundary vectors → test`；信息损失不得删除恢复、安全、审计或外部正确性所需事实。
3. Failure-Sequence-First Tests：从完整失败序列设计测试，覆盖适用的 crash/retry/concurrency/expiry/cancellation/restart 窗口；跨任务不变量必须有贯穿真实 provider/consumer 边界的端到端失败序列测试，分离的单元测试不能替代。
4. Evidence Mapping：逐项记录 `requirement/invariant → failure sequence → production linearization point → concrete test method → executed report`，并记录实际执行命令和结果。`clean verify` 只证明其已执行测试通过，不证明验收覆盖完整。
5. Independent Acceptance Review：实现后从源需求重新审阅，忽略 tasks.md 既有 `[x]`，重新走完整链路并按 CRITICAL/HIGH/MEDIUM/LOW 分级；存在 CRITICAL/HIGH 时不得完成。

失败归属必须且只能使用以下类别：`INPUT_VALIDATION_FAILURE`、`FACT/INTERNAL_MAPPING_FAILURE`、`APPLICATION_PORT_FAILURE`、`OUTBOUND_ADMISSION_FAILURE`、`EXTERNAL_DELIVERY_FAILURE`。事实构造、协议映射或内部模型不兼容不得归类为出口接纳或外部投递失败。这五类是治理证据分类（governance evidence classification），不重命名生产 decision/metric code；每个运行时代码必须在记录的边界和线性化点映射到且只映射到一个类别。

高风险契约触发器包括：新增/修改 application port；新增 provider→consumer 连接；consumer 新增 regex、enum、长度或格式约束；identifier/checksum/canonicalization/serialization/fingerprint 转换；persistence/restart/TTL/fencing/linearization；security/audit/identity/crypto。命中任一项时必须先完成跨任务契约闭合。

执行模式固定为：
- 普通、无跨任务契约变更任务：`candidate implementation → fresh-session independent acceptance`。
- 命中高风险契约触发器任务：`contract closure → fresh-session independent contract acceptance → candidate implementation → fresh-session independent implementation acceptance`。
- 所有独立验收都必须从源需求重建证据，不得依赖实现会话假设或既有 `[x]`。

在用户明确授权的 task ID 内发现实现缺陷时，自行修正并重跑受影响门禁；如果发现契约缺口、契约矛盾、端口不可实现、相邻任务变更、基线变更或范围扩张，立即停止并报告，不得静默修改。只有生产实现、完整失败序列测试、普通构建、所需 real-infra 证据、跨工件一致性以及独立验收全部通过且无 CRITICAL/HIGH blocker 时，才能把任务改为 `[x]`；原有 `[x]` 本身不是验收证据。

### Dynamic acceptance evidence status table

每个实现切片在任务证据中复制并维护下表。`Status` 只能使用 `PENDING`、`PASS`、`N/A` 或 `BLOCKED`；`N/A` 必须在 `Evidence / reason` 中说明理由，任何 `PENDING` 或 `BLOCKED` 都禁止把任务改为 `[x]`。

| Acceptance evidence | Status | Evidence / reason |
|---|---|---|
| Authorized task IDs and dependency order | PENDING | |
| Complete requirement-to-blocker review chain | PENDING | |
| Ports represent all required states and recovery outcomes | PENDING | |
| Complete failure-sequence and cross-task tests | PENDING | |
| Requirement-to-executed-report evidence mapping | PENDING | |
| `mvn -B -ntp clean verify` and executed reports | PENDING | |
| Required per-component real-infrastructure evidence | PENDING | |
| Cross-artifact consistency | PENDING | |
| Independent acceptance review without CRITICAL/HIGH findings | PENDING | |
| Authorized-scope-only change review | PENDING | |

随后执行 $speckit-implement：
- 只执行用户在当前会话中明确指定的 task ID；没有明确 task ID 时不得自行选择任务。
- 策略契约必须保持：严格 SemVer 2.0.0 precedence（仅 build metadata 不同属于同一准入版本）、原始小写 64 位 SHA-256、JCS checksum 排除顶层 checksum；公开校验端口只返回安全结果，外部 PUBLISH 只携带有界 raw JSON/idempotency key。完整校验后仅能在 `application.service.routing` 内部签发 package-private `ValidatedRoutePolicyDocument`，内部 package-private `ActivateRoutePolicyCommand` 的 PUBLISH 只能消费该可信产物，不能消费普通 bundle；ROLLBACK 只携带 version/checksum/idempotency key，并从可信历史精确加载原始 JSON 后重新签发可信产物。
- T025 只负责 `RoutePolicyPublicationUseCase` 的 PUBLISH/ROLLBACK 应用编排、幂等、完整校验、SemVer admission 结果处理、`GatewayRuntimeSnapshot` 与进程内 `AtomicReference`，测试只使用 fake `RuntimeSnapshotStore`；T028 才实现真实 `RuntimeSnapshotStore` 与真实 `PolicyActivationIdempotencyStore` adapter，负责原子提交、历史/LKG/最高水位、共享单调 revision、retention、损坏检测和重启恢复。不得跨任务搬移职责。
- T026 的 `NacosRoutePolicySource` 固定位于 `infrastructure.nacos`，只能输出有界 raw JSON；不得构造 domain、调用 `RoutePolicyPublicationUseCase` 或直接修改 runtime snapshot。Nacos 配置变更的入站 adapter 固定位于 `interfaces.config`，由 T029 负责调用发布用例并连接来源失败与指标、日志、审计；不得在 infrastructure 中承担应用编排。
- T027 的 classpath/local source 是运维配置的只读静态灾备 raw JSON 输入，使用与 T028 持久化 LKG 镜像不同的文件/目录和职责，不写回、不保存 runtime snapshot 或幂等状态。
- T028 同时实现真实 `RuntimeSnapshotStore` adapter 和真实 `PolicyActivationIdempotencyStore` adapter，只实现端口持久化语义。Redis 是集群共享 revision、历史、最高水位、commit receipt 和激活幂等状态的权威原子存储；本地完整性校验文件仅是独立的 LKG 启动灾备镜像，不是第二线性化点。T028 不重新实现 T025 的校验、SemVer admission、发布/回滚或幂等编排。禁止 T028 根据幂等键、fingerprint、version、checksum、revision 等重新推导逻辑 `ActivationCommitReference`；允许对 application 已提供的不透明 reference 做确定性、脱敏、有界的 Redis field 编码，但 receipt 与完成记录必须保存并恢复原始逻辑 reference。
- T029 只连接来源事件、`RoutePolicyPublicationUseCase`、`GatewayRuntimeSnapshotRecoveryUseCase` 与失败指标/结构化日志/审计；生命周期恢复只能调用 `application.port.in` 恢复用例，interfaces 不得依赖 `application.port.out`。无效更新或来源故障继续使用旧 snapshot，不重新实现 source、校验器或 persistence。T029 负责 source-event V1 key 实现及窄金样；T032 在 T029 之后提供最终跨任务集成证据。
- T029 的控制面审计只调用 `AuditRecordingUseCase`。判别式 `AuditFact` 保持请求态
  `GatewayAuditEvent` 强校验，并用独立 `ControlPlaneAuditEvent` 表达配置生命周期，禁止伪造
  trace/request/route/HTTP/policy 字段。T080 缺席时 composition root 注入显式 unavailable 的
  `AuditRecordingService`；安装 T080 后注入其非阻塞有界 `AuditEventPublisher.tryPublish`。
  application 不缓存、不重试、不等待 Kafka；T029 对事实映射失败记录 `FACT_MAPPING_FAILURE`，对
  已构造事实后的 unavailable/saturated/failure 写低基数指标与安全日志，不静默成功、不递归审计。
  原始 sourceId 只在映射为安全 source reference 时存在，不能进入审计、日志或指标 tag；raw JSON、地址、凭据和
  checksum 之外的配置内容禁止进入日志/审计。Kafka 真实传输、buffer、timeout 和 real-infra
  证据只属于 T080。
- `RuntimeSnapshotStore.commitPublication`/`commitRollback` 是各自动作的唯一线性化点，必须返回持久化 revision 与最终 active document；PUBLISH/ROLLBACK 共用一条 revision 序列。`AtomicReference` 只接受 revision 更高的提交结果，不能按 SemVer 阻止显式回滚覆盖，也不能在提交前切换。持久化提交成功后，幂等 complete 失败不得 release；重试必须与持久化提交/活动状态对账恢复或命中同一幂等提交。`RuntimeSnapshotStore` 不得从 bundle 反序列化原始 JSON。
- `RoutePolicyPublicationUseCase` 必须用判别状态区分 `IN_PROGRESS` 与 `COMPLETED`；处理中不携带 outcome、revision 或 `completedAt`，不得借用 `UNCHANGED`/`SOURCE_UNAVAILABLE` 或伪造完成时间。`ACTIVATED`、`ROLLED_BACK`、`UNCHANGED` 等成功终态必须携带持久化 revision；`StoredActivationResult` 保存同一 revision，并原样重放 outcome、version、checksum、revision、decisionCode 和 `completedAt`。
- 每次成功或幂等快照提交都必须在同一持久化事务中写入有界 commit receipt：receipt 以不透明 `ActivationCommitReference` 精确查找，保存原 outcome、revision、最终 `StoredRoutePolicyDocument` 和持久化 `committedAt`。后续操作推进 active 后 receipt 仍是原提交事实；其 TTL 不短于 activation completed TTL，最大条目数为有限正数，不得驱逐仍被未过期完成记录引用的 receipt。`RevisionedActiveSnapshot` 也保存同源持久化 `committedAt`，应用层不得补造。
- 激活操作指纹必须是确定性 V1 字节帧：固定 domain 后每个字段以 4-byte unsigned big-endian 长度前缀加精确字节编码；PUBLISH 为模式+精确 raw UTF-8 JSON，ROLLBACK 为模式+严格 SemVer+lowercase checksum，整帧计算 SHA-256，禁止直接拼接无长度边界的字符串。
- `GatewayRuntimeSnapshot` 属于 application model，不属于 domain；只读查询端口返回 `Optional<GatewayRuntimeSnapshot>`，未初始化时返回 empty 而不制造默认策略。每个请求只在开始时读取一次 snapshot 对象，并在请求上下文内贯穿使用，不得反复读取 `AtomicReference`。
- 激活幂等存储必须原子绑定精确操作指纹并设置有限 lease/TTL/条目上限，每次 claim/reclaim 生成新 fencing token，complete/release 必须拒绝旧 token。`ValidatedRoutePolicyDocument` 构造器与签发入口保持 package-private。`ReleaseTarget.versionLabel` 可选，traffic/canary map key 必须等于内部 policyId；没有经批准的内部场景时拒绝 CONNECT/TRACE。
- Draft 2020-12 schema validator 必须显式开启 format assertion；不得把 date-time、URI 等 format 只当注解。
- `DomainLimits`、领域构造器与 route-policy schema 的资源硬上限必须一致，adapter 不得放宽；审计主体/IP 只能使用版本化 HMAC-SHA-256 伪名值对象；按仓库所有者决定，默认 profile 保持 real-infra 供工作站真实组件开发，普通构建测试必须显式使用 local/test，生产必须显式使用 prod 且不得继承开发值。
- 采用 CL-082 方案 A：需要验证 Nacos、Redis、Kafka 真实协议、原子性、持久化或故障语义的基础设施集成测试必须启用 `real-infra`，通过 `application-real-infra.yml` 直连仓库所有者的本地虚拟机组件；Docker/Testcontainers 仅为可选替代，不是完成前提。普通单元、契约、ArchUnit、WebTestClient 测试及 `mvn -B -ntp clean verify` 继续显式使用 local/test 并保持外部基础设施无关。真实组件测试使用唯一 namespace/key prefix/dataId/topic，只清理自身创建的数据，禁止清空共享 Redis、覆盖共享 Nacos 配置或删除共享 topic；运行 `mvn -B -ntp verify -Preal-infra` 后分别报告各组件结果。
- 对明确指定的多个 task，遵守 tasks.md 的依赖和顺序。
- `[RELEASE]` task 不属于常规开发默认范围，只有用户明确要求发布准入时才执行；`[DEV-GATE]` 不得因发布任务延期而跳过。
- 每完成一项，在 tasks.md 中将对应复选框改为 [x]。
- 改为 [x] 前，把 handoff 中的 Dynamic acceptance evidence status table 复制到该任务实现证据并逐项完成；不适用项使用 `N/A` 并给出理由，不能直接跳过。
- 一个 coherent task slice 完成后运行一次 `mvn -B -ntp clean verify`。
- 完成当前会话明确指定的 task ID 后立即停止。
- 发现其他缺口只记录，不自动进入相邻任务、下一个 task ID 或下一 Phase。
- 不得引入 SNAPSHOT、阻塞 Feign、RestTemplate、Future.get、Thread.sleep、同步 Redis、普通 ThreadLocal 请求上下文或阻塞式 Semaphore acquire。
- 不得通过关闭 Spring 版本兼容校验来解决版本冲突。
- 不得记录 Token、私钥、解密后的敏感 Body。
- 生产配置不得复制 `application-real-infra.yml` 的本地开发值；不得提交、push、改写 Git 历史或修改远程配置。

最终只输出当前会话已完成的 task ID、验证结果、未完成项和风险，然后停止。只有用户明确要求时才运行 `$speckit-converge`，且不得自动继续实施追加任务。
```

## Phase 3 recommended slices

后续会话一次只授权一个切片。T025、T028、T029 已完成；当前 Phase 3 剩余治理顺序是
T030、T031、T032（最终跨任务集成证据）。每片完成并通过
`mvn -B -ntp clean verify` 后停止，不自动进入下一片。

## Historical route-policy validation and contract record

以下内容是各日期切片完成时的历史证据，不覆盖本文顶部的当前治理状态，也不得据此重新打开已完成任务。

截至 2026-08-29，T022、T023、T024 均已完成。本次仅重新打开并完成 T023 的最窄稳健性修复：
严格 JSON parser 固定拒绝重复键、comments、single quotes、unquoted fields、非标准数值和
trailing JSON token；语义收集对错误根值、容器和元素类型只返回稳定排序的 `PolicyViolation`，
并保持 raw JSON 不进入结果。ObjectMapper 测试注入构造器保持包内可见，不能成为外部安全配置 API。

T017 的 `RuntimeSnapshotStore` 契约已于 2026-08-29 重新打开并完成修正：
`loadLastKnownGood` 返回 `RevisionedActiveSnapshot`；`commitPublication` 与
`commitRollback` 都返回 `SnapshotCommitResult`。成功/幂等结果携带持久化 revision 与最终
active document，幂等命中复用既有 revision；冲突结果不携带 snapshot。该修正只有纯 Java
`CompletionStage` 端口、不可变结果类型、契约测试和 ArchUnit 证据，没有创建 adapter，
也没有实施 T025/T028。

T026、T027 已完成并收口 Nacos/local source 生命周期与 source-event 接缝。T025、T028 的
既有歧义提交和 Redis adapter 证据仍保留，但因 `0961779` 引入的跨任务契约尚未落到生产实现，
两项均重新置为未完成；T029 及后续任务仍未实施。T017、T018 保持完成，不得重新打开。

2026-08-30 已按编号重新打开并完成 T017/T018 的 T025 前置契约收口。T017 新增纯 Java
`ActivationCommitReference`、`ActivationCommitReceiptPolicy`、`SnapshotCommitReceipt`，
两种提交接收 reference 并新增按 reference 异步查询 receipt；
`RevisionedActiveSnapshot` 增加持久化 `committedAt`，`StoredActivationResult` 增加成功终态
必需 revision。T018 新增 `PublicationExecutionStatus`/`RoutePolicyPublicationResult`，
`IN_PROGRESS` 不携带终态，`COMPLETED` 必须携带 terminal result；成功终态同时携带
version/checksum/revision/`completedAt`。契约测试与 ArchUnit 已覆盖 active 推进后恢复、
receipt/reference/幂等键脱敏、执行态不变量、admin contract 对齐和无框架依赖。
本次没有实施 T025/T028，也没有创建发布服务或持久化 adapter。后续实施 T025 时只使用
fake store 验证应用侧编排和恢复；T028 才实现 receipt 与 snapshot 同事务原子持久化。
不得在本次证据基础上开始激活、水位、幂等、Nacos、持久化或 RouteDefinition 工作。

## 2026-08-31 Phase 3 cross-task contract amendment

本次只收口契约，不修改 Java，不实施 T029。后续实现必须遵守
`contracts/phase3-cross-task-contracts.md`：

- T025 application 只生成一次新的不透明 `ActivationCommitReference`，不得从幂等键、
  fingerprint、version、checksum 或 revision 推导，并将同一引用传给
  `RuntimeSnapshotStore` 的原子提交和幂等 `complete`；成功 `StoredActivationResult` 必须
  显式保存该引用。T028 只能持久化和按传入引用查找 receipt，不得复制 application 私有
  reference 算法或从业务字段重新推导逻辑 reference；可以对已提供的不透明 reference 做
  确定性、脱敏、有界的 Redis field 编码，但 receipt 与完成记录必须保存并恢复原始逻辑
  reference。幂等完成写入必须原子保证 receipt 存在、逻辑未过期且有效期覆盖完成记录剩余
  TTL，提交已经落库时任何 complete 失败都不得 release claim。
- application 提供 `GatewayRuntimeSnapshotRecoveryUseCase` 启动恢复入站用例：读取
  `RuntimeSnapshotStore.loadLastKnownGood()`，对精确 raw JSON 重新完整校验，按持久化
  revision 更新同一个 `GatewayRuntimeSnapshot`；不产生新 revision、receipt 或幂等记录。
  T029 生命周期协调器只能依赖 `application.port.in` 调用它，interfaces 不得依赖
  `application.port.out`。
- T029 对 `AVAILABLE` source event 使用固定 domain
  `damai.gateway.route-policy.source-event.v1`，按 `[domain, sourceId, exactRawJson]` 做
  4-byte unsigned big-endian 长度帧并计算小写 SHA-256；sequence 只作诊断，不进入键。相同
  sourceId 和精确 raw UTF-8 JSON 必须跨重启得到相同键，无候选事件不生成发布键。

该契约补充当时要求不得重新打开 T017/T018/T025，并先补齐 T028 的
reference/TTL/rollback 线性化/`committedAt`/receipt 逻辑过期/LKG 并发安全，再实施 T029；这些 T028 要求现已由提交 `601123e` 完成。T029 自己提供 source-event V1
key 的窄金样；T032 必须在 T029–T031 之后最后提供跨任务集成证据，不再作为 T029 的前置条件。
不得把本次文档更新当作生产实现证据。

## 2026-08-31 T025 CL-079/CL-080 production closure

本次只执行 T025。application 不再从幂等键或 fingerprint 派生提交 reference，而是为未完成
激活生成一次新的不透明随机值，以幂等容量为硬上限维持同进程歧义对账关联；同一引用贯穿
`commitPublication`/`commitRollback`、receipt 原事实恢复和成功 `complete`。成功
`StoredActivationResult` 强制同时携带 revision/reference，非成功终态二者同时为空；公开
`RoutePolicyActivationResult` 未暴露 reference。旧 Redis 格式仅保留显式未关联兼容哨兵，
原始逻辑 reference 的 Redis 持久化与跨重启/reclaim 恢复仍属于未完成的 T028，不得把该哨兵
当作 T028 证据。

新增 `GatewayRuntimeSnapshotRecoveryUseCase` 及有界判别结果，由同一个
`RoutePolicyPublicationService` 实现并更新其既有 `AtomicReference`。恢复只调用
`loadLastKnownGood()`，对持久化 raw JSON 重跑 schema、映射、语义和 JCS/checksum 全链路；
只有更高 revision 才 CAS 安装。empty、invalid、stale、store failure 均保持当前 snapshot，
且不调用 commit、receipt、revision 或任何幂等写操作。

测试全部使用有状态 fake store；覆盖 reference 成败不变量、完成重放、commit/complete 同值、
complete 失败不 release、receipt 原 reference 恢复、恢复矩阵及只读副作用。ArchUnit 证明恢复
入站端口实现在 `application.service`，并保留 interfaces 不依赖 `port.out`。最终
`mvn -B -ntp clean verify` 通过：119 tests，JaCoCo、Spotless、SpotBugs 全部通过。未修改
Redis adapter、Nacos/local source、RouteDefinition、Spring/Maven/Java 基线，未实施 T028/T029。

## 2026-08-31 T029 prerequisite audit contract closure

本切片只闭合 T029 实施前的控制面审计契约，不实现 `interfaces.config` 协调器、source-event
V1 key、Kafka adapter、RouteDefinition 或 T030–T032。新增判别式 `AuditFact`，保持请求态
`GatewayAuditEvent` 的 trace/request/route/HTTP/policy 强校验，并以独立
`ControlPlaneAuditEvent` 表达来源发布和启动恢复；控制面事实没有请求态字段或通用属性 map。

`AuditRecordingService` 成为 `AuditRecordingUseCase` 的 application provider，只执行一次
`AuditEventPublisher.tryPublish` 非阻塞有界接纳。T080 缺席时无参 unavailable provider 立即
返回 `OUTLET_UNAVAILABLE`，不缓存、不重试、不等待 broker；出口饱和、不可用和异常均映射成
稳定状态，供后续 T029 写低基数指标与安全日志。T080 仍独占 Kafka buffer、发送 timeout、真实
传输和 real-infra Kafka 证据。T029/T080 仍未完成，tasks.md 的 T029 保持 `[ ]`。

## 2026-09-01 T029 candidate implementation blocker remediation evidence

本切片仅实现 T029 候选，不实施 T030–T032，不修改 T029 checkbox。新增
`interfaces.config.SourceEventIdempotencyKeyFactory`，按固定 domain、sourceId、精确 raw JSON
逐字段写入 4-byte unsigned big-endian UTF-8 长度帧，并计算小写 SHA-256；sequence 不进入帧，
无候选事件返回 empty。新增 `ControlPlaneAuditSourceReference`，按固定 audit domain
`damai.gateway.route-policy.audit-source-reference.v1` 与精确
sourceId 逐字段写入相同格式的长度帧，输出 `source:v1:<64 位小写摘要>`；`ControlPlaneAuditEvent`
只接受该安全 typed reference。该映射覆盖 `/`、`@`、Unicode、长度 1/256，原始 sourceId 不进入
审计事实、toString、日志或指标。`RoutePolicySourceEventCoordinator` 的 AVAILABLE 只调用
`RoutePolicyPublicationUseCase.publish`，启动恢复只调用 `GatewayRuntimeSnapshotRecoveryUseCase`；
所有同步、null-stage 和异步异常均由 `handle` 消费并映射为固定低基数观测。事实构造失败单独记
`FACT_MAPPING_FAILURE`，不调用审计出口、不覆盖发布结果或 snapshot；事实构造成功后的审计出口
失败才记 `OUTLET_FAILURE`。EMPTY/REJECTED/UNAVAILABLE、发布终态和恢复矩阵按控制面契约观测。

`RoutePolicyControlPlaneConfiguration` 在真实 runtime store 开启时组装 T025/T028 production
beans 与 T029 coordinator；T080 缺席时始终提供显式 unavailable 的 `AuditRecordingService`。
production wiring 测试使用真实 Redis adapter 类型和 Boot auto-configuration，仅构造 bean 图，
不连接外部组件，也不注入测试 fake。

### Provisional evidence mapping

| Requirement / invariant | Failure sequence | Production linearization point | Concrete test method | Executed report |
|---|---|---|---|---|
| source-event V1 精确帧与固定金样 | domain/source/raw 按序编码并计算摘要 | 完整帧 SHA-256 digest | `SourceEventIdempotencyKeyFactoryTest.matchesSourceEventV1GoldenVector` | `target/surefire-reports/TEST-com.damai.gateway.interfaces.config.SourceEventIdempotencyKeyFactoryTest.xml` |
| 跨实例稳定且排除 sequence | 相同 source/raw、不同实例/sequence | 确定性 digest | `remainsStableAcrossInstancesAndExcludesSequence` | 同上 |
| sourceId/raw UTF-8 字节敏感 | 改变来源、raw 空白或 Unicode 字节 | 确定性 digest | `changesForSourceIdRawWhitespaceOrAnyRawUtf8Byte` | 同上 |
| 无候选不生成 key/不发布 | EMPTY/REJECTED/UNAVAILABLE | 不存在发布线性化点；断言零调用 | `doesNotCreateAKeyForEventsWithoutCandidate`、`eventsWithoutCandidateNeverPublishAndMapToTheirFixedAuditOutcomes` | source key/coordinator Surefire reports |
| AVAILABLE 精确委托 | candidate 对象与生成 key 交给 publish | T028 `commitPublication`（T029 不另设） | `availablePassesTheExactCandidateAndGeneratedKeyToPublication` | `target/surefire-reports/TEST-com.damai.gateway.interfaces.config.RoutePolicySourceEventCoordinatorTest.xml` |
| 发布执行态/终态/异常观测 | IN_PROGRESS、ACTIVATED、UNCHANGED、REJECTED、CONFLICT、SOURCE_UNAVAILABLE、同步/null/异步失败 | 发布结果完成观察；生效仍属于 T028 commit | `publicationInProgressSuccessRejectionConflictAndDependencyFailureAreObserved`、`synchronousNullStageAndAsynchronousPublicationFailuresAreBoundedlyObserved` | coordinator Surefire report |
| 启动恢复仅委托入站用例 | Spring ready 后恢复；五状态及三类异常 | T025 更高 revision snapshot CAS | `springApplicationReadyEventTriggersRecoveryWithoutARecoveryPublication`、`startupRecoveryOnlyDelegatesAndObservesTheCompleteStatusMatrix`、`recoverySynchronousNullStageAndAsynchronousFailuresAreBoundedlyObserved` | coordinator Surefire report |
| 合法 sourceId 到审计引用总定义 | `/`、`@`、Unicode、长度 1/256 经过固定摘要映射 | `ControlPlaneAuditSourceReference.fromSourceId` | `ControlPlaneAuditSourceReferenceTest.auditReferenceMappingIsTotalForAllLegalSourceIds`、`RoutePolicySourceEventCoordinatorTest.legalSourceIdsPublishAndCreateValidAuditFacts` | `target/surefire-reports/TEST-com.damai.gateway.domain.audit.ControlPlaneAuditSourceReferenceTest.xml`、coordinator Surefire report |
| 审计引用固定金样与安全性 | 固定 domain/sourceId 摘要；引用不含原始 sourceId | `ControlPlaneAuditSourceReference` SHA-256 frame | `matchesControlPlaneAuditSourceReferenceGoldenVector`、`referenceNeverContainsRawSourceId`、`ControlPlaneAuditEventTest.diagnosticsAreBoundedAndRedactedFromText` | source-reference/coordinator Surefire reports |
| sequence 不影响发布 key 或审计引用 | 相同 source/raw、不同 sequence | 两个确定性 frame digest | `RoutePolicySourceEventCoordinatorTest.sequenceDoesNotChangePublicationKeyOrAuditSourceReference`、`SourceEventIdempotencyKeyFactoryTest.remainsStableAcrossInstancesAndExcludesSequence` | source key/coordinator Surefire reports |
| 审计事实映射失败与出口失败分离 | 映射失败；出口 unavailable/saturated/failure/throw/null | 事实构造与 `AuditRecordingUseCase.record` 两阶段边界 | `RoutePolicySourceEventCoordinatorTest.mappingFailureUsesFactMappingFailureAndDoesNotCallAuditOutlet`、`auditUnavailableSaturatedFailureAndExceptionNeverHideTheSourceResult` | coordinator Surefire report |
| raw/log/metric/audit 安全与低基数 | 敏感 raw 候选贯穿成功路径 | 指标 increment 与审计 admission | `logsMetricsAndAuditNeverContainRawJsonOrHighCardinalityTags` | coordinator Surefire report |
| interfaces.config 不依赖 port.out | 静态依赖扫描 | 架构门禁 | `ArchitectureRulesTest.interfacesDoNotDependOnOutboundPorts` | `target/surefire-reports/TEST-com.damai.gateway.architecture.ArchitectureRulesTest.xml` |
| production 依赖可构造 | 真实 adapter/应用服务/协调器 bean 图刷新 | Spring bean graph refresh | `RoutePolicyControlPlaneConfigurationTest.constructsTheProductionControlPlaneGraphWithoutTestFakesOrExternalCalls` | `target/surefire-reports/TEST-com.damai.gateway.bootstrap.config.RoutePolicyControlPlaneConfigurationTest.xml` |

### Dynamic acceptance evidence status table

| Acceptance evidence | Status | Evidence / reason |
|---|---|---|
| Authorized task IDs and dependency order | PASS | 仅 T029；T025/T028 前置完成，T032 后置，未实施 T030–T032 |
| Complete requirement-to-blocker review chain | PASS | 当前会话在生产修改前输出完整 DoR，结论 READY |
| Ports represent all required states and recovery outcomes | PASS | publication、recovery、audit 判别状态覆盖完整矩阵，无契约修改 |
| Complete failure-sequence and cross-task tests | PASS | T029 窄失败序列已执行；T032 跨任务最终证据明确后置且不属于本切片 |
| Requirement-to-executed-report evidence mapping | PASS | 见上表具体方法与 Surefire XML |
| `mvn -B -ntp clean verify` and executed reports | PASS | 2026-09-01 15:02 +08:00：159 tests，0 failure/error/skipped；JaCoCo、Spotless、SpotBugs 通过；报告位于 `target/surefire-reports/` |
| Required per-component real-infrastructure evidence | N/A | T029 不验证 Nacos/Redis/Kafka 真实协议、原子性或持久化语义 |
| Cross-artifact consistency | PASS | `speckit-analyze` 只读分析与关键字/边界核对确认 sourceReference、算法、FACT_MAPPING_FAILURE、T029 scope 在 spec/clarify/plan/data-model/tasks/contract/handoff 一致 |
| Independent acceptance review without CRITICAL/HIGH findings | PENDING | 当前会话四门禁自查未发现 CRITICAL/HIGH；按用户要求留给独立验收会话 |
| Authorized-scope-only change review | PASS | 仅 T029 生产类型/协调器、相关测试和 T029 文档证据；保留两处既有独立验收测试修改，未改 T029 checkbox 或相邻任务 |

报告路径：`target/surefire-reports/`、`target/site/jacoco/index.html`、
`target/spotbugsXml.xml`。由于正式独立验收仍为 PENDING，T029 必须保持 `[ ]`。

## 2026-09-01 T029 final independent acceptance evidence

本次忽略既有复选框和前一实现者结论，从 constitution、全部 SDD/contracts/checklist/handoff
重新建立 T029 的完整评审链。验收仅授权 T029，未实施 T030、T031、T032，未 commit、未 push。

独立审查发现并修复 1 个 HIGH 实现缺陷：若 `RoutePolicyPublicationUseCase.publish` 违反语义返回
`ROLLED_BACK`，协调器原先虽将其分类为 `PUBLICATION_FAILED`，仍把回滚的 version/checksum/revision
传入控制面发布失败事实，导致领域不变量拒绝该事实并误记为 `FACT_MAPPING_FAILURE`。修复后该契约
违例只形成不携带伪造发布元数据的依赖失败审计；当前 snapshot 和持久化事实仍由 application/T028
拥有。`publicationInProgressSuccessRejectionConflictAndDependencyFailureAreObserved` 已覆盖该序列。

### Final independent acceptance matrix

| Requirement / invariant | Provider → consumer / port | Persistence / linearization point | Failure sequence | Test method / executed report | Result |
|---|---|---|---|---|---|
| source-event V1 逐字节帧、sequence 排除 | T026/T027 `RoutePolicySourceEvent` → T029 factory → publication `port.in` | T029 完整帧 SHA-256；发布生效仍为 T028 commit | 同 source/raw 跨实例和不同 sequence；source/raw/空白/Unicode 字节变化 | `matchesSourceEventV1GoldenVector`、`remainsStableAcrossInstancesAndExcludesSequence`、`changesForSourceIdRawWhitespaceOrAnyRawUtf8Byte`；source-key Surefire XML | PASS |
| 无候选完全绕过发布 | T026/T027 状态事件 → coordinator | 无发布线性化点；零调用 | EMPTY/REJECTED/UNAVAILABLE | `doesNotCreateAKeyForEventsWithoutCandidate`、`eventsWithoutCandidateNeverPublishAndMapToTheirFixedAuditOutcomes`；source-key/coordinator XML | PASS |
| 异步异常被观察且不阻塞 | publication/recovery `port.in` → coordinator | CompletionStage 完成观察；不等待 | 同步异常、null stage、已失败 future、延迟失败 future | `synchronousNullStageAndAsynchronousPublicationFailuresAreBoundedlyObserved`、`delayedPublicationFailureDoesNotBlockAndIsObservedAfterCompletion`、`recoverySynchronousNullStageAndAsynchronousFailuresAreBoundedlyObserved`、`delayedRecoveryFailureDoesNotBlockAndIsObservedAfterCompletion`；coordinator XML | PASS |
| 恢复只调用 application.port.in | T025 recovery provider → T029 lifecycle consumer | T025 更高 revision CAS | Spring ready、RECOVERED/EMPTY/INVALID/STALE/STORE_UNAVAILABLE/异常 | `springApplicationReadyEventTriggersRecoveryWithoutARecoveryPublication`、`startupRecoveryOnlyDelegatesAndObservesTheCompleteStatusMatrix`、`ArchitectureRulesTest.interfacesDoNotDependOnOutboundPorts` | PASS |
| 控制面事实不伪造请求字段 | T029 mapper → `ControlPlaneAuditEvent` → audit `port.in` | 领域构造器不变量 | 来源/恢复全矩阵、publish 误返 ROLLED_BACK | `ControlPlaneAuditEventTest`、`publicationInProgressSuccessRejectionConflictAndDependencyFailureAreObserved` | PASS |
| 审计出口缺失/失败正确处理 | unavailable/有界 publisher → `AuditRecordingService` → T029 | 单次 `tryPublish` 接纳 | missing、unavailable、saturated、throw、null、mapping failure | `AuditRecordingServiceTest`、`auditUnavailableSaturatedFailureAndExceptionNeverHideTheSourceResult`、`nullAuditResultMapsToOutletFailureAfterFactConstruction`、`mappingFailureUsesFactMappingFailureAndDoesNotCallAuditOutlet` | PASS |
| 指标和日志低基数、无 raw JSON/异常文本泄漏 | T029 observation → Micrometer/SLF4J | counter increment / 安全结构化日志 | 敏感 raw、checksum、sourceId、出口异常文本 | `logsMetricsAndAuditNeverContainRawJsonOrHighCardinalityTags` 及异常序列测试；coordinator XML | PASS |
| Spring 生产 bean 图可构造 | production Redis adapters/application service/T029 config | Spring context refresh | T080 缺席、外部连接不触发 | `RoutePolicyControlPlaneConfigurationTest.constructsTheProductionControlPlaneGraphWithoutTestFakesOrExternalCalls` | PASS |

### Dynamic acceptance evidence status table

| Acceptance evidence | Status | Evidence / reason |
|---|---|---|
| Authorized task IDs and dependency order | PASS | 仅 T029；T025/T028 前置完成，T030–T032 未实施 |
| Complete requirement-to-blocker review chain | PASS | FR-003/004/037/038、NFR-004/007/008 的 provider/consumer/port/persistence/linearization/failure/test 链已重建 |
| Ports represent all required states and recovery outcomes | PASS | publication、recovery、audit 状态矩阵完整，无契约缺口 |
| Complete failure-sequence and cross-task tests | PASS | T029 窄完整序列通过；T032 最终跨任务证据按契约后置 |
| Requirement-to-executed-report evidence mapping | PASS | 见上表具体方法与 Surefire XML |
| `mvn -B -ntp clean verify` and executed reports | PASS | 2026-09-01 17:38 +08:00：159 tests，0 failure/error/skipped；JaCoCo、Spotless、SpotBugs 通过 |
| Required per-component real-infrastructure evidence | N/A | T029 不验证 Nacos/Redis/Kafka 协议、原子性、持久化或 broker 传输语义 |
| Cross-artifact consistency | PASS | 当前状态与 sourceReference、算法、失败归属和任务边界已同步 |
| Independent acceptance review without CRITICAL/HIGH findings | PASS | 1 个 HIGH 已在 T029 内修复并重新验证，无剩余 CRITICAL/HIGH |
| Authorized-scope-only change review | PASS | 仅 T029 协调器/测试/证据和当前状态；未实施 T030–T032 |

报告：`target/surefire-reports/`、`target/site/jacoco/index.html`、`target/spotbugsXml.xml`。
T029 已满足完成规则并改为 `[x]`。

## 2026-09-01 T030 cross-task contract closure — BLOCKED

本切片只执行 T030 第一阶段契约闭合，不修改 Java/测试、T030 checkbox、T022–T029 描述/状态，
不实施 T030/T031/T032。完整契约、DoR、五条 Gate 1A 字段矩阵、失败归属、Spring Gateway 4.1.4
实证和独立验收清单位于 `contracts/t030-route-runtime-contract.md`。

修改前只读分析和本机 4.1.4 bytecode 审计确认两个 HIGH blocker：

1. schema 与 `GatewayRoutePolicy` 只验证 path 以 `/` 开头；Spring Gateway 的
   `PathRoutePredicateFactory` 使用 Spring 6.1.8 `PathPatternParser.parse`，provider 合法输出
   不是 consumer 输入集合的子集。path 若到 T030 admission 才第一次解析，T025 已完成的持久化
   commit/application CAS 会先激活不可路由 snapshot。
2. T025 snapshot 安装没有 revision notification seam。`RefreshRoutesEvent`/
   `RefreshRoutesResultEvent` 不携带 revision；`CachingRouteLocator` 可完整替换或失败保旧，但
   框架不防并发刷新乱序，T030 无法在不修改既有 application 安装路径的情况下证明
   publication/rollback/startup recovery 与最高 revision 可见性。

最小修复必须由未来用户显式授权：重开 T023（必要时连同 T022 schema/vector）建立 framework-
neutral、有界、确定性的 Spring-compatible path grammar，并重开 T025 在 persistent commit 前
调用该验证、在更高 revision application CAS 后调用新的 `application.port.out` 安装通知。
通知实现与单飞刷新协调器属于 `infrastructure.gateway`，RouteDefinition adapter 属于
`interfaces.routing`；application/domain 不依赖 Spring Gateway 类型。当前会话不得静默执行该
修复，T030 结论为 BLOCKED。

### Contract-closure status table

| Acceptance evidence | Status | Evidence / reason |
|---|---|---|
| Authorized task IDs and dependency order | PASS | 仅 T030 第一阶段契约闭合；固定顺序 T025→T028→T029→T030→T031→T032；未改 checkbox |
| Complete requirement-to-blocker review chain | PASS | FR-001/003/004/005 到 snapshot/query、Spring consumer、两处线性化、失败序列、测试层级和 blocker 已记录 |
| Ports represent all required states and recovery outcomes | BLOCKED | 缺少 snapshot installed revision notification port；需显式重开 T025 最小接线 |
| Contract composability field matrices | BLOCKED | 五条矩阵已记录，但 path provider 输出不是 Spring PathPattern consumer 输入子集 |
| Complete failure-sequence and cross-task tests | PENDING | 候选实现前先做 fresh-session independent contract acceptance；本切片禁止写测试 |
| Requirement-to-executed-report evidence mapping | PENDING | 具体拟用方法已命名；尚无实现/执行报告 |
| `mvn -B -ntp clean verify` and executed reports | PASS | 2026-09-01 23:14 +08:00：162 tests，0 failure/error/skipped；JaCoCo、Spotless、SpotBugs 通过；仅证明既有测试与治理门禁通过，不解除 HIGH blocker |
| Required per-component real-infrastructure evidence | N/A | T030 不验证 Nacos/Redis/Kafka 协议、原子性、持久化或投递，不连接外部组件 |
| Cross-artifact consistency | PASS | 修改后只读 analyze 确认 spec/clarify/plan/data-model/tasks/contract/handoff 对 BLOCKED 状态、双线性化、失败归属、包边界和顺序一致 |
| Independent acceptance review without CRITICAL/HIGH findings | BLOCKED | 两个 HIGH prerequisite blocker 尚未获授权修复 |
| Authorized-scope-only change review | PASS | 仅修改用户授权的七类 SDD/contracts 文件；无 Java、测试、POM、checklist、constitution、AGENTS 或 T022–T029 task/status 变化 |

刷新决定：只用 unscoped event；协调器单飞并合并最高 pending revision；成功 result 后才推进
route-cache visible revision，失败保留旧完整表。T025 durable commit/application CAS 与 Spring
`CachingRouteLocator` complete cache-entry swap 是两个不同线性化事实。T031 只负责 legacy path
示例，T032 在 T030/T031 后最后执行。
