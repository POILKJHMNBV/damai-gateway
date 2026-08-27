package com.damai.gateway.application.port.in.audit;

import com.damai.gateway.domain.audit.GatewayAuditEvent;

/**
 * 审计记录命令；只接受已经脱敏的领域事件，不在应用契约中传递原始请求数据。
 *
 * @param event 待异步发布的审计事件
 */
public record RecordAuditEventCommand(GatewayAuditEvent event) {

    /** 拒绝空审计事件，保证发布用例不会产生空消息。 */
    public RecordAuditEventCommand {
        if (event == null) {
            throw new IllegalArgumentException("event must not be null");
        }
    }
}
