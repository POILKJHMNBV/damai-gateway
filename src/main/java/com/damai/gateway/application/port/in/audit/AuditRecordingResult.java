package com.damai.gateway.application.port.in.audit;

import java.util.Objects;

/**
 * 审计记录结果；表示应用是否接受发布请求，不把消息系统确认对象泄漏到上层。
 *
 * @param accepted 是否接受异步发布
 * @param decisionCode 稳定的记录决策码
 */
public record AuditRecordingResult(boolean accepted, String decisionCode) {

    /** 创建审计结果并校验稳定决策码。 */
    public AuditRecordingResult {
        Objects.requireNonNull(decisionCode, "decisionCode must not be null");
        if (decisionCode.isBlank()) {
            throw new IllegalArgumentException("decisionCode must not be blank");
        }
        decisionCode = decisionCode.trim();
    }
}
