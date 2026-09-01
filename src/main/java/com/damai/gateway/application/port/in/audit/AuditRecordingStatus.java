package com.damai.gateway.application.port.in.audit;

/** 审计记录用例返回给入站 adapter 的低基数结果，可直接用于有界指标标签。 */
public enum AuditRecordingStatus {
    /** 出站 adapter 已接纳事实。 */
    ACCEPTED,
    /** T080 尚未安装或审计出口不可用。 */
    OUTLET_UNAVAILABLE,
    /** T080 的有界发送容量已满。 */
    OUTLET_SATURATED,
    /** 出站 adapter 违反契约、抛出异常或返回无效结果。 */
    OUTLET_FAILURE
}
