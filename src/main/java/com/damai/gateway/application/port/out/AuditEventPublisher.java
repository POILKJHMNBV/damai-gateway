package com.damai.gateway.application.port.out;

import com.damai.gateway.domain.audit.AuditFact;

/**
 * 审计事件发布端口；只执行非阻塞、有界的接纳尝试，不把外部消息系统类型泄漏到应用层。
 *
 * <p>T080 adapter 可以在内部使用有限 buffer 和发送超时，但本方法只能返回 offer 结果，
 * 不等待 broker 确认，也不得在端口之后建立无界队列。真实 Kafka 传输和确认属于 T080。</p>
 */
public interface AuditEventPublisher {

    /**
     * 尝试接纳一个已经脱敏的审计事实。
     *
     * @param event 不含认证材料、明文载荷、原始配置或未脱敏个人数据的事实
     * @return 有界接纳结果；ACCEPTED 不代表 broker 已持久化
     */
    AuditPublicationResult tryPublish(AuditFact event);
}
