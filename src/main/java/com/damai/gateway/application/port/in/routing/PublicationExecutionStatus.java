package com.damai.gateway.application.port.in.routing;

/** 路由策略发布调用的执行状态，显式区分处理中与已产生终态结果。 */
public enum PublicationExecutionStatus {
    /** 同幂等操作尚在执行，当前调用没有终态结果。 */
    IN_PROGRESS,
    /** 操作已结束，返回值必须携带一个终态激活结果。 */
    COMPLETED
}
