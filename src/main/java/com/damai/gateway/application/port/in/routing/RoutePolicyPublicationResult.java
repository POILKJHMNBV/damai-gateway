package com.damai.gateway.application.port.in.routing;

import java.util.Optional;

/**
 * 路由策略发布用例的判别式结果；处理中状态不冒充任何终态。
 *
 * <p>该公开结果只暴露脱敏状态与终态元数据，不返回 raw JSON、领域策略包、
 * 可信文档或应用服务内部激活命令。</p>
 *
 * @param status 本次调用观察到的执行状态
 * @param terminalResult 仅 COMPLETED 时存在的终态激活结果
 */
public record RoutePolicyPublicationResult(
        PublicationExecutionStatus status,
        Optional<RoutePolicyActivationResult> terminalResult) {

    /** 强制执行状态与终态载荷一一对应，禁止伪造完成或处理中结果。 */
    public RoutePolicyPublicationResult {
        if (status == null || terminalResult == null) {
            throw new IllegalArgumentException("status and terminalResult must not be null");
        }
        if (status == PublicationExecutionStatus.IN_PROGRESS && terminalResult.isPresent()) {
            throw new IllegalArgumentException("in-progress publication must not carry a terminal result");
        }
        if (status == PublicationExecutionStatus.COMPLETED && terminalResult.isEmpty()) {
            throw new IllegalArgumentException("completed publication requires a terminal result");
        }
    }

    /** 创建不携带终态 outcome、revision 或完成时间的处理中结果。 */
    public static RoutePolicyPublicationResult inProgress() {
        return new RoutePolicyPublicationResult(PublicationExecutionStatus.IN_PROGRESS, Optional.empty());
    }

    /**
     * 创建已完成结果。
     *
     * @param terminalResult 已终结的激活结果
     * @return 携带该唯一终态结果的完成值
     */
    public static RoutePolicyPublicationResult completed(RoutePolicyActivationResult terminalResult) {
        if (terminalResult == null) {
            throw new IllegalArgumentException("terminalResult must not be null");
        }
        return new RoutePolicyPublicationResult(
                PublicationExecutionStatus.COMPLETED, Optional.of(terminalResult));
    }
}
