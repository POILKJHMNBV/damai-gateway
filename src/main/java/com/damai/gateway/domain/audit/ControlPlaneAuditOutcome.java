package com.damai.gateway.domain.audit;

/** 控制面配置生命周期的有界审计结果，可安全用于指标、日志和审计分类。 */
public enum ControlPlaneAuditOutcome {
    /** 来源候选已完成校验和持久化激活。 */
    ACTIVATED,
    /** 来源候选命中既有提交，活动快照未改变。 */
    UNCHANGED,
    /** 启动恢复安装了更高 revision 的持久化快照。 */
    RECOVERED,
    /** 来源当前为空，旧快照保持不变。 */
    SOURCE_EMPTY,
    /** 来源输入在边界检查阶段被拒绝。 */
    SOURCE_REJECTED,
    /** 候选在发布校验或准入阶段被拒绝。 */
    PUBLICATION_REJECTED,
    /** 持久化恢复候选未通过完整校验。 */
    RECOVERY_REJECTED,
    /** 配置来源不可用。 */
    SOURCE_UNAVAILABLE,
    /** 发布用例异常或报告依赖不可用。 */
    PUBLICATION_FAILED,
    /** 启动恢复存储不可用或调用异常。 */
    RECOVERY_FAILED
}
