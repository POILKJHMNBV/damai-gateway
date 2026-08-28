package com.damai.gateway.domain.access;

import com.damai.gateway.domain.DomainValidation;

import java.time.Instant;
import java.util.Set;

/**
 * 认证成功后的可信身份事实；Token 标识仅供内部关联，文本输出时始终脱敏。
 *
 * @param subject 身份提供方中的稳定主体标识
 * @param userId 可选业务用户标识
 * @param channelId 可选渠道标识
 * @param tenantId 可选租户标识
 * @param roles 已验证角色集合
 * @param scopes 已验证 Scope 集合
 * @param authenticationMethod 实际通过的认证方式，不能为 PUBLIC
 * @param tokenId 可选 Token 标识，仅用于关联和吊销检查
 * @param expiresAt 身份失效时间
 */
public record AuthenticatedPrincipal(
        String subject,
        String userId,
        String channelId,
        String tenantId,
        Set<String> roles,
        Set<String> scopes,
        AuthenticationMode authenticationMethod,
        String tokenId,
        Instant expiresAt) {

    /** 创建可信身份并校验认证来源、有效期及权限集合。 */
    public AuthenticatedPrincipal {
        subject = DomainValidation.requiredText("subject", subject);
        userId = DomainValidation.optionalText("userId", userId);
        channelId = DomainValidation.optionalText("channelId", channelId);
        tenantId = DomainValidation.optionalText("tenantId", tenantId);
        roles = textSet("roles", roles);
        scopes = textSet("scopes", scopes);
        // PUBLIC 表示路由策略而非认证方式，不能伪装成已认证身份。
        if (authenticationMethod == null || authenticationMethod == AuthenticationMode.PUBLIC) {
            throw new IllegalArgumentException("authenticated principal requires an authentication method");
        }
        tokenId = DomainValidation.optionalText("tokenId", tokenId);
        if (expiresAt == null) {
            throw new IllegalArgumentException("expiresAt must not be null");
        }
    }

    /** 输出不含主体、用户、租户、角色或 Scope 的诊断摘要，避免日志形成身份画像。 */
    @Override
    public String toString() {
        return "AuthenticatedPrincipal[authenticated=true, authenticationMethod=" + authenticationMethod
                + ", hasUserId=" + (userId != null) + ", hasChannelId=" + (channelId != null)
                + ", hasTenantId=" + (tenantId != null) + ", roleCount=" + roles.size()
                + ", scopeCount=" + scopes.size() + ", hasTokenId=" + (tokenId != null)
                + ", expiresAt=" + expiresAt + "]";
    }

    /** 复制并规范化权限文本集合，阻止空白权限值进入授权判断。 */
    private static Set<String> textSet(String field, Set<String> values) {
        Set<String> copy = DomainValidation.immutableSet(field, values);
        if (copy.stream().anyMatch(value -> value.isBlank())) {
            throw new IllegalArgumentException(field + " must not contain blank values");
        }
        return copy.stream().map(String::trim).collect(java.util.stream.Collectors.toUnmodifiableSet());
    }

    /** 返回不可修改的角色集合。 */
    @Override
    public Set<String> roles() {
        return Set.copyOf(roles);
    }

    /** 返回不可修改的 Scope 集合。 */
    @Override
    public Set<String> scopes() {
        return Set.copyOf(scopes);
    }
}
