package com.damai.gateway.infrastructure.nacos;

import com.alibaba.cloud.nacos.NacosConfigManager;
import com.alibaba.nacos.api.config.ConfigService;
import com.alibaba.nacos.api.config.listener.Listener;
import com.alibaba.nacos.api.exception.NacosException;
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
import org.springframework.stereotype.Component;

import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Nacos 路由策略原文来源适配器。
 *
 * <p>本类的边界是“配置中心原文 → 有界 raw JSON”：只保存 Nacos 返回的原始字符串，
 * 不解析 JSON、不构造领域对象、不调用发布用例，也不触碰运行时快照。版本顺序和所有
 * 安全语义必须由后续完整校验与发布管线决定。</p>
 *
 * <p>初始读取和监听注册由 Spring Cloud Alibaba 的 ConfigService 完成；它只在
 * Spring 生命周期启动阶段调用，不能被请求路径使用。请求侧的 {@link #loadLatest()}
 * 仅读取内存中的有界值。</p>
 */
@ConditionalOnProperty(name = "spring.cloud.nacos.config.enabled", havingValue = "true", matchIfMissing = true)
@Component
public final class NacosRoutePolicySource implements RoutePolicySource, SmartLifecycle {

    /** 默认的路由策略 Nacos dataId；具体部署可通过配置覆盖。 */
    public static final String DEFAULT_DATA_ID = "damai-gateway-route-policy.json";

    /** 默认的 Nacos 配置分组。 */
    public static final String DEFAULT_GROUP = "DEFAULT_GROUP";

    /** 原始策略 JSON 的最大 UTF-8 字节数，与 RoutePolicyCandidate 的边界一致。 */
    public static final int MAX_RAW_JSON_UTF8_BYTES = RoutePolicyCandidate.MAX_UTF8_BYTES;

    private static final Logger LOGGER = LoggerFactory.getLogger(NacosRoutePolicySource.class);

    /** Nacos 原生配置服务；仅用于启动时读取和监听，不在请求路径调用。 */
    private final ConfigService configService;

    /** Nacos 配置 dataId；它是定位配置的元数据，不是 raw JSON 内容。 */
    private final String dataId;

    /** Nacos 配置分组；它是定位配置的元数据，不是 raw JSON 内容。 */
    private final String group;

    /** Nacos 长轮询超时时间，单位毫秒；必须为正数。 */
    private final long timeoutMillis;

    /** 只发布框架无关的有界 source 事件，不直接调用任何应用用例。 */
    private final ApplicationEventPublisher eventPublisher;

    /** 供后续入站 adapter 识别来源的非敏感稳定标识。 */
    private final String sourceId;

    /** 当前进程内的 source 事件到达序号；不参与版本或持久化顺序判定。 */
    private final AtomicLong eventSequence = new AtomicLong();

    /** 最近一次有界原文；空引用表示当前没有可用配置。 */
    private final AtomicReference<String> latestRawJson = new AtomicReference<>();

    /** 生命周期状态，避免重复注册 Nacos listener。 */
    private final AtomicBoolean running = new AtomicBoolean();

    /** listener 是否已经成功注册，用于停止时精确解除注册。 */
    private final AtomicBoolean listenerRegistered = new AtomicBoolean();

    /** 固定 listener 实例，注册和移除必须使用同一对象。 */
    private final Listener listener = new RawJsonListener();

    /**
     * 创建由 Spring Cloud Alibaba 管理的 Nacos source。
     *
     * @param configManager 当前基线提供的 Nacos 配置管理器
     * @param dataId Nacos 路由策略 dataId
     * @param group Nacos 路由策略分组
     * @param timeoutMillis Nacos 初始读取/长轮询超时时间，单位毫秒
     */
    @Autowired
    NacosRoutePolicySource(
            NacosConfigManager configManager,
            @Value("${damai.gateway.route-policy.nacos.data-id:damai-gateway-route-policy.json}") String dataId,
            @Value("${damai.gateway.route-policy.nacos.group:${spring.cloud.nacos.config.group:DEFAULT_GROUP}}") String group,
            @Value("${spring.cloud.nacos.config.timeout:3000}") long timeoutMillis,
            ApplicationEventPublisher eventPublisher) {
        this(configManager.getConfigService(), dataId, group, timeoutMillis, eventPublisher);
    }

    /**
     * 创建使用指定 ConfigService 的 source；测试使用 fake ConfigService，生产仍由 Spring 注入。
     *
     * @param configService Nacos 配置服务
     * @param dataId Nacos 配置 dataId
     * @param group Nacos 配置分组
     * @param timeoutMillis 初始读取/监听注册超时时间，单位毫秒
     */
    NacosRoutePolicySource(ConfigService configService, String dataId, String group, long timeoutMillis) {
        this(configService, dataId, group, timeoutMillis, event -> {});
    }

    /**
     * 创建带 source 事件发布器的实例；用于生产 wiring 和事件顺序测试。
     *
     * @param configService Nacos 配置服务
     * @param dataId Nacos 路由策略 dataId
     * @param group Nacos 路由策略分组
     * @param timeoutMillis 初始读取/监听注册超时时间，单位毫秒
     * @param eventPublisher 有界 raw source 事件发布器
     */
    NacosRoutePolicySource(
            ConfigService configService,
            String dataId,
            String group,
            long timeoutMillis,
            ApplicationEventPublisher eventPublisher) {
        this.configService = requireConfigService(configService);
        this.dataId = requireText(dataId, "dataId");
        this.group = requireText(group, "group");
        if (timeoutMillis <= 0) {
            throw new IllegalArgumentException("timeoutMillis must be positive");
        }
        this.timeoutMillis = timeoutMillis;
        this.eventPublisher = Objects.requireNonNull(eventPublisher, "eventPublisher must not be null");
        this.sourceId = requireSourceId("nacos:" + this.group + ":" + this.dataId);
    }

    /**
     * 返回最近一次有界原文；该方法不触发 Nacos 网络访问，也不执行 JSON 解析。
     *
     * @return 当前 raw JSON；尚未加载或远端为空时返回 empty
     */
    @Override
    public CompletionStage<Optional<String>> loadLatest() {
        return CompletableFuture.completedFuture(Optional.ofNullable(latestRawJson.get()));
    }

    /**
     * 在 Spring 生命周期启动阶段用 config import 对应的 Nacos client 完成初始读取和监听注册。
     * Nacos 原生调用可能等待网络，但此处不是请求路径；读取结果仍必须经过本类的原文边界。
     */
    @Override
    public synchronized void start() {
        if (!running.compareAndSet(false, true)) {
            return;
        }
        try {
            // getConfigAndSignListener 将初始快照与后续变更绑定，避免首次读取和注册之间出现空窗。
            String initialRawJson = configService.getConfigAndSignListener(dataId, group, timeoutMillis, listener);
            listenerRegistered.set(true);
            acceptRawJson(initialRawJson);
        } catch (NacosException exception) {
            // source 故障不制造候选；后续入站协调负责保留当前快照并记录观测结果。
            listenerRegistered.set(false);
            running.set(false);
            publishWithoutCandidate(RoutePolicySourceEventStatus.UNAVAILABLE);
            LOGGER.warn("Nacos route-policy source is unavailable; no raw JSON was published");
        }
    }

    /**
     * 停止时解除同一个 Nacos listener，避免上下文重启后出现重复更新。
     *
     * @param callback Spring 生命周期完成回调
     */
    @Override
    public synchronized void stop(Runnable callback) {
        stop();
        callback.run();
    }

    /**
     * 停止 source 并解除 listener；不会清除最近原文，便于失败期间继续提供最后一个有界来源值。
     */
    @Override
    public synchronized void stop() {
        if (!running.compareAndSet(true, false)) {
            return;
        }
        if (listenerRegistered.compareAndSet(true, false)) {
            configService.removeListener(dataId, group, listener);
        }
    }

    /** 生命周期自动启动，使 source 的初始读取与 config import 处在应用启动阶段。 */
    @Override
    public boolean isAutoStartup() {
        return true;
    }

    /** source 不依赖其他自定义生命周期组件，使用默认阶段。 */
    @Override
    public int getPhase() {
        return 0;
    }

    /** 返回 source 是否已启动并可能接收 Nacos 更新。 */
    @Override
    public boolean isRunning() {
        return running.get();
    }

    /**
     * 接受一次 Nacos 原文更新。
     *
     * <p>空白文档表示远端没有当前配置，清空 source；超限或非法 Unicode 文档被丢弃并保留
     * 上一个有界值。JSON 语法（包括重复键、乱序字段和非法 JSON）故意不在这里判断，确保
     * 所有非空 raw JSON 只能作为不可信候选进入后续完整校验管线。</p>
     *
     * @param rawJson Nacos 返回的原始配置文本
     */
    private synchronized void acceptRawJson(String rawJson) {
        if (rawJson == null || rawJson.isBlank()) {
            latestRawJson.set(null);
            publishWithoutCandidate(RoutePolicySourceEventStatus.EMPTY);
            return;
        }
        if (!isBoundedUtf8(rawJson)) {
            publishWithoutCandidate(RoutePolicySourceEventStatus.REJECTED);
            LOGGER.warn("Nacos route-policy source rejected an over-limit raw JSON update");
            return;
        }
        // listener 回调没有版本号；source 只保留回调到达顺序，绝不猜测 SemVer 或重排 JSON。
        latestRawJson.set(rawJson);
        // 必须先保存 latest 再发事件，使后续 T029 无需依赖具体 Nacos adapter 即可读取一致候选。
        publishEvent(RoutePolicySourceEvent.available(
                sourceId, eventSequence.incrementAndGet(), new RoutePolicyCandidate(rawJson)));
    }

    /** 发布不携带候选的来源状态，供后续入站协调记录失败且保留旧快照。 */
    private void publishWithoutCandidate(RoutePolicySourceEventStatus status) {
        publishEvent(RoutePolicySourceEvent.withoutCandidate(
                sourceId, eventSequence.incrementAndGet(), status));
    }

    /**
     * 发布来源事件且隔离消费者异常；事件交接失败不能撤销已经接受的 source 状态或打断 Nacos listener。
     */
    private void publishEvent(RoutePolicySourceEvent event) {
        try {
            eventPublisher.publishEvent(event);
        } catch (RuntimeException exception) {
            LOGGER.warn("Nacos route-policy source event delivery failed");
        }
    }

    /**
     * 使用字符扫描计算 UTF-8 上限，避免为超大输入额外分配完整 byte[]。
     * 未配对代理项不是可无损表示的 UTF-8 原文，因此也拒绝该输入。
     */
    private static boolean isBoundedUtf8(String value) {
        long bytes = 0;
        for (int index = 0; index < value.length();) {
            char current = value.charAt(index++);
            if (Character.isHighSurrogate(current)) {
                if (index >= value.length() || !Character.isLowSurrogate(value.charAt(index))) {
                    return false;
                }
                index++;
                bytes += 4;
            } else if (Character.isLowSurrogate(current)) {
                return false;
            } else if (current <= 0x7F) {
                bytes++;
            } else if (current <= 0x7FF) {
                bytes += 2;
            } else {
                bytes += 3;
            }
            if (bytes > MAX_RAW_JSON_UTF8_BYTES) {
                return false;
            }
        }
        return true;
    }

    /** Nacos listener 使用直接执行器；回调只做有界内存更新，不执行校验或业务编排。 */
    private final class RawJsonListener implements Listener {

        @Override
        public Executor getExecutor() {
            return Runnable::run;
        }

        @Override
        public void receiveConfigInfo(String configInfo) {
            acceptRawJson(configInfo);
        }
    }

    /** 校验构造依赖，避免 source 在生命周期启动后才暴露配置错误。 */
    private static ConfigService requireConfigService(ConfigService value) {
        if (value == null) {
            throw new IllegalArgumentException("configService must not be null");
        }
        return value;
    }

    /** 校验 Nacos 定位元数据，不对 raw JSON 做任何改写。 */
    private static String requireText(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value;
    }

    /** 校验事件来源标识的公开边界，避免把任意超长定位信息带入应用事件。 */
    private static String requireSourceId(String value) {
        if (value.length() > 256) {
            throw new IllegalArgumentException("Nacos source identifier is too long");
        }
        return value;
    }
}
