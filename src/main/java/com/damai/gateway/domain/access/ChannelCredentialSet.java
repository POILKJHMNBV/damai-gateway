package com.damai.gateway.domain.access;

import com.damai.gateway.domain.DomainValidation;

import java.time.Duration;
import java.time.Instant;

/**
 * 版本化渠道凭证句柄集合；模型仅保存外部秘密引用，绝不保存密钥明文。
 *
 * @param channelId 渠道标识
 * @param version 凭证版本
 * @param status 轮换生命周期状态
 * @param validFrom 凭证生效时间
 * @param validUntil 可选失效时间，必须晚于生效时间
 * @param signatureAlgorithm 签名算法名称，实际使用前仍需经过算法白名单
 * @param verificationKeyReference 验签密钥引用
 * @param encryptionKeyReference 加解密密钥引用
 * @param legacyTokenSecretReference 可选旧协议 Token 秘密引用
 * @param allowedClockSkew 允许的时钟偏差，单位为 Duration
 * @param nonceTtl nonce 防重放占用时长，必须大于零
 */
public record ChannelCredentialSet(
        String channelId,
        CredentialVersion version,
        CredentialStatus status,
        Instant validFrom,
        Instant validUntil,
        String signatureAlgorithm,
        SecretReference verificationKeyReference,
        SecretReference encryptionKeyReference,
        SecretReference legacyTokenSecretReference,
        Duration allowedClockSkew,
        Duration nonceTtl) {

    /** 创建凭证集合并校验时间窗、必需引用和防重放时限。 */
    public ChannelCredentialSet {
        channelId = DomainValidation.requiredText("channelId", channelId);
        if (version == null || status == null || validFrom == null) {
            throw new IllegalArgumentException("credential version, status and validFrom are required");
        }
        // 轮换窗口必须是正向时间区间，否则可能造成凭证永不过期或提前失效。
        if (validUntil != null && !validUntil.isAfter(validFrom)) {
            throw new IllegalArgumentException("validUntil must be after validFrom");
        }
        signatureAlgorithm = DomainValidation.requiredText("signatureAlgorithm", signatureAlgorithm);
        if (verificationKeyReference == null || encryptionKeyReference == null) {
            throw new IllegalArgumentException("verification and encryption key references are required");
        }
        allowedClockSkew = DomainValidation.duration("allowedClockSkew", allowedClockSkew, true);
        nonceTtl = DomainValidation.duration("nonceTtl", nonceTtl, false);
    }

    /**
     * 使用字符串引用创建凭证集合，统一转换为受保护的值对象。
     *
     * @param channelId 渠道标识
     * @param version 凭证版本字符串
     * @param status 凭证状态
     * @param validFrom 生效时间
     * @param validUntil 可选失效时间
     * @param signatureAlgorithm 签名算法
     * @param verificationKeyReference 验签密钥引用字符串
     * @param encryptionKeyReference 加密密钥引用字符串
     * @param legacyTokenSecretReference 可选旧协议秘密引用字符串
     * @param allowedClockSkew 允许时钟偏差
     * @param nonceTtl nonce 有效时长
     */
    public ChannelCredentialSet(
            String channelId,
            String version,
            CredentialStatus status,
            Instant validFrom,
            Instant validUntil,
            String signatureAlgorithm,
            String verificationKeyReference,
            String encryptionKeyReference,
            String legacyTokenSecretReference,
            Duration allowedClockSkew,
            Duration nonceTtl) {
        this(channelId, new CredentialVersion(version), status, validFrom, validUntil, signatureAlgorithm,
                new SecretReference(verificationKeyReference), new SecretReference(encryptionKeyReference),
                legacyTokenSecretReference == null ? null : new SecretReference(legacyTokenSecretReference),
                allowedClockSkew, nonceTtl);
    }

    /** 输出凭证元数据摘要，所有秘密引用均固定脱敏。 */
    @Override
    public String toString() {
        return "ChannelCredentialSet[channelId=" + channelId + ", version=" + version + ", status=" + status
                + ", validFrom=" + validFrom + ", validUntil=" + validUntil + ", signatureAlgorithm="
                + signatureAlgorithm + ", verificationKeyReference=[REDACTED], encryptionKeyReference=[REDACTED],"
                + " legacyTokenSecretReference=[REDACTED], allowedClockSkew=" + allowedClockSkew
                + ", nonceTtl=" + nonceTtl + "]";
    }
}
