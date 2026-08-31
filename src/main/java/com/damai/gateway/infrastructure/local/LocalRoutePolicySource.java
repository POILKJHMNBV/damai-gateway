package com.damai.gateway.infrastructure.local;

import com.damai.gateway.application.port.in.routing.RoutePolicyCandidate;
import com.damai.gateway.application.port.in.routing.RoutePolicySourceEvent;
import com.damai.gateway.application.port.in.routing.RoutePolicySourceEventStatus;
import com.damai.gateway.application.port.out.RoutePolicySource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.SmartLifecycle;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * classpath/file 静态路由策略来源适配器。
 *
 * <p>本类只承担运维配置提供的只读灾备 raw JSON 输入边界：资源读取发生在应用生命周期或
 * 显式重载阶段，保存的内容仍是不可信原文，随后只通过 {@link RoutePolicySourceEvent} 交给
 * 入站协调层。它不构造领域对象、不调用发布用例、不保存 runtime snapshot，也不写入幂等或
 * 持久化 LKG。默认资源路径与 T028 的持久化 LKG 镜像保持独立。</p>
 */
@ConditionalOnProperty(name = "damai.gateway.route-policy.local.enabled", havingValue = "true")
@Component
public final class LocalRoutePolicySource implements RoutePolicySource, SmartLifecycle {

    /** 静态灾备资源的默认路径；该路径不是 T028 的持久化 LKG 路径。 */
    public static final String DEFAULT_LOCATION = "classpath:/route-policy/static-disaster-recovery.json";

    /** 原始策略候选的最大 UTF-8 字节数，与公共候选边界保持一致。 */
    public static final int MAX_RAW_JSON_UTF8_BYTES = RoutePolicyCandidate.MAX_UTF8_BYTES;

    /** 分块读取大小，保证超限文件不会被完整载入内存。 */
    private static final int READ_BUFFER_BYTES = 8192;

    private static final Logger LOGGER = LoggerFactory.getLogger(LocalRoutePolicySource.class);

    /** Spring 资源定位器；只在启动/显式重载时访问 classpath 或本地文件。 */
    private final ResourceLoader resourceLoader = new DefaultResourceLoader();

    /** 事件交接边界；消费者异常不得回滚已经保存的 source 值。 */
    private final ApplicationEventPublisher eventPublisher;

    /** 稳定且不包含文件内容的来源标识，供事件消费者区分来源。 */
    private final String sourceId;

    /** 当前可切换的 classpath/file 资源定位；切换不改变 sourceId 或事件序号。 */
    private final AtomicReference<String> location;

    /** 最近一次接受的有界 raw JSON；没有可用值时为 null。 */
    private final AtomicReference<String> latestRawJson = new AtomicReference<>();

    /** 进程内事件序号；只表达本 source 的到达顺序，不代表持久化 revision。 */
    private final AtomicLong eventSequence = new AtomicLong();

    /** source 生命周期状态；静态文件失败后仍保持可重载。 */
    private final AtomicBoolean running = new AtomicBoolean();

    /**
     * 创建由 Spring 管理、也可由测试注入的静态 source；测试可以使用 file: 临时文件而不触碰外部基础设施。
     *
     * @param sourceId 稳定、非敏感的来源标识
     * @param location classpath:/ 或 file: 资源定位
     * @param eventPublisher 有界 raw source 事件发布器
     */
    @Autowired
    LocalRoutePolicySource(
            @Value("${damai.gateway.route-policy.local.source-id:local-static-disaster-recovery}") String sourceId,
            @Value("${damai.gateway.route-policy.local.location:" + DEFAULT_LOCATION + "}") String location,
            ApplicationEventPublisher eventPublisher) {
        this.sourceId = requireSourceId(sourceId);
        this.location = new AtomicReference<>(requireLocation(location));
        this.eventPublisher = Objects.requireNonNull(eventPublisher, "eventPublisher must not be null");
    }

    /**
     * 返回最近一次保存的有界原文；不触发文件读取、字符解码或 JSON 解析。
     *
     * @return 当前 raw JSON；尚未接受或当前为空时返回 empty
     */
    @Override
    public CompletionStage<Optional<String>> loadLatest() {
        return CompletableFuture.completedFuture(Optional.ofNullable(latestRawJson.get()));
    }

    /**
     * 启动时读取静态灾备资源并发布一次来源事件；读取失败只报告状态，不伪造候选。
     */
    @Override
    public synchronized void start() {
        if (running.compareAndSet(false, true)) {
            reload();
        }
    }

    /**
     * 生命周期停止不清除已保存原文，便于故障协调读取最后一个有界 source 值。
     *
     * @param callback Spring 生命周期完成回调
     */
    @Override
    public synchronized void stop(Runnable callback) {
        stop();
        callback.run();
    }

    /** 停止 source；不涉及任何持久化清理。 */
    @Override
    public synchronized void stop() {
        running.set(false);
    }

    /** 静态 source 随应用自动启动。 */
    @Override
    public boolean isAutoStartup() {
        return true;
    }

    /** 使用默认生命周期阶段，不与 T028 的存储恢复建立顺序耦合。 */
    @Override
    public int getPhase() {
        return 0;
    }

    /** 返回 source 是否处于可接受显式重载的运行状态。 */
    @Override
    public boolean isRunning() {
        return running.get();
    }

    /**
     * 重新读取当前 classpath/file 资源；相同内容也会产生新事件，以保留到达顺序语义。
     */
    synchronized void reload() {
        ReadResult result = readResource(location.get());
        switch (result.status()) {
            case AVAILABLE -> acceptRawJson(result.rawJson());
            case REJECTED -> publishWithoutCandidate(RoutePolicySourceEventStatus.REJECTED);
            case UNAVAILABLE -> publishWithoutCandidate(RoutePolicySourceEventStatus.UNAVAILABLE);
        }
    }

    /**
     * 切换静态输入位置并立即读取；位置切换仍使用同一个稳定 sourceId 和进程内序号。
     *
     * @param nextLocation 新的 classpath:/ 或 file: 资源定位
     */
    synchronized void switchLocation(String nextLocation) {
        location.set(requireLocation(nextLocation));
        reload();
    }

    /** 保存合法 UTF-8 原文后再创建候选并发布 AVAILABLE 事件。 */
    private void acceptRawJson(String rawJson) {
        if (rawJson == null || rawJson.isBlank()) {
            latestRawJson.set(null);
            publishWithoutCandidate(RoutePolicySourceEventStatus.EMPTY);
            return;
        }
        latestRawJson.set(rawJson);
        // 先保存 latest 再发布事件，消费者失败时仍可读取同一个已接受原文。
        publishEvent(RoutePolicySourceEvent.available(
                sourceId, nextSequence(), new RoutePolicyCandidate(rawJson)));
    }

    /** 发布不带候选的空、拒绝或不可用状态。 */
    private void publishWithoutCandidate(RoutePolicySourceEventStatus status) {
        publishEvent(RoutePolicySourceEvent.withoutCandidate(sourceId, nextSequence(), status));
    }

    /** 隔离事件消费者异常，避免它撤销 latest 或破坏静态 source 生命周期。 */
    private void publishEvent(RoutePolicySourceEvent event) {
        try {
            eventPublisher.publishEvent(event);
        } catch (RuntimeException exception) {
            LOGGER.warn("Local route-policy source event delivery failed");
        }
    }

    /**
     * 读取资源时只保留最大边界内的字节，并用 REPORT 模式拒绝 malformed UTF-8。
     * 超限、编码错误和 I/O 故障分别转换为受控 source 状态，且绝不把部分内容作为候选发布。
     */
    private ReadResult readResource(String resourceLocation) {
        Resource resource = resourceLoader.getResource(resourceLocation);
        try (InputStream input = resource.getInputStream()) {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream(READ_BUFFER_BYTES);
            byte[] buffer = new byte[READ_BUFFER_BYTES];
            int total = 0;
            int read;
            while ((read = input.read(buffer)) != -1) {
                if (read == 0) {
                    continue;
                }
                if (read > MAX_RAW_JSON_UTF8_BYTES - total) {
                    return ReadResult.rejected();
                }
                bytes.write(buffer, 0, read);
                total += read;
            }
            try {
                String rawJson = StandardCharsets.UTF_8.newDecoder()
                        .onMalformedInput(CodingErrorAction.REPORT)
                        .onUnmappableCharacter(CodingErrorAction.REPORT)
                        .decode(ByteBuffer.wrap(bytes.toByteArray()))
                        .toString();
                return ReadResult.available(rawJson);
            } catch (CharacterCodingException exception) {
                return ReadResult.rejected();
            }
        } catch (IOException exception) {
            LOGGER.warn("Local route-policy source is unavailable");
            return ReadResult.unavailable();
        }
    }

    /** 生成严格递增且不会从 Long.MAX_VALUE 回绕为负数的进程内序号。 */
    private long nextSequence() {
        return eventSequence.updateAndGet(current -> {
            if (current == Long.MAX_VALUE) {
                throw new IllegalStateException("local source event sequence exhausted");
            }
            return current + 1;
        });
    }

    /** 校验来源标识长度，避免把任意路径或敏感配置带入事件。 */
    private static String requireSourceId(String value) {
        Objects.requireNonNull(value, "sourceId must not be null");
        String normalized = value.trim();
        if (normalized.isEmpty() || normalized.length() > 256) {
            throw new IllegalArgumentException("sourceId length must be between 1 and 256");
        }
        return normalized;
    }

    /** 仅允许明确的 classpath/file 输入，防止静态 source 变成任意远程读取器。 */
    private static String requireLocation(String value) {
        Objects.requireNonNull(value, "location must not be null");
        String normalized = value.trim();
        if (normalized.isEmpty()
                || !(normalized.startsWith("classpath:") || normalized.startsWith("file:"))) {
            throw new IllegalArgumentException("location must use classpath: or file:");
        }
        return normalized;
    }

    /** 读取结果的内部状态，不暴露给应用或领域边界。 */
    private record ReadResult(Status status, String rawJson) {

        private ReadResult {
            Objects.requireNonNull(status, "status must not be null");
            if (status == Status.AVAILABLE) {
                Objects.requireNonNull(rawJson, "available rawJson must not be null");
            }
        }

        private static ReadResult available(String rawJson) {
            return new ReadResult(Status.AVAILABLE, rawJson);
        }

        private static ReadResult rejected() {
            return new ReadResult(Status.REJECTED, null);
        }

        private static ReadResult unavailable() {
            return new ReadResult(Status.UNAVAILABLE, null);
        }
    }

    /** 静态资源读取状态到框架无关 source event 状态的有限映射。 */
    private enum Status {
        AVAILABLE,
        REJECTED,
        UNAVAILABLE
    }
}
