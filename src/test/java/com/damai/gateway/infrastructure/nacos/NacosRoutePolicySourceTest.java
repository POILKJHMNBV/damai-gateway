package com.damai.gateway.infrastructure.nacos;

import com.alibaba.nacos.api.config.ConfigService;
import com.alibaba.nacos.api.config.listener.Listener;
import com.damai.gateway.application.port.in.routing.RoutePolicyCandidate;
import com.damai.gateway.application.port.in.routing.RoutePolicySourceEvent;
import com.damai.gateway.application.port.in.routing.RoutePolicySourceEventStatus;
import com.damai.gateway.application.port.in.routing.ValidateRoutePolicyCommand;
import com.damai.gateway.application.service.routing.RoutePolicyValidationService;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** T026 Nacos raw source 契约测试；全部使用本地 mock，不连接工作站真实 Nacos。 */
class NacosRoutePolicySourceTest {

    private static final String DATA_ID = "route-policy.json";
    private static final String GROUP = "GATEWAY";

    /** 合法 raw JSON 必须按 UTF-8 原文返回，且初始化只使用一次 import 对应的监听读取。 */
    @Test
    void shouldReturnInitialRawJsonWithoutRewriting() throws Exception {
        String raw = " {\"路由\":\"😀\",\"顺序\":2} \n";
        Fixture fixture = fixture(raw);

        fixture.source.start();

        assertThat(fixture.source.loadLatest().toCompletableFuture().join()).contains(raw);
        assertThat(raw.getBytes(StandardCharsets.UTF_8).length)
                .isLessThanOrEqualTo(NacosRoutePolicySource.MAX_RAW_JSON_UTF8_BYTES);
        verify(fixture.configService).getConfigAndSignListener(eq(DATA_ID), eq(GROUP), eq(3_000L), any(Listener.class));
        verify(fixture.configService, never()).getConfig(any(), any(), anyLong());
        assertThat(fixture.listener.get().getExecutor()).isNotNull();
        assertThat(fixture.source.isAutoStartup()).isTrue();
        assertThat(fixture.source.getPhase()).isZero();
        assertThat(fixture.source.isRunning()).isTrue();
        assertThat(fixture.events).singleElement().satisfies(event -> {
            assertThat(event.status()).isEqualTo(RoutePolicySourceEventStatus.AVAILABLE);
            assertThat(event.sequence()).isEqualTo(1L);
            assertThat(event.candidate().orElseThrow().json()).isEqualTo(raw);
        });
    }

    /** 空配置和空白配置代表当前没有 source 值，不能把空白文本送入后续候选边界。 */
    @Test
    void shouldExposeEmptyWhenNacosHasNoConfiguration() throws Exception {
        Fixture fixture = fixture(null);
        fixture.source.start();
        assertThat(fixture.source.loadLatest().toCompletableFuture().join()).isEmpty();

        fixture.listener.get().receiveConfigInfo(" \t\r\n");
        assertThat(fixture.source.loadLatest().toCompletableFuture().join()).isEmpty();
        assertThat(fixture.events).extracting(RoutePolicySourceEvent::status)
                .containsExactly(RoutePolicySourceEventStatus.EMPTY, RoutePolicySourceEventStatus.EMPTY);
    }

    /** 超过 UTF-8 上限的更新必须丢弃，并保留此前的有界原文。 */
    @Test
    void shouldRejectOverLimitUtf8AndRetainPreviousValue() throws Exception {
        String bounded = "a".repeat(NacosRoutePolicySource.MAX_RAW_JSON_UTF8_BYTES);
        Fixture fixture = fixture(bounded);
        fixture.source.start();

        fixture.listener.get().receiveConfigInfo(bounded + "b");

        assertThat(fixture.source.loadLatest().toCompletableFuture().join()).contains(bounded);
        assertThat(fixture.events).extracting(RoutePolicySourceEvent::status)
                .containsExactly(RoutePolicySourceEventStatus.AVAILABLE, RoutePolicySourceEventStatus.REJECTED);
    }

    /** 重复通知不会改写原文；source 不将重复更新误判为新的规范化内容。 */
    @Test
    void shouldKeepDuplicateUpdateByteForByteIdentical() throws Exception {
        String raw = "{\"version\":\"1.0.0\",\"version\":\"1.0.0\"}";
        Fixture fixture = fixture(raw);
        fixture.source.start();
        fixture.listener.get().receiveConfigInfo(raw);
        fixture.listener.get().receiveConfigInfo(raw);

        assertThat(fixture.source.loadLatest().toCompletableFuture().join()).contains(raw);
    }

    /** 字段乱序和回调乱序均按原文/到达顺序保留，不在 source 层猜测版本或排序字段。 */
    @Test
    void shouldPreserveOutOfOrderRawUpdatesInsteadOfApplyingSemVerLogic() throws Exception {
        String first = "{\"version\":\"2.0.0\",\"b\":2,\"a\":1}";
        String second = "{\"a\":1,\"b\":2,\"version\":\"1.0.0\"}";
        Fixture fixture = fixture(first);
        fixture.source.start();

        fixture.listener.get().receiveConfigInfo(second);

        assertThat(fixture.source.loadLatest().toCompletableFuture().join()).contains(second);
        assertThat(second).isNotEqualTo(first);
        assertThat(fixture.events).extracting(RoutePolicySourceEvent::sequence).containsExactly(1L, 2L);
        assertThat(fixture.events).extracting(event -> event.candidate().orElseThrow().json())
                .containsExactly(first, second);
    }

    /** 非法 JSON 仍作为不可信 raw 输出；随后只能由完整校验管线分类为语法违规。 */
    @Test
    void shouldPassIllegalRawOnlyToTheSubsequentValidationPipeline() throws Exception {
        String illegalRaw = "{not-json";
        Fixture fixture = fixture(illegalRaw);
        fixture.source.start();

        Optional<String> output = fixture.source.loadLatest().toCompletableFuture().join();
        assertThat(output).contains(illegalRaw);

        var result = new RoutePolicyValidationService().validate(new ValidateRoutePolicyCommand(
                new RoutePolicyCandidate(output.orElseThrow())));
        assertThat(result.valid()).isFalse();
        assertThat(result.violations()).extracting("code").containsExactly("MALFORMED_JSON");
    }

    /** 首次监听失败必须报告 unavailable 且保持未运行，使后续生命周期启动能够安全重试。 */
    @Test
    void shouldRemainRetryableWhenInitialNacosReadFails() throws Exception {
        ConfigService configService = mock(ConfigService.class);
        AtomicReference<Listener> listener = new AtomicReference<>();
        List<RoutePolicySourceEvent> events = new ArrayList<>();
        when(configService.getConfigAndSignListener(eq(DATA_ID), eq(GROUP), eq(3_000L), any(Listener.class)))
                .thenThrow(new com.alibaba.nacos.api.exception.NacosException(
                        com.alibaba.nacos.api.exception.NacosException.CLIENT_DISCONNECT, "unavailable"))
                .thenAnswer(invocation -> {
                    listener.set(invocation.getArgument(3, Listener.class));
                    return "{\"recovered\":true}";
                });
        NacosRoutePolicySource source = new NacosRoutePolicySource(
                configService, DATA_ID, GROUP, 3_000L,
                event -> events.add((RoutePolicySourceEvent) event));

        source.start();

        assertThat(source.isRunning()).isFalse();
        assertThat(source.loadLatest().toCompletableFuture().join()).isEmpty();
        assertThat(events).extracting(RoutePolicySourceEvent::status)
                .containsExactly(RoutePolicySourceEventStatus.UNAVAILABLE);

        source.start();

        assertThat(source.isRunning()).isTrue();
        assertThat(listener.get()).isNotNull();
        assertThat(source.loadLatest().toCompletableFuture().join()).contains("{\"recovered\":true}");
        assertThat(events).extracting(RoutePolicySourceEvent::status)
                .containsExactly(RoutePolicySourceEventStatus.UNAVAILABLE, RoutePolicySourceEventStatus.AVAILABLE);
    }

    /** 停止只移除已注册的同一个 listener，并保持最后一个 raw 值可供故障协调读取。 */
    @Test
    void shouldRemoveListenerOnStopAndBeIdempotent() throws Exception {
        Fixture fixture = fixture("{\"raw\":true}");
        fixture.source.start();
        fixture.source.stop();
        fixture.source.stop();

        verify(fixture.configService).removeListener(eq(DATA_ID), eq(GROUP), eq(fixture.listener.get()));
        assertThat(fixture.source.isRunning()).isFalse();
        assertThat(fixture.source.loadLatest().toCompletableFuture().join()).contains("{\"raw\":true}");
    }

    /** 事件消费者异常不能撤销已接受的 raw，也不能中断已经注册的 Nacos listener。 */
    @Test
    void shouldKeepSourceRunningWhenEventDeliveryFails() throws Exception {
        ConfigService configService = mock(ConfigService.class);
        when(configService.getConfigAndSignListener(eq(DATA_ID), eq(GROUP), eq(3_000L), any(Listener.class)))
                .thenReturn("{\"raw\":true}");
        NacosRoutePolicySource source = new NacosRoutePolicySource(
                configService, DATA_ID, GROUP, 3_000L,
                event -> {
                    throw new IllegalStateException("consumer unavailable");
                });

        source.start();

        assertThat(source.isRunning()).isTrue();
        assertThat(source.loadLatest().toCompletableFuture().join()).contains("{\"raw\":true}");
    }

    /** 构造边界拒绝空依赖和非正超时，防止错误配置延迟到生命周期阶段。 */
    @Test
    void shouldRejectInvalidConstructionArguments() {
        ConfigService configService = mock(ConfigService.class);
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new NacosRoutePolicySource((ConfigService) null, DATA_ID, GROUP, 3_000L));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new NacosRoutePolicySource(configService, " ", GROUP, 3_000L));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new NacosRoutePolicySource(configService, DATA_ID, " ", 3_000L));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new NacosRoutePolicySource(configService, DATA_ID, GROUP, 0));
    }

    /** 以 mock ConfigService 捕获真实 listener，所有测试均不创建 Nacos 网络客户端。 */
    private static Fixture fixture(String initialRawJson) throws Exception {
        ConfigService configService = mock(ConfigService.class);
        AtomicReference<Listener> listener = new AtomicReference<>();
        List<RoutePolicySourceEvent> events = new ArrayList<>();
        when(configService.getConfigAndSignListener(eq(DATA_ID), eq(GROUP), eq(3_000L), any(Listener.class)))
                .thenAnswer(invocation -> {
                    listener.set(invocation.getArgument(3, Listener.class));
                    return initialRawJson;
                });
        return new Fixture(
                configService,
                listener,
                new NacosRoutePolicySource(
                        configService, DATA_ID, GROUP, 3_000L,
                        event -> events.add((RoutePolicySourceEvent) event)),
                events);
    }

    private record Fixture(
            ConfigService configService,
            AtomicReference<Listener> listener,
            NacosRoutePolicySource source,
            List<RoutePolicySourceEvent> events) {}
}
