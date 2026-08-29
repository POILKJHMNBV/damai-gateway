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

Phase 2 remediation 已完成。外部 raw JSON 完整通过 schema/语义/JCS/checksum 后才签发 `ValidatedRoutePolicyDocument`；其构造器与签发入口保持 package-private，内部 PUBLISH 只能消费该可信产物。持久化快照保留精确原始 JSON，发布原子提交有限历史/LKG/最高水位，回滚重校验且不降低水位。激活幂等 claim/reclaim 必须生成新 fencing token，complete/release 同时比较键、指纹和 token。`DomainLimits`、领域构造器与 schema 使用相同硬上限；审计主体/IP 使用版本化 HMAC-SHA-256 伪名。仓库开发默认 profile 为 real-infra；普通构建测试显式使用 local/test，生产显式使用 prod 且不得继承开发值。后续实现从 T022 开始。

Bundle checksum 计算使用去掉顶层 checksum 的 RFC 8785/JCS UTF-8 canonical JSON（不注入 schema 默认值、保留数组顺序）并输出小写 SHA-256；输入本身必须已经是小写 64 位十六进制。版本使用严格 SemVer 2.0.0 precedence，仅 build metadata 不同仍属于同一准入版本；回滚命令不得携带 candidate/bundle，必须显式指定 checksum 匹配的可信历史快照，且不降低历史版本水位。T022 的 Draft 2020-12 校验器必须显式开启 format assertion。

Phase 3 应分五次执行并在每次门禁通过后停止：T022–T024；T025；T026–T027；
T028–T029；T030–T032。不得在一个会话中默认跨入下一切片。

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
