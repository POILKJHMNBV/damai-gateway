# Codex Implementation Handoff Prompt

将下面内容作为 Codex 新会话的首条消息：

```text
你正在一个已完成 Phase 1 脚手架的 Java 网关项目中工作。请把
specs/001-production-grade-gateway/
视为本次实现的唯一 SDD 权威输入。

在修改代码前：
1. 先阅读仓库中所有适用的 AGENTS.md，再严格按其中顺序读取 BASELINE-OVERRIDE.md、spec.md、clarify.md、plan.md、data-model.md、tasks.md、implementation-handoff.md；随后按任务需要读取 research.md、analyze.md、contracts/* 和 checklists/requirements.md。
2. 检查现有 pom.xml、groupId、包结构、Git 状态和 .specify/.agents/skills。
3. 输出“现状与计划差异”，说明哪些文件已存在、哪些需要创建。
4. T001/T002 已完成；除非用户修改版本基线或 POM/BOM 已变化，不得重复选择或升级 Spring 版本。
5. 未经测试不得声称完成。

随后执行 $speckit-implement：
- 只执行用户在当前会话中明确指定的 task ID；没有明确 task ID 时不得自行选择任务。
- 对明确指定的多个 task，遵守 tasks.md 的依赖和顺序。
- `[RELEASE]` task 不属于常规开发默认范围，只有用户明确要求发布准入时才执行；`[DEV-GATE]` 不得因发布任务延期而跳过。
- 每完成一项，在 tasks.md 中将对应复选框改为 [x]。
- 一个 coherent task slice 完成后运行一次 `mvn -B -ntp clean verify`；仅基础设施相关 slice 或 phase 收口运行 `mvn -B -ntp verify -Preal-infra`。
- 完成当前会话明确指定的 task ID 后立即停止。
- 不得自动进入相邻任务、下一个 task ID 或下一 Phase，也不得以“完整性”为由扩大范围。
- 不得引入 SNAPSHOT、阻塞 Feign、RestTemplate、Future.get、Thread.sleep、同步 Redis、普通 ThreadLocal 请求上下文或阻塞式 Semaphore acquire。
- 不得通过关闭 Spring 版本兼容校验来解决版本冲突。
- 不得记录 Token、私钥、解密后的敏感 Body。
- `application-real-infra.yml` 中的本地虚拟机地址和开发凭据由仓库所有者明确授权保留；不得复制到生产配置、镜像或部署清单。
- 不得自动 git commit、push 或修改项目外文件。
- 遇到规范与代码冲突时，先记录到 implementation-notes.md；只有无法按规范实现时才请求人工决定。

最终只输出当前会话已完成的 task ID、验证结果、未完成项和风险，然后停止。
只有用户在当前会话明确要求时才运行 `$speckit-converge`；即使 Converge 追加任务，也不得自动继续实施。
```
