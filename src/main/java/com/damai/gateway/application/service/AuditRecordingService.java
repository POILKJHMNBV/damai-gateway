package com.damai.gateway.application.service;

import java.util.concurrent.CompletionStage;

/**
 * 审计记录组合边界；只协调脱敏事件和异步发布端口，不等待无界外部操作。
 */
public interface AuditRecordingService {

    /**
     * 异步提交一条审计事件。
     *
     * @param command 审计记录命令
     * @return 接受与否及稳定决策码
     */
    CompletionStage<AuditRecordingResult> record(RecordAuditEventCommand command);
}
