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

## 当前包含

- 固定版本的 `pom.xml`；
- WebFlux Gateway、Nacos、Reactive Redis、Security、Resilience4j、Kafka、Actuator 等后续实现所需依赖；
- DDD-lite/六边形包结构；
- Maven Enforcer、JaCoCo、Spotless 和 SpotBugs 验证；
- 独立的 `sbom` profile 生成 CycloneDX SBOM；依赖漏洞扫描暂缓至生产准入阶段；
- `local` profile 下不连接外部基础设施的最小 Spring Boot 启动测试；
- domain/application 分层、生产代码禁用框架和阻塞 API 的 ArchUnit 测试；
- 仅由 `real-infra` profile 执行的联合 Spring Context 测试，以及 Nacos、Redis、Kafka 直连冒烟测试；
- 只运行 `mvn -B -ntp clean verify` 的最小 GitHub Actions 流水线；
- Codex 的项目级 `AGENTS.md`；
- `local` 和包含本地虚拟机开发默认值的 `real-infra` profile 配置。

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
- Dockerfile、容器镜像或 Kubernetes/Helm 资产；
- 容器扫描、secret scanning 或完整供应链门禁；
- Nacos Config 生效、服务发现后的 `lb://` 网关转发验证；
- 性能、故障演练及生产就绪性结论。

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

默认 `real-infra` profile 使用 `application-real-infra.yml` 中的本地虚拟机地址和
开发凭据连接 Nacos、Redis、Kafka，方便 Codex 直接启动和验证：

```bash
mvn spring-boot:run
```

需要离线开发、不连接外部组件时显式启用 `local`：

```bash
mvn spring-boot:run -Dspring-boot.run.profiles=local
```

`real-infra` profile 从 `NACOS_SERVER_ADDR`、`NACOS_USERNAME`、`NACOS_PASSWORD`、
`NACOS_CONFIG_GROUP`、`REDIS_HOST`、`REDIS_PORT`、`REDIS_PASSWORD`、
`REDIS_USERNAME`、`REDIS_DATABASE` 和 `KAFKA_BOOTSTRAP_SERVERS` 读取环境值。
环境变量优先于文件中的本地虚拟机默认值。这些默认值已由仓库所有者明确授权，
只能用于开发网络；生产 profile、镜像和部署清单必须使用 Secret reference。

## 验证

普通验证不依赖外部组件，执行最小上下文测试和 ArchUnit 规则，并生成 JaCoCo 报告：

```bash
mvn -B -ntp clean verify
```

确认本地虚拟机中的 Nacos、Redis、Kafka 已启动后，执行真实基础设施冒烟测试：

```bash
mvn -B -ntp verify -Preal-infra
```

该 profile 的测试允许使用同步客户端，因为它只验证测试进程到真实基础设施的连通性，
不属于生产请求链。联合测试验证 Gateway、Nacos Discovery/Config、Reactive Redis 和 Actuator
能够在同一个 Spring Context 中启动，并确认没有业务 Route；冒烟测试检查 Nacos 服务状态、
Redis 临时键生命周期和 Kafka 集群元数据。它不验证 `lb://` 路由或真实请求转发。

可选生成 CycloneDX SBOM（不属于普通 `clean verify`）：

```bash
mvn -B -ntp verify -Psbom
```

本阶段不执行依赖漏洞扫描，也不在当前 GitHub Actions 中配置扫描工具；该事项暂缓至生产准入阶段。

## 给 Codex 的首轮任务建议

首轮只验证脚手架，不实现业务功能：

```text
阅读 AGENTS.md 和 specs/001-production-grade-gateway 下的全部规格。
只检查并修复脚手架构建问题，不实现认证、路由、限流、加密、灰度或审计。
运行 clean verify，输出依赖树、版本矩阵、Nacos 客户端实际版本和已知风险，然后停止。
```

## 重要风险

Spring Cloud Alibaba 2023.0.1.0 所带 Nacos Client 必须在真实转发集成测试中验证。不要未经验证就在 POM 中覆盖 Nacos Client；若发生类冲突或转发异常，应记录 ADR、添加回归测试后再选择经验证的补丁版本。
