package com.damai.gateway.application.port.out;

import java.util.Arrays;
import java.util.Objects;

/**
 * 短生命周期敏感字节材料；只允许防御复制读取，文本表示固定脱敏。
 */
public final class SecretMaterial {

    /** 经过构造复制的敏感字节，仅由本对象持有。 */
    private final byte[] bytes;

    /**
     * 创建敏感材料并复制输入数组，避免调用方后续修改内部状态。
     *
     * @param bytes 非空材料
     * @throws NullPointerException 输入数组为 null
     * @throws IllegalArgumentException 输入数组为空
     */
    public SecretMaterial(byte[] bytes) {
        Objects.requireNonNull(bytes, "bytes must not be null");
        if (bytes.length == 0) {
            throw new IllegalArgumentException("bytes must not be empty");
        }
        this.bytes = bytes.clone();
    }

    /**
     * 返回材料副本；调用方不得把返回数组写入日志或长期缓存。
     *
     * @return 独立的字节数组副本
     */
    public byte[] copy() {
        return bytes.clone();
    }

    /**
     * 返回固定脱敏文本，防止异常、调试输出或日志意外暴露材料。
     *
     * @return 不含材料内容的诊断文本
     */
    @Override
    public String toString() {
        return "SecretMaterial[[REDACTED]]";
    }

    /**
     * 按字节值比较材料，便于端口契约测试且不改变文本脱敏规则。
     *
     * @param other 待比较对象
     * @return 内容相等时为 true
     */
    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof SecretMaterial that)) {
            return false;
        }
        return Arrays.equals(bytes, that.bytes);
    }

    /**
     * 返回材料内容哈希；该哈希仅供值语义使用，不应当替代安全摘要。
     *
     * @return 内容哈希
     */
    @Override
    public int hashCode() {
        return Arrays.hashCode(bytes);
    }
}
