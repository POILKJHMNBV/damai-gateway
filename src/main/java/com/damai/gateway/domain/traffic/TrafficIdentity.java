package com.damai.gateway.domain.traffic;

import com.damai.gateway.domain.DomainValidation;

/**
 * 可生成有界流量键的可信身份事实；敏感标识仅供计算，文本输出时全部遮盖。
 *
 * @param routeId 稳定路由标识
 * @param channelId 可选渠道标识
 * @param principalId 可选认证主体标识
 * @param deviceId 可选设备标识
 * @param trustedClientIp 可信代理链解析的客户端地址
 * @param anonymousFingerprint 经隐私评审后生成的可选匿名指纹
 */
public record TrafficIdentity(
        String routeId,
        String channelId,
        String principalId,
        String deviceId,
        String trustedClientIp,
        String anonymousFingerprint) {

    /** 创建并规范化流量身份，不信任未经边界层验证的地址或身份值。 */
    public TrafficIdentity {
        routeId = DomainValidation.requiredText("routeId", routeId);
        channelId = DomainValidation.optionalText("channelId", channelId);
        principalId = DomainValidation.optionalText("principalId", principalId);
        deviceId = DomainValidation.optionalText("deviceId", deviceId);
        trustedClientIp = DomainValidation.optionalText("trustedClientIp", trustedClientIp);
        anonymousFingerprint = DomainValidation.optionalText("anonymousFingerprint", anonymousFingerprint);
    }

    /** 输出仅包含路由和渠道的诊断摘要，遮盖其余敏感维度。 */
    @Override
    public String toString() {
        return "TrafficIdentity[routeId=" + routeId + ", channelId=" + channelId + ", principalId=[REDACTED],"
                + " deviceId=[REDACTED], trustedClientIp=[REDACTED], anonymousFingerprint=[REDACTED]]";
    }
}
