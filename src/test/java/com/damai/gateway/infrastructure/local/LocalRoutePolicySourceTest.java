package com.damai.gateway.infrastructure.local;

import com.damai.gateway.application.port.in.routing.RoutePolicyCandidate;
import com.damai.gateway.application.port.in.routing.RoutePolicySourceEvent;
import com.damai.gateway.application.port.in.routing.RoutePolicySourceEventStatus;
import com.damai.gateway.application.port.in.routing.ValidateRoutePolicyCommand;
import com.damai.gateway.application.service.routing.RoutePolicyValidationService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** T027 静态 local source 契约测试；不启动 Spring，也不连接任何外部基础设施。 */
class LocalRoutePolicySourceTest {

    private static final String SOURCE_ID = "local-static-disaster-recovery";

    @TempDir
    Path temporaryDirectory;

    /** classpath 输入必须保存原文，并在保存 latest 后发布带候选的 AVAILABLE 事件。 */
    @Test
    void shouldReadClasspathRawJsonAndPublishAvailableEvent() {
        String raw = " {\"路由\":\"😀\",\"顺序\":2} \n";
        List<RoutePolicySourceEvent> events = new ArrayList<>();
        LocalRoutePolicySource source = source("classpath:/routing/local-disaster-recovery.json", events::add);

        source.start();

        assertThat(source.loadLatest().toCompletableFuture().join()).contains(raw);
        assertThat(events).singleElement().satisfies(event -> {
            assertThat(event.sourceId()).isEqualTo(SOURCE_ID);
            assertThat(event.sequence()).isEqualTo(1L);
            assertThat(event.status()).isEqualTo(RoutePolicySourceEventStatus.AVAILABLE);
            assertThat(event.candidate()).containsInstanceOf(RoutePolicyCandidate.class)
                    .get().extracting(RoutePolicyCandidate::json).isEqualTo(raw);
        });
    }

    /** 空静态文件只能发布 EMPTY，不能把空白文本包装成候选。 */
    @Test
    void shouldPublishEmptyWithoutCandidate() throws Exception {
        Path file = write(" \t\r\n");
        List<RoutePolicySourceEvent> events = new ArrayList<>();
        LocalRoutePolicySource source = source(file.toUri().toString(), events::add);

        source.start();

        assertThat(source.loadLatest().toCompletableFuture().join()).isEmpty();
        assertThat(events).singleElement().satisfies(event -> {
            assertThat(event.status()).isEqualTo(RoutePolicySourceEventStatus.EMPTY);
            assertThat(event.candidate()).isEmpty();
        });
    }

    /** 超限更新必须停止在 source 边界，并保留此前已经接受的有界原文。 */
    @Test
    void shouldRejectOverLimitAndRetainPreviousRawJson() throws Exception {
        Path file = write("{\"first\":true}");
        List<RoutePolicySourceEvent> events = new ArrayList<>();
        LocalRoutePolicySource source = source(file.toUri().toString(), events::add);
        source.start();

        Files.writeString(file, "x".repeat(RoutePolicyCandidate.MAX_UTF8_BYTES + 1), StandardCharsets.UTF_8);
        source.reload();

        assertThat(source.loadLatest().toCompletableFuture().join()).contains("{\"first\":true}");
        assertThat(events).extracting(RoutePolicySourceEvent::status)
                .containsExactly(RoutePolicySourceEventStatus.AVAILABLE, RoutePolicySourceEventStatus.REJECTED);
        assertThat(events.get(1).candidate()).isEmpty();
    }

    /** 文件中的 malformed UTF-8 必须被拒绝，不能由替换字符悄悄改变 raw JSON。 */
    @Test
    void shouldRejectMalformedUtf8AndRetainPreviousRawJson() throws Exception {
        Path file = write("{\"first\":true}");
        List<RoutePolicySourceEvent> events = new ArrayList<>();
        LocalRoutePolicySource source = source(file.toUri().toString(), events::add);
        source.start();

        Files.write(file, new byte[] {'{', '"', 'x', '"', ':', (byte) 0xC3, (byte) 0x28, '}'});
        source.reload();

        assertThat(source.loadLatest().toCompletableFuture().join()).contains("{\"first\":true}");
        assertThat(events).extracting(RoutePolicySourceEvent::status)
                .containsExactly(RoutePolicySourceEventStatus.AVAILABLE, RoutePolicySourceEventStatus.REJECTED);
    }

    /** 非法 JSON 仍只作为 raw 候选输出，后续校验管线负责语法分类而非 source 猜测。 */
    @Test
    void shouldLeaveJsonValidationToTheCommonRawValidationPipeline() throws Exception {
        Path file = write("{not-json");
        List<RoutePolicySourceEvent> events = new ArrayList<>();
        LocalRoutePolicySource source = source(file.toUri().toString(), events::add);

        source.start();

        RoutePolicyCandidate candidate = events.get(0).candidate().orElseThrow();
        assertThat(candidate.json()).isEqualTo("{not-json");
        assertThat(new RoutePolicyValidationService().validate(new ValidateRoutePolicyCommand(candidate))
                .violations()).extracting("code").containsExactly("MALFORMED_JSON");
    }

    /** 相同 raw 仍按到达顺序产生事件；切换到 file source 后继续使用同一稳定 sourceId 和序号。 */
    @Test
    void shouldPreserveDuplicateEventsAndSupportClasspathToFileSwitch() throws Exception {
        Path first = write("{\"source\":\"first\"}");
        Path second = write("{\"source\":\"second\"}");
        List<RoutePolicySourceEvent> events = new ArrayList<>();
        LocalRoutePolicySource source = source(first.toUri().toString(), events::add);
        source.start();

        source.reload();
        source.switchLocation(second.toUri().toString());

        assertThat(source.loadLatest().toCompletableFuture().join()).contains("{\"source\":\"second\"}");
        assertThat(events).extracting(RoutePolicySourceEvent::sourceId)
                .containsOnly(SOURCE_ID);
        assertThat(events).extracting(RoutePolicySourceEvent::sequence)
                .containsExactly(1L, 2L, 3L);
        assertThat(events).extracting(event -> event.candidate().orElseThrow().json())
                .containsExactly("{\"source\":\"first\"}", "{\"source\":\"first\"}",
                        "{\"source\":\"second\"}");
    }

    /** 事件消费者失败不得撤销 latest，也不得让 source 的读取生命周期失败。 */
    @Test
    void shouldIsolateEventConsumerFailureAfterSavingLatest() throws Exception {
        Path file = write("{\"source\":\"kept\"}");
        LocalRoutePolicySource source = source(file.toUri().toString(), event -> {
            throw new IllegalStateException("consumer unavailable");
        });

        source.start();

        assertThat(source.isRunning()).isTrue();
        assertThat(source.loadLatest().toCompletableFuture().join()).contains("{\"source\":\"kept\"}");
    }

    /** 缺失文件报告 UNAVAILABLE，且后续补齐文件后可重载；失败状态不携带候选。 */
    @Test
    void shouldReportUnavailableForMissingFileWithoutCandidate() throws Exception {
        Path file = temporaryDirectory.resolve("missing.json");
        List<RoutePolicySourceEvent> events = new ArrayList<>();
        LocalRoutePolicySource source = source(file.toUri().toString(), events::add);

        source.start();

        assertThat(source.loadLatest().toCompletableFuture().join()).isEmpty();
        assertThat(events).singleElement().satisfies(event -> {
            assertThat(event.status()).isEqualTo(RoutePolicySourceEventStatus.UNAVAILABLE);
            assertThat(event.candidate()).isEmpty();
        });
    }

    /** source 配置和字段不得依赖 T028 的 LKG、runtime snapshot 或幂等存储职责。 */
    @Test
    void shouldKeepStaticSourcePathAndConfigurationSeparateFromPersistenceLkg() throws Exception {
        String localProfile = Files.readString(Path.of("src/main/resources/application-local.yml"));

        assertThat(LocalRoutePolicySource.DEFAULT_LOCATION)
                .isEqualTo("classpath:/route-policy/static-disaster-recovery.json")
                .doesNotContainIgnoringCase("lkg", "snapshot");
        assertThat(localProfile).contains("route-policy:\n      local:");
        assertThat(localProfile).contains("static-disaster-recovery.json");
        assertThat(localProfile).doesNotContainIgnoringCase("runtime-snapshot", "lkg-path", "idempotency");
        assertThat(LocalRoutePolicySource.class.getDeclaredFields())
                .noneMatch(field -> field.getType().getName().contains("RuntimeSnapshotStore")
                        || field.getType().getName().contains("PolicyActivationIdempotencyStore"));
    }

    /** 只允许 classpath/file 资源定位，拒绝空配置，防止静态 source 读入未定义路径。 */
    @Test
    void shouldRejectInvalidLocationConfiguration() {
        assertThatThrownBy(() -> source(" ", event -> { }))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> source("https://example.invalid/policy.json", event -> { }))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private LocalRoutePolicySource source(String location, java.util.function.Consumer<RoutePolicySourceEvent> consumer) {
        return new LocalRoutePolicySource(SOURCE_ID, location,
                event -> consumer.accept((RoutePolicySourceEvent) event));
    }

    private Path write(String raw) throws Exception {
        Path file = Files.createTempFile(temporaryDirectory, "policy-", ".json");
        Files.writeString(file, raw, StandardCharsets.UTF_8);
        return file;
    }
}
