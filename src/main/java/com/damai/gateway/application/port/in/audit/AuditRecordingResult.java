package com.damai.gateway.application.port.in.audit;

/**
 * 审计记录结果；表示应用是否接受发布请求，不把消息系统确认对象泄漏到上层。
 *
 * @param status 有界记录状态
 */
public record AuditRecordingResult(AuditRecordingStatus status) {

    /** 创建审计结果并拒绝缺失状态。 */
    public AuditRecordingResult {
        if (status == null) {
            throw new IllegalArgumentException("status must not be null");
        }
    }

    /** @return 只有出口明确接纳时为 true */
    public boolean accepted() {
        return status == AuditRecordingStatus.ACCEPTED;
    }

    /** @return 与状态同名的稳定低基数决策码 */
    public String decisionCode() {
        return status.name();
    }
}
