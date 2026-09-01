package com.damai.gateway.domain.audit;

/** 控制面审计事实所属的有界操作分类，可安全用于低基数指标。 */
public enum ControlPlaneAuditOperation {
    /** 消费 Nacos 或本地来源事件并尝试发布策略。 */
    SOURCE_PUBLICATION,
    /** 启动阶段从持久化最近有效快照恢复运行时读模型。 */
    STARTUP_RECOVERY
}
