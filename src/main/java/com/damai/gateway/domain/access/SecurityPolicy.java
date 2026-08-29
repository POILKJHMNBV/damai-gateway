package com.damai.gateway.domain.access;

import com.damai.gateway.domain.DomainValidation;
import com.damai.gateway.domain.DomainLimits;

import java.util.Set;

/**
 * 路由显式声明的认证、授权与渠道安全要求，所有安全失败默认拒绝。
 *
 * @param authenticationMode 认证模式
 * @param requiredScopes 必需 Scope 集合
 * @param requiredRoles 必需角色集合
 * @param allowedChannels 允许访问的渠道集合，空集合表示不额外限定
 * @param signatureMode 渠道签名要求
 * @param replayProtection 是否启用 nonce 防重放
 * @param requestEncryptionMode 请求报文加密模式
 * @param responseEncryptionMode 响应报文加密模式
 * @param internalRoute 是否为内部路由
 * @param failureMode 安全组件失败时的处置方式
 */
public record SecurityPolicy(
        AuthenticationMode authenticationMode,
        Set<String> requiredScopes,
        Set<String> requiredRoles,
        Set<String> allowedChannels,
        SignatureMode signatureMode,
        boolean replayProtection,
        EncryptionMode requestEncryptionMode,
        EncryptionMode responseEncryptionMode,
        boolean internalRoute,
        SecurityFailureMode failureMode) {

    /** 创建完整安全策略并防御复制所有权限集合；认证模式没有隐式默认值。 */
    public SecurityPolicy {
        if (authenticationMode == null || signatureMode == null || requestEncryptionMode == null
                || responseEncryptionMode == null || failureMode == null) {
            throw new IllegalArgumentException("security policy enums must not be null");
        }
        requiredScopes = copyTextSet("requiredScopes", requiredScopes);
        requiredRoles = copyTextSet("requiredRoles", requiredRoles);
        allowedChannels = copyTextSet("allowedChannels", allowedChannels);
        DomainValidation.maximumSize(
                "requiredScopes", requiredScopes.size(), DomainLimits.MAX_SMALL_COLLECTION_ENTRIES);
        DomainValidation.maximumSize(
                "requiredRoles", requiredRoles.size(), DomainLimits.MAX_SMALL_COLLECTION_ENTRIES);
        DomainValidation.maximumSize(
                "allowedChannels", allowedChannels.size(), DomainLimits.MAX_SMALL_COLLECTION_ENTRIES);
    }

    /** 复制并规范化策略文本集合，拒绝空白权限或渠道值。 */
    private static Set<String> copyTextSet(String field, Set<String> values) {
        Set<String> copy = DomainValidation.immutableSet(field, values);
        if (copy.stream().anyMatch(value -> value.isBlank())) {
            throw new IllegalArgumentException(field + " must not contain blank values");
        }
        return copy.stream().map(String::trim).collect(java.util.stream.Collectors.toUnmodifiableSet());
    }

    /** 返回不可修改的必需 Scope 集合。 */
    @Override
    public Set<String> requiredScopes() {
        return Set.copyOf(requiredScopes);
    }

    /** 返回不可修改的必需角色集合。 */
    @Override
    public Set<String> requiredRoles() {
        return Set.copyOf(requiredRoles);
    }

    /** 返回不可修改的允许渠道集合。 */
    @Override
    public Set<String> allowedChannels() {
        return Set.copyOf(allowedChannels);
    }
}
