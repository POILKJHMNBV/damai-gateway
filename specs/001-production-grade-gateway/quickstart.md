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
- T001/T002 已完成；除非固定基线或 POM/BOM 发生变化，不得重复选择版本或重复执行该准入工作。
- 不得使用 SNAPSHOT 或关闭兼容检查绕过启动错误。
- 遇到项目现有 groupId/package 与 `com.damai.gateway` 不同，先统一更新文档中的路径映射，不改变领域边界。

### Phase 2 remediation contract

Phase 2 已完成。T011、T017、T018、T021 的契约要求是：策略校验端口接收有界原始 JSON 候选，返回按 path/code/message 排序的全部违规；只有无违规候选才构造 `RoutePolicyBundle`。外部 contract 与领域字段必须一致：`LegacyCompatibility` 只有错误包装、身份 Header、HTTP 200 三个兼容字段，加密只从 `SecurityPolicy` 的 request/response 字段读取。后续路由 schema/runtime 实现从 T022 开始，按 tasks.md 明确任务执行。

Bundle checksum 计算使用去掉顶层 checksum 的 RFC 8785/JCS UTF-8 canonical JSON（不注入 schema 默认值、保留数组顺序）并输出小写 SHA-256；输入本身必须已经是小写 64 位十六进制。版本使用严格 SemVer 2.0.0；正常发布必须高于历史最高版本，回滚命令不得携带 bundle，必须显式指定 checksum 匹配的 last-known-good，且不降低历史版本水位。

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
