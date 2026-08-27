package com.damai.gateway.application.port.in.routing;

import com.damai.gateway.domain.routing.RoutePolicyBundle;

/**
 * 路由策略激活命令；要求幂等标识，便于后续实现安全处理重复刷新请求。
 *
 * @param bundle 已完成基础构造校验的完整策略包
 * @param idempotencyKey 本次激活操作的幂等标识
 */
public record ActivateRoutePolicyCommand(RoutePolicyBundle bundle, IdempotencyKey idempotencyKey) {

    /** 创建激活命令并拒绝缺少策略包或幂等标识的请求。 */
    public ActivateRoutePolicyCommand {
        if (bundle == null || idempotencyKey == null) {
            throw new IllegalArgumentException("bundle and idempotencyKey must not be null");
        }
    }

    /**
     * 以文本形式创建激活命令，长度校验集中在幂等标识值对象。
     *
     * @param bundle 完整策略包
     * @param idempotencyKey 幂等标识文本
     */
    public ActivateRoutePolicyCommand(RoutePolicyBundle bundle, String idempotencyKey) {
        this(bundle, new IdempotencyKey(idempotencyKey));
    }
}
