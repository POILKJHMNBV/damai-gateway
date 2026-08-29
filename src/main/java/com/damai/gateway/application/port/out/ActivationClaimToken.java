package com.damai.gateway.application.port.out;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * 激活 claim 的不透明 fencing token；每次取得或重新取得租约时必须生成新值。
 * 旧 owner 不能仅凭相同幂等键和载荷指纹完成或释放后继 owner 的 claim。
 *
 * @param value 由存储适配器生成的 16～128 字符不透明所有权标识
 */
public record ActivationClaimToken(String value) {

    /** token 仅允许可安全传输的 ASCII 字符，且必须具有足够长度避免意外碰撞。 */
    private static final Pattern TOKEN = Pattern.compile("[A-Za-z0-9._:-]{16,128}");

    /** 创建 fencing token，禁止空白归一化导致两个 owner 被错误视为相同。 */
    public ActivationClaimToken {
        Objects.requireNonNull(value, "claim token must not be null");
        if (!value.equals(value.trim()) || !TOKEN.matcher(value).matches()) {
            throw new IllegalArgumentException("claim token must be 16..128 safe ASCII characters");
        }
    }

    /** 所有权 token 不得进入日志或异常诊断文本。 */
    @Override
    public String toString() {
        return "ActivationClaimToken[REDACTED]";
    }
}
