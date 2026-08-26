package com.damai.gateway.domain.routing;

/**
 * 旧客户端兼容能力的显式开关；所有开关默认关闭，避免兼容行为扩散到新路由。
 *
 * @param legacyErrorEnvelope 是否使用旧版错误响应包装
 * @param legacyHeaders 是否输出旧版身份 Header
 * @param legacyEncryption 是否启用旧版报文加密
 */
public record LegacyCompatibility(
        boolean legacyErrorEnvelope,
        boolean legacyHeaders,
        boolean legacyEncryption) {

    /** 创建全部关闭的安全默认兼容策略。 */
    public LegacyCompatibility() {
        this(false, false, false);
    }
}
