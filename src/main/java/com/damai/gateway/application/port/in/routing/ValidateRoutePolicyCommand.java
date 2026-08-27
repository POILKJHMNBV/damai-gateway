package com.damai.gateway.application.port.in.routing;

import com.damai.gateway.domain.routing.RoutePolicyBundle;

/**
 * 路由策略只校验命令；该命令不能触发激活或外部写入。
 *
 * @param bundle 待校验的完整不可变策略包
 */
public record ValidateRoutePolicyCommand(RoutePolicyBundle bundle) {

    /** 拒绝空策略包，保持校验用例边界明确。 */
    public ValidateRoutePolicyCommand {
        if (bundle == null) {
            throw new IllegalArgumentException("bundle must not be null");
        }
    }
}
