package com.damai.gateway.application.port.in.routing;

/** 路由策略激活操作的稳定结果分类。 */
public enum ActivationOutcome {
    /** 策略已完成校验并可供运行时使用。 */
    ACTIVATED,
    /** 历史策略已重新校验并完成显式回滚。 */
    ROLLED_BACK,
    /** 相同操作已经完成，本次幂等重放未改变运行状态。 */
    UNCHANGED,
    /** 策略未通过校验，未改变当前运行版本。 */
    REJECTED,
    /** 请求版本与当前激活状态发生冲突。 */
    CONFLICT,
    /** 策略来源暂时不可用，未改变当前运行版本。 */
    SOURCE_UNAVAILABLE
}
