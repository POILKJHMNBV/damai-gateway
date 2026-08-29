package com.damai.gateway.domain.audit;

import com.damai.gateway.domain.DomainValidation;

import java.util.regex.Pattern;

/**
 * 使用轮换 HMAC-SHA-256 生成的审计伪名标识；只携带密钥版本和摘要，不携带原始主体或地址。
 * 相同密钥版本下可进行受控关联，轮换后不会把旧密钥或明文带入事件。
 *
 * @param keyVersion HMAC 密钥版本，1～32 个安全标识字符
 * @param digest 小写 64 位 HMAC-SHA-256 摘要
 */
public record PseudonymousIdentifier(String keyVersion, String digest) {

    /** 密钥版本只允许低风险标识字符，防止把地址、路径或日志控制字符作为版本。 */
    private static final Pattern KEY_VERSION = Pattern.compile("[A-Za-z0-9._-]{1,32}");

    /** 创建可轮换伪名并校验版本和摘要格式。 */
    public PseudonymousIdentifier {
        keyVersion = DomainValidation.requiredText("keyVersion", keyVersion);
        if (!KEY_VERSION.matcher(keyVersion).matches()) {
            throw new IllegalArgumentException("keyVersion must use safe identifier characters");
        }
        digest = DomainValidation.sha256Checksum(digest);
    }

    /** 伪名仍属于可关联数据，诊断文本不得输出版本或摘要。 */
    @Override
    public String toString() {
        return "PseudonymousIdentifier[REDACTED]";
    }
}
