# Quickstart for Codex Implement and Converge

## 1. Place files

将本目录复制到项目：

```text
<repo>/specs/001-production-grade-gateway/
```

确认项目根目录还存在：

```text
.specify/
.agents/skills/
AGENTS.md
```

## 2. Start a clean branch

```powershell
git status
git switch -c codex/001-production-grade-gateway
```

## 3. First Codex message

复制 `implementation-handoff.md` 中的提示词，要求 Codex 先只读检查并输出差异，不要立即批量编码。

## 4. Implement

在 Codex 中运行：

```text
$speckit-implement
```

执行要求：

- 按 `tasks.md` phase 和 task ID 顺序。
- 完成任务后在 `tasks.md` 勾选。
- 每个 coherent task slice 运行 `mvn -B -ntp clean verify`。
- 不得跳过 T001/T002 版本兼容验证。
- 不得使用 SNAPSHOT 或关闭兼容检查绕过启动错误。
- 遇到项目现有 groupId/package 与 `com.damai.gateway` 不同，先统一更新文档中的路径映射，不改变领域边界。

## 5. Required local commands

```powershell
mvn -version
mvn -B -ntp clean verify
mvn -B -ntp dependency:tree
```

容器/集成测试按项目生成的 Compose/Testcontainers 说明执行。

## 6. Converge

实现阶段完成后运行：

```text
$speckit-converge
```

如果 Converge 向 `tasks.md` 追加任务：

```text
$speckit-implement
$speckit-converge
```

重复直到报告已收敛。

## 7. Production values

实现可使用安全占位符，但上线前必须提供：

- `OAUTH_ISSUER_URI`, audience
- `NACOS_SERVER_ADDR`, namespace/group/credentials
- `REDIS_URL`/cluster/TLS
- `KAFKA_BOOTSTRAP_SERVERS`, audit topic
- credential service URL
- secret provider references
- trusted proxies and CORS origins
- management network and credentials

生产值严禁提交到 Git。仓库所有者明确允许
`src/main/resources/application-real-infra.yml` 保存本地虚拟机地址和开发凭据，
它们仅用于当前开发网络，不得复制到生产 profile、镜像或部署清单。

## 8. Final evidence expected

- `mvn -B -ntp clean verify` 通过。
- ArchUnit 和阻塞检查通过。
- Testcontainers 集成测试通过。
- 安全绕过回归测试通过。
- k6/Gatling 报告。
- SBOM 和漏洞扫描结果。
- Docker/Kubernetes smoke test。
- `tasks.md` 全部完成，Converge 无新增任务。
