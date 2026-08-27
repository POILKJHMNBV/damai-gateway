package com.damai.gateway.application.port.out;

import com.damai.gateway.domain.access.AuthenticatedPrincipal;

import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.CompletionStage;

/**
 * 旧会话查询端口；输入只在调用边界短暂存在，输出为已验证的领域身份事实。
 */
public interface LegacySessionRepository {

    /**
     * 异步查找并验证旧会话对应的身份。
     *
     * @param presentedCredential 调用方提供的旧认证材料，不得写入日志或结果对象
     * @param at 判断会话有效性的时间点
     * @return 已验证身份；不存在、失效或不合法时返回 empty
     */
    CompletionStage<Optional<AuthenticatedPrincipal>> findByPresentedCredential(
            String presentedCredential, Instant at);
}
