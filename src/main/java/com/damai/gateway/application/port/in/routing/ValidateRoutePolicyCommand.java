package com.damai.gateway.application.port.in.routing;

/**
 * 路由策略只校验命令；该命令不能触发激活或外部写入，校验器先接收原始 JSON 再决定是否构造领域包。
 *
 * @param candidate 尚未构造成领域模型的原始策略候选文档
 */
public record ValidateRoutePolicyCommand(RoutePolicyCandidate candidate) {

    /** 拒绝空候选文档，保持 schema 校验边界明确。 */
    public ValidateRoutePolicyCommand {
        if (candidate == null) {
            throw new IllegalArgumentException("candidate must not be null");
        }
    }

}
