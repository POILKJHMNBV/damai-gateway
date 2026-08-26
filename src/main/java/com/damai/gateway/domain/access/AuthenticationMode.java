package com.damai.gateway.domain.access;

/** 路由允许采用的认证模式；每条路由必须显式选择，避免隐式降级绕过。 */
public enum AuthenticationMode {
    /** 公共路由，不要求登录身份。 */
    PUBLIC,
    /** 仅接受经过标准校验的 JWT。 */
    JWT,
    /** 仅接受显式开启的旧版 Redis 会话。 */
    LEGACY_SESSION,
    /** 接受 JWT 或旧版会话，具体优先级由认证应用服务控制。 */
    JWT_OR_LEGACY
}
