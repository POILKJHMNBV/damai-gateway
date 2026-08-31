package com.damai.gateway.infrastructure.redis;

/** Redis 有界保留容量耗尽时的安全拒绝异常；不会静默驱逐处理中状态。 */
public final class RedisCapacityException extends IllegalStateException {

    /** 创建容量拒绝异常。 */
    public RedisCapacityException(String message) {
        super(message);
    }
}
