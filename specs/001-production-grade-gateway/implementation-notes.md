# Implementation Notes

## 2026-08-26 — Development admission audit at baseline 825f247

Scope: audit T001–T010 and add development-admission documentation and architecture guards only. No gateway feature was implemented. Test results are recorded only after the commands actually run.

| Task | Status | Evidence | Remaining gap |
|---|---|---|---|
| T001 | Incomplete | `pom.xml` pins Java 17, Boot 3.3.0, Cloud 2023.0.2 and Alibaba 2023.0.1.0; Maven Enforcer requires `[3.8.4,4.0.0)`. | `docs/adr/ADR-001-version-baseline.md` does not exist, so the required compatibility evidence and risks are not recorded as an ADR. |
| T002 | Incomplete | `GatewayApplicationContextTest` starts the `local` profile with the dependency set on the classpath; `RealInfrastructureSmokeIT` directly probes Nacos, Redis and Kafka when explicitly enabled. | The local test disables Nacos and does not assert Gateway/Nacos/Reactive Redis/Actuator integration. The real-infra test does not prove Nacos Config loading or an `lb://` forwarding path. |
| T003 | Incomplete | `pom.xml` configures Java release 17, UTF-8, Maven Enforcer Java/Maven ranges and uses the host `mvn`. | No reproducible-build output timestamp or equivalent reproducibility evidence is configured. |
| T004 | Incomplete | Boot parent supplies unit-test execution; the `real-infra` profile configures Failsafe; JaCoCo, ArchUnit and CycloneDX are present. | No OWASP or equivalent dependency-vulnerability scan is configured. Surefire/Failsafe layering is only partially explicit. |
| T005 | Incomplete | No sufficient evidence. | Spotless/Checkstyle and SpotBugs/Error Prone/NullAway are not configured. |
| T006 | Complete | `GatewayApplication.java` and minimal `application.yml` exist; `GatewayApplicationContextTest` provides a narrow startup test. | None for the stated task. |
| T007 | Incomplete | `application-local.yml` and `application-real-infra.yml` exist and credential values are environment-driven. | Required `application-test.yml` and `application-prod.yml` do not exist. |
| T008 | Incomplete | No sufficient evidence. | `docs/architecture/architecture.md` does not exist. |
| T009 | Complete | Root `AGENTS.md` defines architecture direction, non-blocking constraints, security rules, gateway scope, testing requirements and change boundaries. | None for the stated task. |
| T010 | Incomplete | No sufficient evidence. | No `.github/workflows` or other CI pipeline exists. |

### Development-admission guards added in this audit

`ArchitectureRulesTest` enforces:

- domain may depend only on Java and domain classes, which also excludes Spring, Reactor, Gateway, Redis, Kafka, Nacos and HTTP libraries;
- application must not depend on infrastructure;
- domain must not depend on application, interfaces or infrastructure;
- production classes must not depend on RestTemplate/OpenFeign/Jedis/synchronous Redis, JDBC/JPA/MyBatis or Dubbo APIs;
- production classes must not call Reactor blocking terminals, `Future.get`/`join`, `Thread.sleep`/`join`, or blocking `Semaphore.acquire` methods.

The rule imports `com.damai.gateway` production classes with ArchUnit's test-location exclusion. Test code, including `RealInfrastructureSmokeIT`, is intentionally outside the production blocking rule.

### Validation evidence

- `mvn -B -ntp clean verify`: **PASS** on 2026-08-26. Maven Enforcer accepted Java 17 and Maven `[3.8.4,4.0.0)`; 7 tests ran (6 architecture rules and 1 local startup test), with 0 failures, 0 errors and 0 skipped. JaCoCo reporting and CycloneDX SBOM generation completed. This is not dependency-vulnerability scanning or CI evidence.
- `mvn -B -ntp verify -Preal-infra`: **FAIL** on 2026-08-26. The 7 ordinary tests passed first. `RealInfrastructureSmokeIT` then ran 3 tests: Nacos reachability and Kafka cluster metadata passed; Redis temporary-key lifecycle errored because the server required authentication and no Redis credential was supplied (`NOAUTH HELLO`). The Nacos config data ID was reachable but empty. This run does not prove Nacos Config content loading or `lb://` forwarding.

## 2026-08-26 — Phase 1 completion (T001–T010)

This section supersedes the earlier incomplete audit for the current working tree. The user explicitly limited this slice to T001–T005, T007, T008 and T010; T006 and T009 were preserved without refactoring. No T011 model, business Route, `lb://` forwarding, gateway policy, security feature or deployment asset was implemented.

| Task | Status | Current evidence |
|---|---|---|
| T001 | Complete | `docs/adr/ADR-001-version-baseline.md` records Java 17, Maven `[3.8.4,4.0.0)`, Boot 3.3.0, Cloud 2023.0.2, Alibaba 2023.0.1.0, rejection of Java 21/Boot 4 and upgrade constraints. Host evidence was Maven 3.8.4 and Java 17.0.11. The effective tree resolved Gateway Server 4.1.4, Nacos Client 2.3.2 and Spring Data Redis 3.3.0. |
| T002 | Complete (test implementation) | Existing local context and real-infra smoke tests remain. New `RealInfrastructureContextIT` asserts that `GatewayProperties`, `NacosDiscoveryProperties`, `NacosConfigProperties`, `ReactiveRedisConnectionFactory` and `HealthEndpoint` coexist in one real-infra Spring context, with an empty configured Route list. The current host has no reachable Nacos/Redis/Kafka endpoints, so this turn did not rerun the external-infrastructure profile. No `lb://` route or request forwarding was created or tested. |
| T003 | Complete | `pom.xml` retains `maven.compiler.release=17`, UTF-8 and Enforcer `[3.8.4,4.0.0)`, pins every project-declared plugin version, and applies a fixed `project.build.outputTimestamp` to JAR/repackage output. The ADR documents reproducibility boundaries. |
| T004 | Complete | Surefire 3.2.5, Failsafe 3.2.5, JaCoCo 0.8.12, ArchUnit 1.3.0 and CycloneDX 2.8.0 remain configured. CycloneDX runs only in the independent `sbom` profile; no OWASP Dependency-Check, Snyk, Trivy or other dependency-vulnerability scanner is configured in this phase. |
| T005 | Complete | Spotless 2.43.0 and SpotBugs 4.8.6.6 run in `verify`. Spotless checks existing LF files without rewriting them; SpotBugs reported zero bugs/errors. Error Prone and NullAway were not introduced. |
| T006 | Complete (unchanged) | Existing `GatewayApplication` and minimal `application.yml`; not refactored in this slice. |
| T007 | Complete | Added minimal `application-test.yml` with external Nacos disabled and `application-prod.yml` with Discovery Locator disabled and no routes/endpoints/credentials. `application-real-infra.yml` supports environment overrides and contains repository-owner-authorized local-VM development defaults. |
| T008 | Complete | `docs/architecture/architecture.md` records package boundaries, dependency direction, control/data planes, trust boundaries, planned filter order, reactive constraints and deferred deployment scope. Planned behavior is explicitly distinguished from implemented behavior. |
| T009 | Complete (unchanged) | Existing project `AGENTS.md`; not refactored in this slice. |
| T010 | Complete | `.github/workflows/verify.yml` uses Java 17 and runs only `mvn -B -ntp clean verify`. It does not run real-infra, Docker, image or Kubernetes jobs. |

### Phase 1 validation

- `mvn -B -ntp clean verify`: **PASS** on 2026-08-26 after the profile correction. Java compilation used `release 17`; 7 ordinary tests passed (6 ArchUnit and 1 local context), with 0 failures/errors/skips. Surefire, JaCoCo, Spotless and SpotBugs completed successfully; SpotBugs reported 0 bugs/errors. No SBOM file was generated by ordinary `clean verify`.
- `mvn -B -ntp verify -Preal-infra`: **NOT RUN** on the final configuration because `NACOS_SERVER_ADDR`, Redis and Kafka environment values were unset and default localhost TCP probes for 8848/6379/9092 were unavailable. The command remains the required follow-up when those real components are accessible; the test source is present and Failsafe is profile-scoped.
- `mvn -B -ntp verify -Psbom`: **PASS** on 2026-08-26; CycloneDX created and validated a 175-component JSON BOM under `target/classes/META-INF/sbom/application.cdx.json`. This profile is independent of ordinary `clean verify`.
- Dependency vulnerability scanning: **NOT EXECUTED** by decision. OWASP Dependency-Check, Snyk, Trivy and equivalent tools are deferred to the production admission phase and are not present in the current POM or GitHub Actions workflow.

## 2026-08-26 — Workstation real-infrastructure configuration

- The repository owner explicitly requires the local-VM Nacos, Redis and Kafka addresses and development credentials to remain in tracked `application-real-infra.yml`; the temporary external `config/application.yml` approach was removed.
- The tracked `application.yml` now defaults to `local`; `real-infra` is explicit-only so ordinary startup and verification cannot accidentally connect to the repository owner's development VM components.
- Both real-infrastructure test contexts disable Nacos service registration so verification does not publish a random-port gateway instance into the shared registry.
- `mvn -B -ntp clean verify`: **PASS** after the final edits on 2026-08-26; 7 tests passed, and the ordinary context test explicitly used `local`. The repository default was subsequently corrected to `local` by the Phase 3 admission remediation.
- `mvn -B -ntp verify -Preal-infra`: **PASS** after the final edits on 2026-08-26; 4 integration tests passed. Nacos reachability/config listening, Redis temporary-key lifecycle and Kafka cluster metadata succeeded, and neither Spring test context registered a random-port gateway instance. Nacos `damai-gateway.yaml` remains empty, so connectivity is not evidence for policy loading or `lb://` forwarding.

## 2026-08-26 — T011–T016 domain model implementation

### Scope

本次只实现 T011、T012、T013、T014、T015、T016。T017、T018 及后续任务没有实现；T021 仍保持未勾选，因为它还需要覆盖 T017/T018。

### Key type choices

- 领域 HTTP 方法使用 `domain.routing.HttpMethod`，不引入 Spring `HttpMethod`；Content-Type 使用不可变 `Set<String>`，不引入 Spring `MediaType`。
- 版本化路由配置使用 `RoutePolicyBundle`，通过不可变列表/映射保存策略引用，并在构造时检查 routeId 唯一性、策略引用完整性、URI scheme 和 Discovery Locator 安全默认。
- `ProtocolPolicy`、`ResiliencePolicy`、`TrafficPolicy`、`CanaryPolicy` 使用专用枚举和值对象表达范围与一致性约束；重试模型拒绝未显式允许且未要求幂等键的非幂等方法。
- 渠道密钥只以 `SecretReference` 保存；`ChannelCredentialSet`、签名元数据、身份和流量标识的 `toString` 均不输出凭证/Token/签名/IP 等敏感值。审计和访问属性按敏感键脱敏，并以不可变映射保存。
- Java record 的集合访问器显式再次防御复制，以满足 SpotBugs `EI_EXPOSE_REP` 门禁；所有构造器同时做非空、范围、时间窗和协议冲突校验。

### Ambiguity handling

- `data-model.md` 未指定 HTTP/Content-Type/算法的 Java 具体类型，因此选择领域枚举、`String` 和 `Set<String>`，避免泄漏 Web/HTTP 框架类型。
- `ResiliencePolicy` 放在 `domain.routing`，作为路由策略引用的运行治理模型；灰度发布模型放在 `domain.release`。
- `GatewayDefaults`、`ProtocolPolicy` 和 `LegacyCompatibility` 提供安全的无参默认构造：Discovery Locator、缓存、流式响应转换和旧兼容开关默认关闭。

### Test evidence

- `DomainModelsTest`：6 个单元测试覆盖不可变集合、相等性（record 值语义）、边界范围、策略引用/协议一致性、凭证有效时间窗、非幂等重试、百分比范围和敏感信息脱敏。
- `ArchitectureRulesTest`：6 个架构测试通过，确认 domain 只依赖 Java/domain 且不依赖 HTTP、Spring、Reactor、Gateway、Redis、Kafka、Nacos 或 WebClient 类型。
- `mvn -B -ntp clean verify`：通过；13 个测试无失败/错误，Java 17 `--release` 编译、Spotless、SpotBugs（0 bugs）均通过。

## 2026-08-27 — T017–T018 application ports and inbound use-case contracts

### Scope

本次只实现 T017、T018。未实施 T019、T020、T021 或 T022 之后的任务，也未创建任何 Nacos、Redis、Kafka、WebFlux Filter 或其他 infrastructure adapter。

### T017 port decisions

- `RoutePolicySource`、`RuntimeSnapshotStore`、`ChannelCredentialProvider`、`LegacySessionRepository`、`ReplayNonceStore`、`RateLimitEngine`、`AuditEventPublisher`、`SecretProvider` 全部属于 `application.port.out`，因为它们由应用服务调用并隔离外部系统。
- 异步边界统一采用 JDK `CompletionStage`；不存在 Spring、Reactor、WebFlux、Gateway、Redis、Kafka、Nacos、WebClient 或 infrastructure 类型。
- 查询结果使用 `Optional` 表达“没有可用值”，策略和决策沿用 T011–T016 的不可变领域类型。`SecretMaterial` 只在端口边界以复制字节值对象传递，构造、读取和文本表示均避免泄露内容。

### T018 inbound use-case boundaries

- 路由部分由 validate-only 的 `RoutePolicyValidationUseCase` 与外部 raw 命令边界 `RoutePolicyPublicationUseCase` 分离校验和发布；公开命令不得携带内部可信文档或领域 bundle。
- 访问、流量、灰度、审计分别使用 `AccessEvaluationUseCase`、`TrafficEvaluationUseCase`、`CanarySelectionUseCase`、`AuditRecordingUseCase`；入站用例接口全部位于 `application.port.in` 对应业务能力包。
- command/query/result/枚举/用例值对象按业务能力位于 `application.port.in.routing`、`access`、`traffic`、`release`、`audit`；具体校验服务及确定性 schema/JCS 辅助实现位于 `application.service.routing`。
- T017 当前的 9 个出站端口位于 `application.port.out`，入站 Command、Query、Result 未混入出站端口。
- 输入输出 record 在构造时拒绝空引用、空文本、无效幂等标识和 `valid`/违规列表不一致的结果；集合使用不可变副本，幂等标识和敏感材料的文本输出脱敏。

### Test evidence

- `ApplicationContractsTest`：覆盖敏感字节防御复制与脱敏、校验结果一致性、幂等标识边界、查询/命令非空约束、审计命令，以及入站用例接口的能力包归属和方法签名。
- `mvn -B -ntp clean verify`：通过；17 个测试无失败/错误，Java 17 `--release` 编译、Spotless、SpotBugs（0 bugs）均通过。

## 2026-08-27 — T018 inbound package-boundary correction

本次只收口 T018 的应用层包边界，保留既有 T017/T018 工作；未实施 T019、T020、T021 或 T022。

- 入站契约已从 `application.service` 移至 `application.port.in.routing`、`access`、`traffic`、`release`、`audit`；原有方法签名和契约校验行为保持不变。
- 路由入站接口最终收口为 `RoutePolicyValidationUseCase` 与 `RoutePolicyPublicationUseCase`；其余为 `AccessEvaluationUseCase`、`TrafficEvaluationUseCase`、`CanarySelectionUseCase`、`AuditRecordingUseCase`，不使用 `*Service` 命名公开实现。
- `application.service.routing` 保存 T022–T024 的实际校验实现和 package-private 可信内部类型；T017 的出站端口继续位于 `application.port.out`。
- `ApplicationContractsTest` 增加能力包归属和方法签名断言；当前共 5 个应用契约测试。
- `mvn -B -ntp clean verify`：通过；18 个测试无失败/错误，Java 17 `--release` 编译、Spotless、SpotBugs（0 bugs）均通过。

## 2026-08-27 — T019–T020 architecture and static safety rules

### Scope

本次只实现 T019、T020。T021、T022 及后续任务均未实施；未创建 application.service 占位实现，也未修改生产运行代码或依赖版本。

### T019 architecture evidence

- `ArchitectureRulesTest` 保留并继续执行 domain 仅依赖 Java/domain、domain 不依赖 HTTP API、application 不依赖 infrastructure、domain 不依赖 application/interfaces/infrastructure 的既有断言。
- 新增 application 对 WebFlux、Gateway、Redis、Kafka、Nacos、WebClient/Reactor、interfaces 和 infrastructure 的禁止依赖规则。
- 新增 interfaces 禁止依赖 `application.port.out` 的规则；`application.port.in` 不在禁止集合中，因此入站适配器仍可依赖入站端口。
- 新增 `application.service` 允许依赖 Java、domain、`application.port.in` 和 `application.port.out` 的规则，并使用 `allowEmptyShould(true)`，保持预留包可为空。
- 新增 infrastructure 禁止依赖 `application.service` 和 interfaces 的规则；未禁止其依赖或实现 `application.port.out`。

### T020 static safety evidence

- 生产依赖禁用规则覆盖 RestTemplate/OpenFeign、Jedis、同步 RedisTemplate/StringRedisTemplate、JDBC/JPA/MyBatis/Dubbo，以及 Java/厂商兼容包。
- 方法调用规则覆盖 Reactor `block`/`blockOptional`、`Future.get`/`join`（包括 `toFuture().get` 的 Future 终端调用）、`Thread.sleep`/`join` 和阻塞式 `Semaphore.acquire`/`acquireUninterruptibly`。
- 新增 `ThreadLocal` 与 `InheritableThreadLocal` 生产依赖禁止规则；ArchUnit importer 排除测试类，避免测试夹具绕过或污染生产规则。
- 既有架构和阻塞断言均未删除、降低或绕过。

### Validation evidence

- `mvn -B -ntp clean verify`: **PASS** on 2026-08-27; 23 个测试无失败/错误/跳过，其中 `ArchitectureRulesTest` 运行 11 个规则测试；Java 17 `--release` 编译、Spotless 检查和 SpotBugs（0 bugs）均通过。
- T021 保持未勾选；T022 及之后任务保持未勾选。本次未运行 `$speckit-converge`，未 commit、未 push。

## 2026-08-27 — T021 unit and contract tests for T011–T018

### Scope

本次只收口 T021，未实施 T022，也未创建 schema 校验器、语义校验器、路由适配器、infrastructure adapter 或 application service 空壳实现；未 commit、未 push。

### Test coverage

- `DomainModelsTest` 补齐领域模型测试：策略包及领域集合的防御复制/不可变访问器、routeId 唯一性、security/traffic/resilience/canary 引用完整性、`lb`/`https` URI 白名单、streaming/WebSocket 与缓存/响应加密冲突、非幂等重试必须同时显式允许并要求幂等键、凭证有效时间窗、流量维度唯一性、灰度比例与禁用状态一致性、访问决策状态码及流量决定提示的一致性、审计/身份/签名/引用的敏感信息脱敏。
- `ApplicationContractsTest` 补齐入站契约测试：command/query/result 必填边界、`IdempotencyKey` 8～128 字符边界与脱敏、`ValidationResult.valid` 与违规集合一致性及集合不可变性、全部 `ActivationOutcome` 边界、Access/Traffic/Canary/Audit 用例契约。用例接口通过编译期 lambda 赋值和调用验证，没有使用反射替代正常契约测试。
- `OutboundPortsTest` 使用 ArchUnit 检查 `application.port.out` 的签名依赖只允许 JDK、出站端口和领域类型，因此不会泄漏 Spring、Reactor、Redis、Kafka、Nacos、WebClient 或 infrastructure 类型。`SecretMaterial` 测试只验证输入/输出字节的防御复制和固定脱敏文本。

### SecretMaterial API decision

仓库搜索未发现生产代码需要对敏感字节材料执行内容相等或哈希运算；原有 `equals/hashCode` 的唯一说明是便于契约测试。为避免把秘密材料扩展成可参与值比较/集合键的生产 API，本次移除这两个覆盖，仅保留复制读取和脱敏文本表示，测试不依赖内容值相等。

### Validation evidence

- `mvn -B -ntp clean verify`: **PASS** on 2026-08-27；普通测试共 27 个，无失败、错误或跳过；Java 17 `--release` 编译、Spotless 检查和 SpotBugs（0 bugs）均通过。
- T021 已在 `tasks.md` 标记完成；T022 及之后任务仍未勾选，未运行 `$speckit-converge`。

## 2026-08-28 — Phase 2 remediation: T011, T012, T017, T018, T021

本次按用户指令重新打开且仅处理 T011、T012、T017、T018、T021；T022 及后续任务没有实现，没有 commit、push 或运行 `$speckit-converge`。

### Remediation decisions

- 删除 `SecurityPolicy` 无参构造；认证模式必须从外部 JSON 的 `authenticationMode` 显式进入领域模型。
- `AuthenticatedPrincipal` 的 `toString()` 不再输出 subject/userId/channelId/tenantId/roles/scopes，`AccessDecision` 不再输出 decisionCode、principal 或审计属性键，只保留非敏感诊断计数和状态。
- `route-policy.schema.json`、`RoutePolicyBundle` 和 `LegacyCompatibility` 对齐字段；`LegacyCompatibility` 仅有 `legacyErrorEnvelope`、`legacyIdentityHeaders`、`forceHttp200Errors`。加密唯一来自 `SecurityPolicy.requestEncryptionMode` 和 `responseEncryptionMode`，删除 `legacyEncryption` 来源。
- `ProtocolPolicy.responseCacheEnabled` 与 JSON 同名；schema 的嵌套结构、`defaults`、韧性/流量/灰度字段与领域模型保持一致。JSON 的 `*Millis` 在适配器边界转换为领域 `Duration`。
- `RoutePolicyCandidate` 在应用入站边界承载有界原始 JSON；`ValidationResult` 允许版本/checksum 尚不可读，并按 path/code/message 稳定排序而不丢弃违规项。T022 仍负责后续实际 schema validator。
- `RoutePolicySource` 同步改为只返回原始 JSON 文本，由应用入站边界包装为 `RoutePolicyCandidate`；公开校验用例只返回安全结果，未来发布服务复用完整校验后在 `application.service.routing` 内部签发可信文档。`RuntimeSnapshotStore` 保存精确原始 JSON，正常发布原子提交有限历史/LKG/最高水位，回滚不降低水位，因此配置来源和进程内调用方都不能绕过校验直接进入运行时。
- `SecretMaterial` 实现 `AutoCloseable`，`destroy()`/`close()` 幂等清零，销毁后 `copy()` 拒绝读取；测试覆盖防御复制、生命周期和重复销毁。
- specs 全部明确 checksum canonicalization、SemVer 2.0.0 precedence、正常发布的历史最高版本门槛和显式 last-known-good 回滚语义。

### Validation evidence

- `mvn -B -ntp test`: **PASS**；29 个普通测试无失败、错误或跳过。
- `mvn -B -ntp clean verify`: **PASS**；29 个普通测试无失败、错误或跳过，Java 17 release 编译、Spotless 和 SpotBugs 均通过；T022 及之后任务保持未勾选。

## 2026-08-28 — Phase 2 admission remediation

本次继续修正 T014、T016、T017、T018、T021 的 Phase 2 契约，不实施 T022+：

- 删除未获隐私评审的匿名流量指纹，成功/降级放行决定禁止携带 `retryAfter`。
- 审计和访问属性由键名猜测脱敏改为各自显式安全键 allowlist。
- 外部 PUBLISH 使用有界 raw JSON；未来发布服务内部复用完整校验并签发可信文档后才允许激活。激活拒绝结果允许 version/checksum 不可读，成功、回滚和幂等未变化必须返回完整元数据。
- 快照端口保存精确原始 JSON，正常发布原子提交有限历史/LKG/最高水位，回滚不降低水位；新增带有限租约、TTL 和条目上限的激活幂等端口。
- JaCoCo 从仅生成报告改为在普通 `verify` 强制生产代码行覆盖率不低于 85%；安全关键分支 95% 保留为相关安全 slice 和最终发布门禁。
- specs 与管理 API 契约同步 raw 激活、SemVer build metadata 等价 precedence、异步 operation status、Problem Details violation path 和 Draft 2020-12 format assertion 要求。

最终验证证据在本次整改完成后补充；T022 及之后任务保持未勾选。

## 2026-08-28 — Phase 2 contract remediation: T016, T017, T018, T021 reopened

本次只重新打开并收口用户指定的 T016、T017、T018、T021；T022 及后续任务没有实施，
没有创建任何基础设施 adapter、提交、push 或运行 `$speckit-converge`。

- 新增 package-private `ValidatedRoutePolicyDocument`，由 `application.service.routing` 内部校验边界签发并绑定有界原始 JSON、不可变
  `RoutePolicyBundle`、独立已验证 version/checksum；`ActivateRoutePolicyCommand` 的
  PUBLISH 只能接收该类型，普通 bundle 不能直接进入激活。
- `RoutePolicyValidationUseCase` 最终收口为 validate-only 契约；公开 `ValidationResult`
  只暴露安全摘要和排序后的违规项。可信文档由未来发布服务在同一 service 包内部签发。`RuntimeSnapshotStore` 继续
  只读写原始文档，不允许从 bundle 反向序列化，回滚必须重新校验并重新签发。
- `PolicyActivationIdempotencyStore` 使用纯 Java 异步端口和有限策略表达并发单 owner、
  同载荷重放、异载荷冲突、完成 TTL、租约、容量、重启恢复和无副作用失败释放；新增
  契约测试覆盖并发和幂等键冲突。审计 safeAttributes 保持显式白名单并拒绝未知键。
- `mvn -B -ntp test`：40 个普通测试通过；最终 `clean verify` 在本次改动完成后执行。

## 2026-08-28 — Phase 3 admission gate remediation

本次仅重新打开 T007、T011、T015、T016、T017、T018、T021，不实施 T022+，
不创建 adapter，不 commit、不 push：

- `ValidatedRoutePolicyDocument.issueFromValidator` 收窄为 package-private，并以反射契约
  测试防止其重新暴露为 public/protected。
- 激活 claim 增加不可伪造语义的 `ActivationClaimToken`；每次 claim/reclaim 使用新 token，
  complete/release 原子校验 token，契约测试证明旧 owner 在租约过期后不能修改新 owner。
- 新增 `DomainLimits` 并把路由/策略数量、路径、body、timeout、retry、circuit、token/quota、
  bulkhead、灰度白名单和 metadata 的硬上限同步到领域模型与 route-policy schema；URI
  schema 增加 format，领域拒绝 user-info/query/fragment。
- `GatewayAuditEvent` 的 subject/IP 改为 `PseudonymousIdentifier`，只接受带 keyVersion 的
  HMAC-SHA-256 摘要，所有诊断文本继续脱敏。
- `application.yml` 默认 profile 从 real-infra 改为 local；新增契约测试保证 real-infra
  只能显式激活。specs 同步补齐 FR-037 审计 task 覆盖及异步 operation 的 lease、TTL、
  capacity、restart、reconciliation 和 expiry 语义。

### Final validation evidence

- `mvn -B -ntp test`: **PASS**，44 个测试，0 failure/error/skipped。
- `mvn -B -ntp clean verify`: **PASS** on 2026-08-28，Java 17/Maven Enforcer、44 个测试、
  JaCoCo、Spotless 和 SpotBugs 全部通过；SpotBugs 0 bug/error。
- JaCoCo production aggregate: line **767/864 (88.77%)**，超过 85% 门禁；branch
  **395/544 (72.61%)**，安全功能的 95% 分支门禁仍按后续相应 slice 增量执行。
- `git diff --check` 无 whitespace error（仅 Windows checkout 的 LF→CRLF 提示）；
  `route-policy.schema.json` 可成功解析。工作树原有未提交/未跟踪改动均保留。

## 2026-08-29 — T007/T021 workstation real-infrastructure default reopened

本次按仓库所有者明确决定重新打开且仅处理 T007、T021，不实施 T022 或后续任务，
不运行 `$speckit-converge`，不 commit、不 push：

- `application.yml` 默认 profile 固定为 `real-infra`，使无显式 profile 的工作站启动直接
  使用仓库所有者授权的本地虚拟机 Nacos、Redis、Kafka 开发配置。
- `application-local.yml`、`application-test.yml`、`application-prod.yml` 继续使用各自
  `on-profile` 边界；生产 profile 不继承 `application-real-infra.yml` 的开发地址或凭据。
- 普通 Maven 验证仍必须与外部组件无关。`GatewayApplicationContextTest` 继续显式使用
  `local`，`ProfileSafetyContractTest` 同时固定 real-infra 默认值、四个 profile 的激活名
  和普通上下文测试的 local 隔离约束。
- `spec.md`、`clarify.md`、`plan.md`、`tasks.md`、`implementation-handoff.md`、
  `quickstart.md`、`analyze.md` 与项目 `AGENTS.md` 已同步新的环境决定；历史记录未改写。

### Validation evidence

- `mvn -B -ntp clean verify`: **PASS** on 2026-08-29；44 个测试，0 failure/error/skipped。
- JaCoCo production aggregate: line **767/864 (88.77%)**，通过 85% 行覆盖率门禁；branch
  **395/544 (72.61%)**。本次未修改安全业务分支，95% 安全分支门禁仍由后续相应 slice
  增量执行。
- Spotless 2.43.0：129 个文件已 clean，0 个文件需要修改。
- SpotBugs 4.8.6.6：0 bug、0 error、0 warning。
- 未运行 `mvn -B -ntp verify -Preal-infra`，因此本次不新增真实组件连通性声明。
- T007、T021 保持完成；T022 及后续任务保持未勾选。原有暂存日志文件未修改。
## 2026-08-29 — T022–T024 route-policy validation slice

本次严格按 T022 → T023 → T024 实施并停止，未进入 T025 或任何激活、版本水位、
幂等、Nacos、持久化、RouteDefinition 工作：

- T022：将唯一 `route-policy.schema.json` contract 纳入 runtime resources；使用
  networknt Draft 2020-12 validator，关闭 fail-fast 和 schema default 注入，并由
  `Draft202012SchemaValidator` 显式执行 date-time/URI format assertion。schema-only
  测试证明 map key 语义错误不会在该阶段构造 domain。
- T023：`RoutePolicyValidationService` 对有界 raw JSON 拒绝重复键，汇总 schema 与
  可安全判定的 JsonNode 语义违规；覆盖毫秒到 `Duration` 映射、routeId/引用、policy
  key、URI、跨路由 path+method 冲突、Discovery Locator、CONNECT/TRACE、streaming /
  crypto / cache 与重试/限流组合。只有零违规时才构造 `RoutePolicyBundle` 并通过包内
  签发入口创建 `ValidatedRoutePolicyDocument`；所有违规由 `ValidationResult` 按
  path/code/message 排序。
- T024：`JcsCanonicalizer` 使用 RFC 8785/ECMAScript NumberToJSON 实现，排除且只排除
  顶层 checksum，保持数组顺序，不注入 default，以 UTF-8 计算小写 SHA-256，并严格/
  常量时间比较声明摘要。测试覆盖 RFC canonical 金样、binary64 最小正数、固定摘要、
  嵌套 checksum、数组重排、大小写与内容篡改。
- 最终 `mvn -B -ntp clean verify`：**PASS**；57 tests 无失败、错误或跳过，JaCoCo
  覆盖率门禁、Spotless 和 SpotBugs 全部通过。首次门禁仅发现 6 个既有/新增 Java 文件
  的换行或末尾空行差异，使用仓库 Spotless 做纯机械格式化后从 clean 重新验证通过。
- 固定 Java/Spring/Maven 基线未修改；未 commit、未 push，未运行 real-infra 验证或
  `$speckit-converge`。现有暂存区未执行 add/reset/restore，日志文件未修改。

## 2026-08-29 — T022–T024 application boundary correction

本次按用户确认的改进方案修正 T022–T024 的应用层归属，不实施 T025：

- `RoutePolicyValidationUseCase` 收口为 validate-only 公开端口，只返回不含 raw JSON、
  domain bundle 或可信产物的 `ValidationResult`。
- 新的 `RoutePolicyPublicationUseCase` 仅定义后续发布契约：PUBLISH 接收
  `PublishRoutePolicyCommand(RoutePolicyCandidate, IdempotencyKey)`，ROLLBACK 接收
  `RollbackRoutePolicyCommand(version, checksum, IdempotencyKey)`；没有新增激活实现。
- `RoutePolicyValidationService`、`Draft202012SchemaValidator`、`JcsCanonicalizer` 移至
  `application.service.routing`。schema/JCS 辅助类、`ValidatedRoutePolicyDocument`、
  `ActivateRoutePolicyCommand`、激活模式和内部校验异常均不公开；可信文档的构造器与
  签发入口保持 package-private。
- ArchUnit 只为 application service 精确放行 Jackson、networknt schema 与 JCS；原有
  WebFlux/Gateway/Redis/Kafka/Nacos/infrastructure 禁止依赖不变，并新增 port 包不得放置
  `*Service`、`*Validator`、`*Canonicalizer` 实现的规则。
- T022–T024 测试迁移到与实现一致的 `application.service.routing` 测试包；继续覆盖
  schema-only 不构造领域、完整语义违规稳定排序、canonical 金样和 checksum 篡改，另
  固化可信类/构造器/签发入口不可公开及发布/回滚命令载荷边界。

### Validation evidence

- 窄测试：36 tests，0 failure/error/skipped。
- `mvn -B -ntp clean verify`: **PASS** on 2026-08-29；58 tests，0 failure/error/skipped。
- JaCoCo 85% 生产行覆盖率门禁通过；Spotless 检查 139 个文件全部 clean；SpotBugs
  0 bug、0 error、0 warning。
- 固定 Java/Spring/Maven 基线未修改；T025 仍未勾选且未实现。未 commit、未 push，
  未执行任何 Git 暂存区变更命令，原有暂存日志文件未修改。

## 2026-08-29 — T023 strict JSON and malformed-shape robustness remediation

本次仅重新打开并完成 T023；T022、T024 保持已完成，未执行 T025 或其他相邻任务，未修改
JCS 算法、激活/水位/幂等、Nacos、持久化或 RouteDefinition。

- `RoutePolicyValidationService` 现在通过显式 parser token 消费拒绝合法根文档后的第二个
  JSON 值，并将 ObjectMapper 测试注入构造器收窄为包内可见；所有宽松 parser flags 均在
  边界固定关闭，同时开启重复键检测。
- 语义收集对根值、`routes`/策略容器、路由数组元素、methods/protocol/retry/policy 元素的
  错误类型增加类型护栏；即使 schema-invalid 输入进入语义阶段，也只返回安全、稳定排序的
  `PolicyViolation`，不抛出 NPE/实现异常，不回显 raw JSON。
- T023 窄测试新增 trailing token、重复键与宽松 JSON 语法、`routes` 为 object、错误容器/元素
  类型、稳定排序和脱敏断言；定向测试 `RoutePolicyValidationServiceTest`：8 tests，0 failure/error。

### Validation evidence

- 最终执行 `mvn -B -ntp clean verify`：通过；T022–T024 相关测试与全量质量门禁通过。
- 未 commit、未 push、未运行 `$speckit-converge`；T025 及后续任务保持未勾选。

## 2026-08-30 — T026 Nacos raw route-policy source

本次仅实施 T026，未进入 T027、T028、T029 或其他任务：

- 新增 `infrastructure.nacos.NacosRoutePolicySource`，通过 Spring Cloud Alibaba 当前基线的
  `ConfigService.getConfigAndSignListener` 在 Spring 生命周期启动阶段读取并监听 Nacos；
  `application-real-infra.yml` 增加对应 `spring.config.import` 和同一 dataId/group 配置，未使用
  `bootstrap.yml`。
- source 只缓存并返回有界 raw JSON，复用 `RoutePolicyCandidate.MAX_UTF8_BYTES`，以字符扫描执行
  UTF-8 上限检查，保留非空原文的字节/字段顺序；空配置清空来源，超限或非法 Unicode 更新保留
  上一个有界值。重复键、字段乱序、回调乱序和非法 JSON 不在 source 层解析或排序。
- `NacosRoutePolicySourceTest` 使用本地 mock `ConfigService` 覆盖合法、空、超限、重复、乱序、
  非法 raw、初始读取失败和 listener 释放；非法 raw 仅通过 `RoutePolicyCandidate` 进入既有
  `RoutePolicyValidationService` 并得到 `MALFORMED_JSON`，证明 source 未绕过完整校验管线。

### Validation evidence

- T026 定向测试：9 tests，0 failure/error/skipped；未连接工作站真实 Nacos。
- `mvn -B -ntp clean verify`：**PASS**；89 tests，0 failure/error/skipped；JaCoCo 行覆盖率门禁、
  Spotless 和 SpotBugs 全部通过。
- T027、T028、T029 及其他任务保持未勾选；未 commit、未 push、未运行 `$speckit-converge`。

## 2026-08-30 — T025/T026 failure-sequence remediation

本次只重新打开并修复已完成的 T025、T026，不实施 T027、T028、T029：

- T025 在调用快照原子提交前标记“可能已产生持久化副作用”；提交 CompletionStage 异常时先按
  `ActivationCommitReference` 查询 receipt。receipt 存在则恢复同一 outcome/revision/document/
  `committedAt` 并补全当前 owner，查询失败或无 receipt 时保留 claim 并返回原异常，绝不把
  歧义提交误判为可安全 release。stateful fake 新增“提交和 receipt 已落库但客户端响应失败”
  序列，证明只提交一次、release 为零且重放结果一致。
- T026 首次 `getConfigAndSignListener` 失败后恢复 `running=false`/未注册状态，后续 `start()`
  可以重新注册并加载候选。新增框架无关 `RoutePolicySourceEvent`/status：source 先保存有界 raw，
  再发布 AVAILABLE；空、超限/非法 Unicode及来源不可用分别发布 EMPTY、REJECTED、UNAVAILABLE。
  事件只携带 `RoutePolicyCandidate` 或安全状态，不包含 domain、发布结果或 runtime snapshot，且
  infrastructure 仍不调用 `RoutePolicyPublicationUseCase`。该接缝只为 T029 后续入站 adapter
  提供输入，本次没有实现事件消费、发布编排、指标、日志或审计。
- 更新 Phase 3 状态摘要和实现证据，T027–T032 保持未完成；固定 Java/Spring/Maven 基线未修改。
- 应用契约、T025、T026、ArchUnit 与 local Spring context 定向测试均通过；最终
  `mvn -B -ntp clean verify`：**PASS**，94 tests、0 failure/error/skipped，JaCoCo 行覆盖率门禁、
  Spotless（158 files clean）和 SpotBugs（0 bug/error）全部通过。未运行 real-infra profile，
  未连接真实 Nacos/Redis，未 commit、未 push。

## 2026-08-31 — T027 classpath/local static disaster-recovery source

本次仅实施 T027，未进入 T028、T029 或其他相邻任务：

- 新增 `infrastructure.local.LocalRoutePolicySource` 和独立的
  `route-policy/static-disaster-recovery.json`。source 使用专属的
  `damai.gateway.route-policy.local.*` 配置，只接受 `classpath:`/`file:` 只读位置；该文件/目录
  与 T028 未来管理的持久化 LKG 镜像及其配置职责分离。
- 资源读取只发生在生命周期启动或显式重载阶段；分块读取最多保留
  `RoutePolicyCandidate.MAX_UTF8_BYTES` 字节，malformed UTF-8 使用报告模式拒绝，超限/编码
  错误保留旧 raw，I/O 失败发布不可用状态。`loadLatest()` 只读内存中的有界 raw 文本，不做
  JSON 解析、domain 构造、发布用例调用、runtime snapshot 更新、持久化或幂等操作。
- 复用 `RoutePolicySourceEvent`：AVAILABLE 携带 `RoutePolicyCandidate`，EMPTY/REJECTED/
  UNAVAILABLE 不携带候选；保存 latest 后再发布事件，事件消费者异常不会撤销 source 值或
  打断生命周期。source 切换和重复重载保持稳定 sourceId，序号严格递增且在 Long.MAX_VALUE
  处拒绝回绕。
- `LocalRoutePolicySourceTest` 覆盖合法 classpath raw、空文件、超限更新、malformed UTF-8、
  source 切换、重复事件、事件消费者失败、缺失资源、非法 JSON 交由共同 raw 校验管线和路径/职责
  隔离；未连接 Nacos、Redis 或 Kafka。

### Validation evidence

- T027 定向测试：10 tests，0 failure/error/skipped。
- `ArchitectureRulesTest` + T027 定向测试：24 tests，0 failure/error/skipped。
- 最终 `mvn -B -ntp clean verify`：**PASS**；104 tests，0 failure/error/skipped；JaCoCo 行覆盖率
  门禁、Spotless 和 SpotBugs 全部通过。
- 未实施 T028/T029 或其他相邻任务；未 commit、未 push、未运行 `$speckit-converge`。

## 2026-08-31 — T028 Redis runtime persistence adapters

本次严格只实施 T028，未进入 T029 或其他相邻任务：

- 新增 `infrastructure.redis.RedisRuntimeSnapshotStore`：PUBLISH/ROLLBACK 使用单次 Redis Lua
  脚本作为唯一线性化点，state、有限 history、active/LKG 指针、最高版本水位和 commit
  receipt 在同一脚本中更新；PUBLISH/ROLLBACK 共用严格递增 revision，幂等命中复用既有
  revision/`committedAt`，ROLLBACK 不修改最高水位。Redis receipt 以独立 reference field
  保存原 outcome、revision、最终文档和持久化 epoch millis，后续 active 推进后仍可按
  reference 精确恢复。
- 新增 `infrastructure.redis.RedisPolicyActivationIdempotencyStore`：claim/reclaim、complete、
  release 均由 Lua 原子执行；幂等键只以 SHA-256 field 保存，lease/完成 TTL/最大条目数均有
  硬上限，Redis 生成新的 fencing token，旧 token 的 complete/release 被拒绝。容量耗尽只
  拒绝，不驱逐有效记录；receipt 与完成记录使用不短于完成 TTL 的有界保留策略。
- 新增 `IntegrityCheckedLkgMirror`：使用与 T027 静态 source 不同的
  `data/damai-gateway/runtime-lkg.json` 默认路径，异步分块读写、完整性 envelope、摘要验证
  与临时文件替换；仅在 Redis 连接类读取失败时作为启动灾备，不参与 revision 或生效顺序。
  `JsonIntegrityVerifier` 只做存储损坏/重复键/尾随 token/checksum 检查，不重复 T025 校验或
  发布编排。
- 增加显式启用的 Spring 配置，仅 `real-infra` 注册真实 adapter；`local`/`test` 保持外部
  基础设施隔离。`RedisAdapterTest` 覆盖 codec、receipt、空/损坏 state、脚本结果、容量、
  LKG 和 token 状态；`RedisRuntimeStoreIT` 使用 Redis Testcontainers 覆盖并发共享 revision、
  rollback 水位、receipt replay、容量拒绝和旧 fencing token。当前工作站未安装 Docker，因此
  Testcontainers IT 仅完成编译，未宣称真实容器运行通过。

### Validation evidence

- T028 定向 `RedisAdapterTest`：11 tests，0 failure/error/skipped；全量普通测试：115 tests，
  0 failure/error/skipped。
- `mvn -B -ntp verify`：通过 Java 17/Maven Enforcer、JaCoCo 85% 行覆盖率、Spotless 和
  SpotBugs 0 bugs；Testcontainers IT 未纳入普通 verify，且因本机无 Docker 未执行。
- 本地 `docker` 命令不可用；未运行 `verify -Preal-infra`，因此不新增真实 Redis 连通性声明。
- T029 及后续任务保持未完成；未 commit、未 push、未运行 `$speckit-converge`。

## 2026-09-01 — T029 independent acceptance

本次只独立验收 T029，忽略既有复选框与前一实现者结论；未实施 T030–T032，未 commit、未 push。
从 FR-003/004/037/038、NFR-004/007/008 重建 provider/consumer/port/persistence/
linearization/failure-sequence/test-level 链后，确认 source-event V1、恢复入站边界、控制面审计、
低基数观测和 Spring 生产 bean 图均有可执行证据。

独立审查修复 1 个 HIGH：`publish` 误返 `ROLLED_BACK` 时不得把回滚 revision 伪装为来源发布失败
元数据；现按 `PUBLICATION_FAILED` 记录无提交元数据的依赖失败事实，并补入完整终态矩阵测试。
定向测试 49 个通过；最终 `mvn -B -ntp clean verify` 通过，159 tests、0 failure/error/skipped，
JaCoCo、Spotless、SpotBugs 全部通过。T029 不验证真实 Nacos/Redis/Kafka 协议、原子性、持久化
或 broker 传输，因此 real-infra 为 N/A。独立复审无剩余 CRITICAL/HIGH，T029 标记完成。
