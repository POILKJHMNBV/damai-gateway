package com.damai.gateway.application.port.out;

import java.util.Arrays;
import java.util.Objects;

/**
 * 短生命周期敏感字节材料；支持显式销毁和 try-with-resources，文本表示固定脱敏。
 */
public final class SecretMaterial implements AutoCloseable {

    /** 经过构造复制的敏感字节，仅由本对象持有。 */
    private final byte[] bytes;
    /** 销毁状态与字节清零在同一对象锁内维护，防止关闭和读取并发交错。 */
    private boolean destroyed;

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
     * 返回材料副本；对象销毁后禁止读取，调用方不得把返回数组写入日志或长期缓存。
     *
     * @return 独立的字节数组副本
     */
    public synchronized byte[] copy() {
        ensureUsable();
        return bytes.clone();
    }

    /**
     * 立即清零内部字节并标记材料不可再用；重复调用安全且无副作用。
     */
    public synchronized void destroy() {
        if (!destroyed) {
            Arrays.fill(bytes, (byte) 0);
            destroyed = true;
        }
    }

    /**
     * 关闭敏感材料以接入 try-with-resources 生命周期。
     */
    @Override
    public void close() {
        destroy();
    }

    /**
     * 返回材料是否已经完成清零并进入不可读状态。
     *
     * @return 已销毁返回 true
     */
    public synchronized boolean isDestroyed() {
        return destroyed;
    }

    /** 校验材料仍处于可用生命周期。 */
    private void ensureUsable() {
        if (destroyed) {
            throw new IllegalStateException("secret material has been destroyed");
        }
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
}
