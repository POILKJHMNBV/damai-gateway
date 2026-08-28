package com.damai.gateway.application.port.in.routing;

/**
 * 策略激活动作；回滚必须由调用方显式选择，不能由版本较低的候选文档隐式触发。
 */
public enum PolicyActivationMode {
    /** 只接受高于当前历史最高版本的正常发布。 */
    PUBLISH,
    /** 只接受已保存且校验和精确匹配的 last-known-good 版本回滚。 */
    ROLLBACK
}
