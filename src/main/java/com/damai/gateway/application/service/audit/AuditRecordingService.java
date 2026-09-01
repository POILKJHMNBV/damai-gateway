package com.damai.gateway.application.service.audit;

import com.damai.gateway.application.port.in.audit.AuditRecordingResult;
import com.damai.gateway.application.port.in.audit.AuditRecordingStatus;
import com.damai.gateway.application.port.in.audit.AuditRecordingUseCase;
import com.damai.gateway.application.port.in.audit.RecordAuditEventCommand;
import com.damai.gateway.application.port.out.AuditEventPublisher;
import com.damai.gateway.application.port.out.AuditPublicationResult;
import com.damai.gateway.application.port.out.AuditPublicationStatus;

import java.util.Objects;
import java.util.Optional;

/**
 * 审计记录应用服务；把入站审计事实一次性提交到有界出站端口并返回安全状态。
 *
 * <p>服务不缓存、不重试、不等待 Kafka，也不写日志或指标。T080 缺席时使用无参构造形成
 * 显式 unavailable provider；未来 T029 composition root 始终注入本用例，并依据返回状态记录
 * 低基数指标和安全日志。安装 T080 后改用带 publisher 构造，不改变 interfaces 依赖方向。</p>
 */
public final class AuditRecordingService implements AuditRecordingUseCase {

    /** 可选有界出站端口；空值明确表示 T080 尚未安装。 */
    private final Optional<AuditEventPublisher> publisher;

    /** 创建立即报告出口不可用的 provider，供 T080 实施前完成依赖注入。 */
    public AuditRecordingService() {
        this.publisher = Optional.empty();
    }

    /**
     * 创建使用真实有界出口的 provider。
     *
     * @param publisher T080 或测试提供的非阻塞有界审计出口
     */
    public AuditRecordingService(AuditEventPublisher publisher) {
        this.publisher = Optional.of(Objects.requireNonNull(publisher, "publisher must not be null"));
    }

    /**
     * 单次尝试记录审计事实；任何出口异常都转换为显式失败，禁止静默成功或递归审计。
     *
     * @param command 已在领域边界脱敏并校验的审计命令
     * @return 供 T029 观测的低基数结果
     */
    @Override
    public AuditRecordingResult record(RecordAuditEventCommand command) {
        Objects.requireNonNull(command, "command must not be null");
        if (publisher.isEmpty()) {
            return new AuditRecordingResult(AuditRecordingStatus.OUTLET_UNAVAILABLE);
        }
        try {
            AuditPublicationResult result = publisher.orElseThrow().tryPublish(command.event());
            if (result == null) {
                return new AuditRecordingResult(AuditRecordingStatus.OUTLET_FAILURE);
            }
            return new AuditRecordingResult(map(result.status()));
        } catch (RuntimeException ignored) {
            // 异常文本可能包含 broker 地址或配置，边界只返回稳定状态，由 T029 写安全日志。
            return new AuditRecordingResult(AuditRecordingStatus.OUTLET_FAILURE);
        }
    }

    /** 将出站状态完整映射到入站状态，避免 adapter 类型泄漏到 interfaces。 */
    private static AuditRecordingStatus map(AuditPublicationStatus status) {
        return switch (status) {
            case ACCEPTED -> AuditRecordingStatus.ACCEPTED;
            case SATURATED -> AuditRecordingStatus.OUTLET_SATURATED;
            case UNAVAILABLE -> AuditRecordingStatus.OUTLET_UNAVAILABLE;
        };
    }
}
