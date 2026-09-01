package com.damai.gateway.application.port.in.audit;

/**
 * 审计记录组合用例；只协调脱敏事实和有界接纳端口，不等待外部 broker 操作。
 */
public interface AuditRecordingUseCase {

    /**
     * 非阻塞尝试提交一条审计事实。
     *
     * @param command 审计记录命令
     * @return 明确的接受、不可用、饱和或出口失败状态
     */
    AuditRecordingResult record(RecordAuditEventCommand command);
}
