package com.damai.gateway.domain.access;

import com.damai.gateway.domain.DomainValidation;

import java.util.Map;

/**
 * 不可变的访问控制结果，使用稳定决策码并仅携带显式批准的安全审计属性。
 *
 * @param allowed 是否允许请求继续
 * @param decisionCode 供客户端、指标与审计关联的稳定决策码
 * @param httpStatus 与决策语义一致的 HTTP 状态码
 * @param principal 放行时的可信身份；拒绝时必须为空
 * @param auditAttributes 可安全进入审计链路的属性
 */
public record AccessDecision(
        boolean allowed,
        String decisionCode,
        int httpStatus,
        AuthenticatedPrincipal principal,
        Map<String, String> auditAttributes) {

    /** 访问决定允许携带的低基数、安全审计属性键。 */
    private static final java.util.Set<String> SAFE_AUDIT_ATTRIBUTE_KEYS = java.util.Set.of(
            "authenticationMode", "legacyMode", "policyId", "reasonCategory", "routeClass");

    /** 创建访问结果，并保证放行/拒绝语义与状态码、身份载荷一致。 */
    public AccessDecision {
        decisionCode = DomainValidation.requiredText("decisionCode", decisionCode);
        httpStatus = DomainValidation.statusCode("httpStatus", httpStatus);
        // 成功决定只能使用 2xx，避免客户端把安全拒绝误判为成功响应。
        if (allowed && (httpStatus < 200 || httpStatus > 299)) {
            throw new IllegalArgumentException("allowed decision must use a 2xx status");
        }
        if (!allowed && httpStatus < 400) {
            throw new IllegalArgumentException("denied decision must use a 4xx or 5xx status");
        }
        if (!allowed && principal != null) {
            throw new IllegalArgumentException("denied decision must not carry a principal");
        }
        // 未批准的任意属性可能承载 Token 或个人数据，因此拒绝而不是猜测性脱敏。
        auditAttributes = DomainValidation.validatedSafeAttributes(
                "auditAttributes", auditAttributes, SAFE_AUDIT_ATTRIBUTE_KEYS);
    }

    /**
     * 创建允许访问的结果。
     *
     * @param status 2xx HTTP 状态码
     * @param principal 已验证的可信身份
     * @param attributes 安全审计属性
     * @return 允许访问的不可变结果
     */
    public static AccessDecision allow(int status, AuthenticatedPrincipal principal, Map<String, String> attributes) {
        return new AccessDecision(true, "ALLOW", status, principal, attributes);
    }

    /**
     * 创建拒绝访问的结果。
     *
     * @param code 稳定拒绝码
     * @param status 4xx 或 5xx HTTP 状态码
     * @param attributes 安全审计属性
     * @return 不携带身份的拒绝结果
     */
    public static AccessDecision deny(String code, int status, Map<String, String> attributes) {
        return new AccessDecision(false, code, status, null, attributes);
    }

    /** 返回不可修改的审计属性副本。 */
    @Override
    public Map<String, String> auditAttributes() {
        return Map.copyOf(auditAttributes);
    }

    /** 输出不含决策码、身份或权限属性的诊断摘要，避免拒绝原因形成权限画像。 */
    @Override
    public String toString() {
        return "AccessDecision[allowed=" + allowed + ", httpStatus=" + httpStatus
                + ", principalPresent=" + (principal != null) + ", auditAttributeCount="
                + auditAttributes.size() + "]";
    }
}
