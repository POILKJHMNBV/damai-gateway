package com.damai.gateway.application.port.out;

import com.damai.gateway.domain.audit.GatewayAuditEvent;

import java.util.concurrent.CompletionStage;

/**
 * 审计事件发布端口；发布结果异步返回，不能把外部消息系统的类型泄漏到应用层。
 */
public interface AuditEventPublisher {

    /**
     * 异步发布一个已经脱敏的审计事件。
     *
     * @param event 不含认证材料、明文载荷或未脱敏个人数据的事件
     * @return 发布完成信号；失败通过异常完成
     */
    CompletionStage<Void> publish(GatewayAuditEvent event);
}
