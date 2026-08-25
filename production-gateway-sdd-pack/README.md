# Production Gateway SDD Pack

本目录是一套可直接交给 Codex 使用的 Spec Kit/SDD 交付物，目标是在全新项目中实现一个可用于生产环境的 Java API Gateway。

## 目录

```text
specs/001-production-grade-gateway/
├── spec.md
├── clarify.md
├── plan.md
├── research.md
├── data-model.md
├── quickstart.md
├── tasks.md
├── analyze.md
├── implementation-handoff.md
├── checklists/
│   └── requirements.md
└── contracts/
    ├── admin-api.yaml
    ├── route-policy.schema.json
    └── problem-details.schema.json
```

## 使用方式

1. 将 `specs/001-production-grade-gateway` 复制到目标项目的 `specs/` 目录。
2. 确认项目根目录存在 `.specify/`、`.agents/skills/` 和适用的 `AGENTS.md`。
3. 让 Codex 先阅读本目录全部文件，尤其是 `implementation-handoff.md`。
4. 运行 `$speckit-implement`，按 `tasks.md` 顺序实现并逐项勾选。
5. 完成后运行 `$speckit-converge`；若追加任务，则继续 Implement → Converge，直至收敛。

## 重要说明

- 这是“从零实现”，不是对旧 `damai-gateway-service` 的原地重构。
- 保留的是旧网关的业务能力与兼容协议，不保留旧代码结构和有问题的实现方式。
- 本方案采用 DDD-lite + 六边形边界，但保持单一可部署网关应用，避免过度拆分。
- 版本选择包含一个必须先执行的兼容性验证任务，避免把不兼容的 Spring Boot、Spring Cloud 与 Spring Cloud Alibaba 版本直接拼装。
