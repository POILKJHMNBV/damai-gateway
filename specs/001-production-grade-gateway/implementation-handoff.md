# Codex Implementation Handoff Prompt

将下面内容作为后续 Codex 会话的首条消息：

```text
你正在一个已完成 Phase 1 与 Phase 2 契约基础的 Java 网关项目中工作。请把
specs/001-production-grade-gateway/
视为本次实现的唯一 SDD 权威输入。

在修改代码前：
1. 先阅读仓库中所有适用的 AGENTS.md，再严格按其中顺序读取 BASELINE-OVERRIDE.md、spec.md、clarify.md、plan.md、data-model.md、tasks.md、implementation-handoff.md；随后按任务需要读取 research.md、analyze.md、contracts/* 和 checklists/requirements.md。
2. 检查现有 pom.xml、groupId、包结构、Git 状态和 .specify/.agents/skills。
3. T001–T021 已完成并有测试证据；除非用户明确重新打开指定任务，不得重复实现。
4. Java 17、Spring Boot 3.3.0、Spring Cloud 2023.0.2、Spring Cloud Alibaba 2023.0.1.0 与 Maven 3.x 基线固定，不得重新选择或升级。
5. 未经测试不得声称完成。

随后执行 $speckit-implement：
- 只执行用户在当前会话中明确指定的 task ID；没有明确 task ID 时不得自行选择任务。
- 策略契约必须保持：严格 SemVer 2.0.0、原始小写 64 位 SHA-256、JCS checksum 排除顶层 checksum；PUBLISH 携带已校验 bundle，ROLLBACK 只携带 version/checksum/idempotency key，并从可信历史快照精确加载后重新校验。
- `RuntimeSnapshotStore` 只能作为纯 Java 异步端口；`ReleaseTarget.versionLabel` 可选，traffic/canary map key 必须等于内部 policyId；没有经批准的内部场景时拒绝 CONNECT/TRACE。
- 对明确指定的多个 task，遵守 tasks.md 的依赖和顺序。
- `[RELEASE]` task 不属于常规开发默认范围，只有用户明确要求发布准入时才执行；`[DEV-GATE]` 不得因发布任务延期而跳过。
- 每完成一项，在 tasks.md 中将对应复选框改为 [x]。
- 一个 coherent task slice 完成后运行一次 `mvn -B -ntp clean verify`。
- 完成当前会话明确指定的 task ID 后立即停止。
- 发现其他缺口只记录，不自动进入相邻任务、下一个 task ID 或下一 Phase。
- 不得引入 SNAPSHOT、阻塞 Feign、RestTemplate、Future.get、Thread.sleep、同步 Redis、普通 ThreadLocal 请求上下文或阻塞式 Semaphore acquire。
- 不得通过关闭 Spring 版本兼容校验来解决版本冲突。
- 不得记录 Token、私钥、解密后的敏感 Body。
- 生产配置不得复制 `application-real-infra.yml` 的本地开发值；不得提交、push、改写 Git 历史或修改远程配置。

最终只输出当前会话已完成的 task ID、验证结果、未完成项和风险，然后停止。只有用户明确要求时才运行 `$speckit-converge`，且不得自动继续实施追加任务。
```
