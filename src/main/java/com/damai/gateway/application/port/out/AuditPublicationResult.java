package com.damai.gateway.application.port.out;

import java.util.Objects;

/**
 * 审计出站接纳结果；只暴露低基数状态，不泄漏 broker、topic、地址或异常文本。
 *
 * @param status 有界接纳状态
 */
public record AuditPublicationResult(AuditPublicationStatus status) {

    /** 创建结果并拒绝缺失状态。 */
    public AuditPublicationResult {
        Objects.requireNonNull(status, "status must not be null");
    }
}
