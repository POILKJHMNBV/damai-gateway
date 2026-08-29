package com.damai.gateway.domain.routing;

import com.damai.gateway.domain.DomainValidation;
import com.damai.gateway.domain.DomainLimits;

import java.util.Set;

/**
 * 路由的报文边界与流式协议限制。
 *
 * @param streaming 是否按流式请求/响应透传
 * @param websocket 是否为 WebSocket 路由
 * @param maxRequestBytes 最大请求体字节数，0 表示当前策略未指定正额度
 * @param maxResponseTransformBytes 允许响应转换的最大字节数
 * @param allowedRequestContentTypes 允许的请求 Content-Type 集合
 * @param responseTransformContentTypes 允许进行响应转换的 Content-Type 集合
 * @param responseCacheEnabled 是否允许本地响应缓存
 * @param requestBodyRequired 是否要求存在请求体
 */
public record ProtocolPolicy(
        boolean streaming,
        boolean websocket,
        int maxRequestBytes,
        int maxResponseTransformBytes,
        Set<String> allowedRequestContentTypes,
        Set<String> responseTransformContentTypes,
        boolean responseCacheEnabled,
        boolean requestBodyRequired) {

    /** 创建协议策略并拒绝会破坏流式语义的组合。 */
    public ProtocolPolicy {
        maxRequestBytes = DomainValidation.boundedInt(
                "maxRequestBytes", maxRequestBytes, 0, DomainLimits.MAX_REQUEST_BYTES);
        maxResponseTransformBytes = DomainValidation.boundedInt(
                "maxResponseTransformBytes", maxResponseTransformBytes, 0,
                DomainLimits.MAX_RESPONSE_TRANSFORM_BYTES);
        allowedRequestContentTypes = DomainValidation.immutableSet("allowedRequestContentTypes", allowedRequestContentTypes);
        responseTransformContentTypes = DomainValidation.immutableSet(
                "responseTransformContentTypes", responseTransformContentTypes);
        DomainValidation.maximumSize(
                "allowedRequestContentTypes", allowedRequestContentTypes.size(),
                DomainLimits.MAX_SMALL_COLLECTION_ENTRIES);
        DomainValidation.maximumSize(
                "responseTransformContentTypes", responseTransformContentTypes.size(),
                DomainLimits.MAX_SMALL_COLLECTION_ENTRIES);
        // WebSocket 升级后必须全双工流式传输，不能进入聚合报文处理链。
        if (websocket && !streaming) {
            throw new IllegalArgumentException("websocket routes must be streaming");
        }
        // 流式内容没有可安全完整缓存的有界响应体，因此禁止本地响应缓存。
        if ((streaming || websocket) && responseCacheEnabled) {
            throw new IllegalArgumentException("streaming or websocket routes cannot enable response cache");
        }
    }

    /** 创建关闭流式、WebSocket、缓存与请求体要求的安全默认策略。 */
    public ProtocolPolicy() {
        this(false, false, 0, 0, Set.of(), Set.of(), false, false);
    }

    /** 返回不可修改的请求 Content-Type 白名单。 */
    @Override
    public Set<String> allowedRequestContentTypes() {
        return Set.copyOf(allowedRequestContentTypes);
    }

    /** 返回不可修改的响应转换 Content-Type 白名单。 */
    @Override
    public Set<String> responseTransformContentTypes() {
        return Set.copyOf(responseTransformContentTypes);
    }
}
