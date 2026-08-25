# Codex Implementation Handoff Prompt

将下面内容作为 Codex 新会话的首条消息：

```text
你正在一个全新的 Java 网关项目中工作。请把
specs/001-production-grade-gateway/
视为本次实现的唯一 SDD 权威输入。

在修改代码前：
1. 阅读 spec.md、clarify.md、plan.md、research.md、data-model.md、tasks.md、analyze.md、contracts/*、checklists/requirements.md，以及仓库中所有适用的 AGENTS.md。
2. 检查现有 pom.xml、groupId、包结构、Git 状态和 .specify/.agents/skills。
3. 输出“现状与计划差异”，说明哪些文件已存在、哪些需要创建。
4. 不得跳过 T001/T002 的 Spring Boot/Spring Cloud/Spring Cloud Alibaba GA 兼容性验证。
5. 未经测试不得声称完成。

随后执行 $speckit-implement：
- 严格按 tasks.md 的 phase 和 task ID 顺序实施。
- 每完成一项，在 tasks.md 中将对应复选框改为 [x]。
- 每个 phase 结束运行 `mvn -B -ntp clean verify`，并修复失败后再进入下一阶段。
- 不得引入 SNAPSHOT、阻塞 Feign、RestTemplate、Future.get、Thread.sleep、同步 Redis、普通 ThreadLocal 请求上下文或阻塞式 Semaphore acquire。
- 不得通过关闭 Spring 版本兼容校验来解决版本冲突。
- 不得记录 Token、私钥、解密后的敏感 Body。
- 不得自动 git commit、push 或修改项目外文件。
- 遇到规范与代码冲突时，先记录到 implementation-notes.md；只有无法按规范实现时才请求人工决定。

实现完成后运行 $speckit-converge：
- 对照 spec/plan/tasks 检查代码、测试、配置、部署和性能证据。
- 如果追加任务，继续 $speckit-implement，再次 $speckit-converge。
- 最终输出：完成任务、测试结果、性能结果、安全扫描、剩余风险和生产环境待配置值。
```
