package com.damai.gateway.application.port.in.routing;

/**
 * 配置激活操作的幂等标识；只保存有限长度文本，诊断输出固定脱敏。
 *
 * @param value 幂等标识，长度 8～128
 */
public record IdempotencyKey(String value) {

    /** 创建并校验幂等标识长度。 */
    public IdempotencyKey {
        if (value == null) {
            throw new IllegalArgumentException("value must not be null");
        }
        value = value.trim();
        if (value.length() < 8 || value.length() > 128) {
            throw new IllegalArgumentException("idempotency key length must be 8..128");
        }
    }

    /** 返回不暴露原始标识的诊断文本。 */
    @Override
    public String toString() {
        return "IdempotencyKey[[REDACTED]]";
    }
}
