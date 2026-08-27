package com.damai.gateway.application.port.in.audit;

import java.util.concurrent.CompletionStage;

/**
 * 审计记录组合用例；只协调脱敏事件和异步发布端口，不等待无界外部操作。
 */
public interface AuditRecordingUseCase {

    /**
     * 异步提交一条审计事件。
     *
     * @param command 审计记录命令
     * @return 接受与否及稳定决策码
     */
    CompletionStage<AuditRecordingResult> record(RecordAuditEventCommand command);
}
