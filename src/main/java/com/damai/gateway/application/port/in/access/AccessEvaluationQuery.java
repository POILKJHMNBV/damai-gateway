package com.damai.gateway.application.port.in.access;

import com.damai.gateway.domain.access.AccessRequest;
import com.damai.gateway.domain.access.SecurityPolicy;

/**
 * 访问判断查询；把请求事实和已解析策略成对传入，避免用例自行读取 HTTP 上下文。
 *
 * @param request 已完成规范化和信任边界处理的请求事实
 * @param policy 当前路由的安全策略
 */
public record AccessEvaluationQuery(AccessRequest request, SecurityPolicy policy) {

    /** 拒绝缺少请求事实或安全策略的查询。 */
    public AccessEvaluationQuery {
        if (request == null || policy == null) {
            throw new IllegalArgumentException("request and policy must not be null");
        }
    }
}
