package com.damai.gateway.domain.access;

import com.damai.gateway.domain.DomainValidation;

/**
 * 渠道签名信封元数据；签名原值只能用于校验，不得出现在日志文本中。
 *
 * @param algorithm 客户端声明且需经过服务端白名单校验的签名算法
 * @param signatureValue 待验证的签名值
 * @param keyVersion 本次签名使用的渠道密钥版本
 */
public record SignatureMetadata(String algorithm, String signatureValue, String keyVersion) {

    /** 创建完整签名元数据，缺少任一组成部分均拒绝。 */
    public SignatureMetadata {
        algorithm = DomainValidation.requiredText("algorithm", algorithm);
        signatureValue = DomainValidation.requiredText("signatureValue", signatureValue);
        keyVersion = DomainValidation.requiredText("keyVersion", keyVersion);
    }

    /** 输出可诊断的算法和版本，同时固定遮盖签名原值。 */
    @Override
    public String toString() {
        return "SignatureMetadata[algorithm=" + algorithm + ", signatureValue=[REDACTED], keyVersion="
                + keyVersion + "]";
    }
}
