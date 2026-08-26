package com.damai.gateway.domain.access;

/** 渠道凭证在轮换生命周期中的状态。 */
public enum CredentialStatus {
    /** 当前生效并优先使用的凭证。 */
    ACTIVE,
    /** 仅在轮换宽限期内兼容接受的旧凭证。 */
    GRACE,
    /** 已吊销且不得再用于任何验证或加解密的凭证。 */
    REVOKED
}
