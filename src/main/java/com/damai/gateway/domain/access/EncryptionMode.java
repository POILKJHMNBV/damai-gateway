package com.damai.gateway.domain.access;

/** 路由请求或响应采用的报文加密协议。 */
public enum EncryptionMode {
    /** 不进行报文加解密。 */
    NONE,
    /** 仅为指定兼容路由保留的旧版协议。 */
    LEGACY_V1,
    /** 使用 AES-GCM 与密钥封装的新混合加密协议。 */
    HYBRID_V2
}
