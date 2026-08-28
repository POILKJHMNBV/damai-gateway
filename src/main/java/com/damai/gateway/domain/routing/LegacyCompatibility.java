package com.damai.gateway.domain.routing;

/**
 * 旧客户端表现兼容能力的显式开关；加密不属于此对象，统一由安全策略的加密字段负责。
 *
 * @param legacyErrorEnvelope 是否使用旧版错误响应包装
 * @param legacyIdentityHeaders 是否输出旧版身份 Header
 * @param forceHttp200Errors 是否将错误强制包装为 HTTP 200
 */
public record LegacyCompatibility(
        boolean legacyErrorEnvelope,
        boolean legacyIdentityHeaders,
        boolean forceHttp200Errors) {

    /** 创建全部关闭的安全默认兼容策略。 */
    public LegacyCompatibility() {
        this(false, false, false);
    }
}
