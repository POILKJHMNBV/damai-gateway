package com.damai.gateway.infrastructure.redis;

/**
 * Redis 或本地 LKG 中的持久化记录无法通过结构和 checksum 完整性检查时抛出的异常。
 *
 * <p>损坏数据不能被当作空状态吞掉，否则会把不可信内容误认为未初始化并触发错误激活。</p>
 */
public final class RedisDataIntegrityException extends IllegalStateException {

    /** 创建不包含原始策略正文的完整性异常。 */
    public RedisDataIntegrityException(String message) {
        super(message);
    }

    /** 创建带受控底层原因的完整性异常。 */
    public RedisDataIntegrityException(String message, Throwable cause) {
        super(message, cause);
    }
}
