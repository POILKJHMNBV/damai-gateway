package com.damai.gateway.domain.routing;

import com.damai.gateway.domain.DomainValidation;
import com.damai.gateway.domain.DomainLimits;

import java.time.Duration;

/**
 * 路由未显式覆盖时采用的安全运行默认值；服务发现自动路由必须保持关闭。
 *
 * @param connectTimeout 下游连接超时
 * @param responseTimeout 下游响应超时
 * @param maxRequestBytes 最大请求体字节数
 * @param discoveryLocatorEnabled 是否启用 Discovery Locator，当前只允许为 false
 */
public record GatewayDefaults(
        Duration connectTimeout,
        Duration responseTimeout,
        int maxRequestBytes,
        boolean discoveryLocatorEnabled) {

    /** 创建并校验默认运行限制。 */
    public GatewayDefaults {
        connectTimeout = DomainValidation.boundedDuration(
                "connectTimeout", connectTimeout, false, DomainLimits.MAX_CONNECT_TIMEOUT);
        responseTimeout = DomainValidation.boundedDuration(
                "responseTimeout", responseTimeout, false, DomainLimits.MAX_RESPONSE_TIMEOUT);
        maxRequestBytes = DomainValidation.boundedInt(
                "maxRequestBytes", maxRequestBytes, 1, DomainLimits.MAX_REQUEST_BYTES);
        // 自动暴露注册中心服务会突破显式路由白名单，因此领域模型直接拒绝开启。
        if (discoveryLocatorEnabled) {
            throw new IllegalArgumentException("discovery locator must remain disabled");
        }
    }

    /** 创建连接 2 秒、响应 10 秒、请求体 1 MiB 且禁用自动路由的默认配置。 */
    public GatewayDefaults() {
        this(Duration.ofSeconds(2), Duration.ofSeconds(10), 1_048_576, false);
    }
}
