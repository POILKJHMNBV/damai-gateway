# Damai Gateway Scaffold

这是一个供 Codex 按 SDD 规格继续实现的 **生产级 API Gateway 空脚手架**。它只建立运行基线、目录边界、构建护栏和最小启动测试，不实现认证、验签、加解密、限流、熔断、灰度、动态路由或审计等具体功能。

## 固定技术基线

| 组件 | 版本 |
|---|---|
| Java | 17 |
| Spring Boot | 3.3.0 |
| Spring Cloud | 2023.0.2 |
| Spring Cloud Alibaba | 2023.0.1.0 |
| 构建 | Maven 3.8.4–3.x（使用本机 `mvn`） |
| 网关 | Spring Cloud Gateway WebFlux |

该版本组合由仓库约束固定，Codex 不得自行升级。

## 使用方式

本包设计为现有 `POILKJHMNBV/damai-gateway` 仓库的脚手架覆盖层：

1. 备份当前仓库或创建新分支。
2. 将本包内容复制到仓库根目录。
3. 保留原仓库 `specs/001-production-grade-gateway/` 中的所有规格文件。
4. 保留本包新增的 `BASELINE-OVERRIDE.md`，它只覆盖旧规格中的 Java/Spring 版本选择。
5. 所有平台执行 `mvn -B -ntp clean verify`。
6. 让 Codex先阅读 `AGENTS.md`，再按明确的 task ID 开发。

## 当前包含

- 固定版本的 `pom.xml`；
- WebFlux Gateway、Nacos、Reactive Redis、Security、Resilience4j、Kafka、Actuator 等后续实现所需依赖；
- DDD-lite/六边形包结构；
- Maven Enforcer、JaCoCo、可选 CycloneDX SBOM；
- 最小 Spring Boot 启动测试；
- ArchUnit 依赖方向测试；
- GitHub Actions 验证工作流；
- 非 root 容器骨架；
- Codex 的 `AGENTS.md` 与 gateway SDD skill；
- 本地和 Nacos profile 示例，所有敏感配置均由环境变量注入。

## 当前明确不包含

- 任何网关 Route；
- SecurityWebFilterChain；
- JWT/JWK 验证策略；
- Legacy Session；
- 渠道凭据和签名；
- 请求/响应加密；
- 防重放；
- Redis Lua 限流；
- Bulkhead、熔断、重试；
- 灰度分流；
- 动态策略加载；
- 管理 API；
- Kafka 审计实现；
- OpenTelemetry 导出；
- 业务接口或 Dubbo 集成。

这些功能必须由 Codex 根据 `specs/001-production-grade-gateway` 分阶段实现。

## 目录边界

```text
com.damai.gateway
├── domain              # 纯 Java 策略模型
│   ├── access
│   ├── routing
│   ├── traffic
│   ├── release
│   └── audit
├── application
│   ├── port.in
│   ├── port.out
│   └── service
├── interfaces
│   ├── web.filter
│   ├── web.handler
│   └── management
├── infrastructure
│   ├── config
│   ├── nacos
│   ├── redis
│   ├── security
│   ├── kafka
│   ├── resilience
│   └── observability
├── bootstrap
└── shared
```

## 本地启动

默认 `local` profile 不连接 Nacos、Redis、Kafka 或 OAuth issuer：

```bash
mvn spring-boot:run
```

启用本机真实基础设施 profile：

```bash
mvn spring-boot:run -Dspring-boot.run.profiles=real-infra
```

环境变量示例见 `.env.example`。生产环境不得直接使用示例值。

## 验证

普通验证不依赖外部组件：

```bash
mvn -B -ntp clean verify
```

确认 Nacos、Redis、Kafka 端口可达并注入所需凭据环境变量后，执行真实基础设施冒烟测试：

```bash
mvn -B -ntp verify -Preal-infra
```

## 给 Codex 的首轮任务建议

首轮只验证脚手架，不实现业务功能：

```text
阅读 AGENTS.md 和 specs/001-production-grade-gateway 下的全部规格。
只检查并修复脚手架构建问题，不实现认证、路由、限流、加密、灰度或审计。
运行 clean verify，输出依赖树、版本矩阵、Nacos 客户端实际版本和已知风险，然后停止。
```

## 重要风险

Spring Cloud Alibaba 2023.0.1.0 所带 Nacos Client 必须在真实转发集成测试中验证。不要未经验证就在 POM 中覆盖 Nacos Client；若发生类冲突或转发异常，应记录 ADR、添加回归测试后再选择经验证的补丁版本。
