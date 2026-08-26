package com.damai.gateway.domain.access;

import com.damai.gateway.domain.DomainValidation;

import java.time.Instant;
import java.util.Set;

/**
 * 访问策略评估所需的框架无关请求事实，不包含 {@code ServerWebExchange} 等适配器类型。
 *
 * @param method 规范化后的 HTTP 方法
 * @param normalizedPath 以斜杠开头的规范化路径
 * @param normalizedQuery 规范化查询串，无查询时为空串
 * @param routeId 已解析的稳定路由标识
 * @param channelId 可选渠道标识
 * @param bearerTokenPresent 请求是否携带 Bearer Token
 * @param signatureMetadata 可选签名元数据
 * @param timestamp 签名请求时间戳
 * @param nonce 签名请求随机数
 * @param contentDigest 请求内容摘要
 * @param trustedClientIp 仅由可信代理链解析出的客户端地址
 * @param requestedScopes 本次请求涉及的 Scope 集合
 * @param requestedRoles 本次请求涉及的角色集合
 */
public record AccessRequest(
        String method,
        String normalizedPath,
        String normalizedQuery,
        String routeId,
        String channelId,
        boolean bearerTokenPresent,
        SignatureMetadata signatureMetadata,
        Instant timestamp,
        String nonce,
        String contentDigest,
        String trustedClientIp,
        Set<String> requestedScopes,
        Set<String> requestedRoles) {

    /** 创建并规范化访问请求事实，同时校验签名字段的完整性。 */
    public AccessRequest {
        method = DomainValidation.httpMethod(method);
        normalizedPath = DomainValidation.requiredText("normalizedPath", normalizedPath);
        if (!normalizedPath.startsWith("/")) {
            throw new IllegalArgumentException("normalizedPath must start with '/'");
        }
        normalizedQuery = normalizedQuery == null ? "" : normalizedQuery;
        routeId = DomainValidation.requiredText("routeId", routeId);
        channelId = DomainValidation.optionalText("channelId", channelId);
        nonce = DomainValidation.optionalText("nonce", nonce);
        contentDigest = DomainValidation.optionalText("contentDigest", contentDigest);
        trustedClientIp = DomainValidation.optionalText("trustedClientIp", trustedClientIp);
        requestedScopes = textSet("requestedScopes", requestedScopes);
        requestedRoles = textSet("requestedRoles", requestedRoles);
        // 任一签名信封都必须绑定时间、nonce 与内容摘要，否则无法安全执行防重放和完整性校验。
        if (signatureMetadata != null && (timestamp == null || nonce == null || contentDigest == null)) {
            throw new IllegalArgumentException("signed requests require timestamp, nonce and contentDigest");
        }
    }

    /**
     * 创建不额外声明角色与 Scope 的访问请求事实。
     *
     * @param method HTTP 方法
     * @param normalizedPath 规范化路径
     * @param normalizedQuery 规范化查询串
     * @param routeId 路由标识
     * @param channelId 可选渠道标识
     * @param bearerTokenPresent 是否存在 Bearer Token
     * @param signatureMetadata 可选签名元数据
     * @param timestamp 签名时间戳
     * @param nonce 签名随机数
     * @param contentDigest 内容摘要
     * @param trustedClientIp 可信客户端地址
     */
    public AccessRequest(
            String method,
            String normalizedPath,
            String normalizedQuery,
            String routeId,
            String channelId,
            boolean bearerTokenPresent,
            SignatureMetadata signatureMetadata,
            Instant timestamp,
            String nonce,
            String contentDigest,
            String trustedClientIp) {
        this(method, normalizedPath, normalizedQuery, routeId, channelId, bearerTokenPresent, signatureMetadata,
                timestamp, nonce, contentDigest, trustedClientIp, Set.of(), Set.of());
    }

    /** 复制并规范化文本集合，禁止空白权限项进入策略评估。 */
    private static Set<String> textSet(String field, Set<String> values) {
        Set<String> copy = DomainValidation.immutableSet(field, values);
        if (copy.stream().anyMatch(value -> value.isBlank())) {
            throw new IllegalArgumentException(field + " must not contain blank values");
        }
        return copy.stream().map(String::trim).collect(java.util.stream.Collectors.toUnmodifiableSet());
    }

    /** 返回不可修改的请求 Scope 集合。 */
    @Override
    public Set<String> requestedScopes() {
        return Set.copyOf(requestedScopes);
    }

    /** 返回不可修改的请求角色集合。 */
    @Override
    public Set<String> requestedRoles() {
        return Set.copyOf(requestedRoles);
    }
}
