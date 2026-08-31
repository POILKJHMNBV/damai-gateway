package com.damai.gateway.infrastructure.redis;

import com.damai.gateway.application.port.out.PolicyActivationIdempotencyStore;
import com.damai.gateway.application.port.out.RuntimeSnapshotStore;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;

/**
 * 真实 Redis adapter 的 Spring 装配边界。
 *
 * <p>只有显式启用 runtime-store 时才注册 bean；local/test profile 因而不会在普通 verify 中
 * 连接外部基础设施。两个端口共享同一 namespace，但各自通过脚本维护独立状态。</p>
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(RedisRuntimeStoreProperties.class)
@ConditionalOnProperty(prefix = "damai.gateway.runtime-store", name = "enabled", havingValue = "true")
public class RedisRuntimeStoreConfiguration {

    /** 注册 Redis 权威运行时快照存储。 */
    @Bean
    public RuntimeSnapshotStore runtimeSnapshotStore(ReactiveStringRedisTemplate redis, ObjectMapper mapper,
                                                     RedisRuntimeStoreProperties properties) {
        return new RedisRuntimeSnapshotStore(redis, mapper, properties);
    }

    /** 注册 Redis 权威激活幂等存储。 */
    @Bean
    public PolicyActivationIdempotencyStore policyActivationIdempotencyStore(
            ReactiveStringRedisTemplate redis, ObjectMapper mapper, RedisRuntimeStoreProperties properties) {
        return new RedisPolicyActivationIdempotencyStore(redis, mapper, properties);
    }
}
