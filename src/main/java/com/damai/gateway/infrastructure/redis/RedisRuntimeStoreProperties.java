package com.damai.gateway.infrastructure.redis;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * Redis 运行时持久化 adapter 的有限配置。
 *
 * <p>该配置只描述存储边界，不包含发布校验、版本准入或运行时快照切换规则；Redis
 * 仍是集群共享权威，本地路径仅用于启动灾备镜像。</p>
 */
@ConfigurationProperties(prefix = "damai.gateway.runtime-store")
public class RedisRuntimeStoreProperties {

    /** 是否在当前 profile 注册真实 Redis adapter。普通 local/test 构建默认关闭。 */
    private boolean enabled;
    /** Redis key 前缀，必须稳定且不包含客户端可控文本。 */
    private String keyPrefix = "damai:gateway:runtime:v1";
    /** T028 专属的本地 LKG 镜像路径，不得与 T027 静态 source 路径相同。 */
    private Path lkgMirrorPath = Paths.get("data", "damai-gateway", "runtime-lkg.json");
    /** Redis 乐观并发冲突的最大重试次数，防止争用时形成无界循环。 */
    private int maxCommitRetries = 3;

    /** 读取 adapter 开关。 */
    public boolean isEnabled() {
        return enabled;
    }

    /** 设置 adapter 开关。 */
    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    /** 读取稳定 key 前缀。 */
    public String getKeyPrefix() {
        return keyPrefix;
    }

    /** 设置稳定 key 前缀。 */
    public void setKeyPrefix(String keyPrefix) {
        this.keyPrefix = keyPrefix;
    }

    /** 读取独立 LKG 镜像路径。 */
    public Path getLkgMirrorPath() {
        return lkgMirrorPath;
    }

    /** 设置独立 LKG 镜像路径。 */
    public void setLkgMirrorPath(Path lkgMirrorPath) {
        this.lkgMirrorPath = lkgMirrorPath;
    }

    /** 读取有界并发重试次数。 */
    public int getMaxCommitRetries() {
        return maxCommitRetries;
    }

    /** 设置有界并发重试次数。 */
    public void setMaxCommitRetries(int maxCommitRetries) {
        this.maxCommitRetries = maxCommitRetries;
    }
}
