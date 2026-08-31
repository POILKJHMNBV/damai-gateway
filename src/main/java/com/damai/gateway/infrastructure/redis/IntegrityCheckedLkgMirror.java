package com.damai.gateway.infrastructure.redis;

import com.damai.gateway.application.port.out.RevisionedActiveSnapshot;
import com.damai.gateway.application.port.out.StoredRoutePolicyDocument;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.AsynchronousFileChannel;
import java.nio.channels.CompletionHandler;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;

/**
 * T028 专属的本地 LKG 启动镜像。
 *
 * <p>镜像使用 envelope 摘要、有限读取和同目录临时文件替换。它只在 Redis 读取失败时提供
 * 启动灾备，不参与正常发布顺序、revision 分配或运行时生效，因此不会形成第二线性化点。</p>
 */
final class IntegrityCheckedLkgMirror {

    /** 镜像文件的最大总字节数，避免损坏文件触发无界分配。 */
    static final int MAX_MIRROR_BYTES = StoredRoutePolicyDocument.MAX_UTF8_BYTES + 4096;
    /** 本地镜像 envelope 的 JSON mapper。 */
    private final ObjectMapper mapper;
    /** 镜像最终路径；该路径由 T028 专用。 */
    private final Path path;
    /** 镜像所在目录；构造时已确认非空，供原子替换前创建目录。 */
    private final Path parentDirectory;
    /** 已在构造阶段确认非空的临时文件名，避免写入阶段重复解引用可空 Path 名称。 */
    private final String temporaryFileName;
    /** 同一镜像实例的写入队列；保证乱序异步完成不能让旧 revision 覆盖新 revision。 */
    private CompletableFuture<Void> writeTail = CompletableFuture.completedFuture(null);

    /** 创建独立的 LKG 镜像访问器。 */
    IntegrityCheckedLkgMirror(ObjectMapper mapper, Path path) {
        this.mapper = mapper.copy().enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
        Path normalizedPath = path == null ? null : path.toAbsolutePath();
        Path fileName = normalizedPath == null ? null : normalizedPath.getFileName();
        Path directory = normalizedPath == null ? null : normalizedPath.getParent();
        if (normalizedPath == null || fileName == null || directory == null) {
            throw new IllegalArgumentException("lkgMirrorPath must identify a file below a directory");
        }
        this.path = normalizedPath;
        this.parentDirectory = directory;
        this.temporaryFileName = fileName.toString() + ".tmp";
    }

    /**
     * 以异步文件 I/O 写入最新 LKG 镜像，并以临时文件替换旧镜像。
     *
     * @param snapshot Redis 已确认的活动快照
     * @return 写入完成信号；失败不改变 Redis 权威事实
     */
    synchronized CompletionStage<Void> write(RevisionedActiveSnapshot snapshot) {
        if (snapshot == null) {
            return CompletableFuture.failedFuture(new IllegalArgumentException("snapshot must not be null"));
        }
        // 即使前一次镜像失败也继续接纳后续 Redis 事实；失败只影响灾备文件，不回滚权威状态。
        writeTail = writeTail.handle((ignored, failure) -> null)
                .thenCompose(ignored -> writeIfNewer(snapshot)).toCompletableFuture();
        return writeTail;
    }

    /** 串行比较当前 revision，只允许更高 revision 进入唯一临时文件写入流程。 */
    private CompletionStage<Void> writeIfNewer(RevisionedActiveSnapshot snapshot) {
        return load().handle((existing, failure) -> failure == null ? existing : Optional.<RevisionedActiveSnapshot>empty())
                .thenCompose(existing -> existing.isPresent() && existing.get().revision() >= snapshot.revision()
                        ? CompletableFuture.completedFuture(null) : writeEnvelope(snapshot));
    }

    /** 使用同目录唯一临时文件写入并在所有完成路径尝试清理。 */
    private CompletionStage<Void> writeEnvelope(RevisionedActiveSnapshot snapshot) {
        Path temporary = null;
        try {
            Files.createDirectories(parentDirectory);
            byte[] content = envelope(snapshot).getBytes(StandardCharsets.UTF_8);
            if (content.length > MAX_MIRROR_BYTES) {
                return CompletableFuture.failedFuture(
                        new RedisDataIntegrityException("LKG mirror exceeds size limit"));
            }
            temporary = Files.createTempFile(parentDirectory, temporaryFileName + ".", ".tmp");
            Path uniqueTemporary = temporary;
            return writeAsync(uniqueTemporary, content)
                    .thenRun(() -> moveIntoPlace(uniqueTemporary))
                    .handle((ignored, failure) -> {
                        deleteTemporary(uniqueTemporary);
                        if (failure != null) {
                            throw new CompletionException(failure);
                        }
                        return null;
                    });
        } catch (IOException exception) {
            deleteTemporary(temporary);
            return CompletableFuture.failedFuture(exception);
        }
    }

    /** 异步加载并校验本地镜像；不存在时返回 empty。 */
    CompletionStage<Optional<RevisionedActiveSnapshot>> load() {
        if (!Files.isRegularFile(path)) {
            return CompletableFuture.completedFuture(Optional.empty());
        }
        return readAsync().thenApply(this::decode);
    }

    /** 对 envelope 计算固定摘要并生成 JSON。 */
    private String envelope(RevisionedActiveSnapshot snapshot) {
        try {
            String body = snapshot.revision() + "\n" + snapshot.activeDocument().version() + "\n"
                    + snapshot.activeDocument().checksum() + "\n" + snapshot.committedAt() + "\n"
                    + snapshot.activeDocument().rawJson();
            var node = mapper.createObjectNode();
            node.put("revision", snapshot.revision());
            node.put("committedAt", snapshot.committedAt().toString());
            node.put("version", snapshot.activeDocument().version());
            node.put("checksum", snapshot.activeDocument().checksum());
            node.put("rawJson", snapshot.activeDocument().rawJson());
            node.put("integritySha256", JsonIntegrityVerifier.sha256(body.getBytes(StandardCharsets.UTF_8)));
            return mapper.writeValueAsString(node);
        } catch (Exception exception) {
            throw new RedisDataIntegrityException("LKG mirror cannot be encoded", exception);
        }
    }

    /** 从 envelope 校验摘要、文档和时间。 */
    private Optional<RevisionedActiveSnapshot> decode(String payload) {
        try {
            JsonNode node = mapper.readTree(payload);
            StoredRoutePolicyDocument document = new StoredRoutePolicyDocument(
                    text(node, "version"), text(node, "checksum"), text(node, "rawJson"));
            String body = node.required("revision").longValue() + "\n" + document.version() + "\n"
                    + document.checksum() + "\n" + text(node, "committedAt") + "\n" + document.rawJson();
            String expected = JsonIntegrityVerifier.sha256(body.getBytes(StandardCharsets.UTF_8));
            if (!expected.equals(text(node, "integritySha256"))) {
                throw new RedisDataIntegrityException("LKG mirror integrity check failed");
            }
            JsonIntegrityVerifier.verify(document);
            return Optional.of(new RevisionedActiveSnapshot(
                    node.required("revision").longValue(), document, Instant.parse(text(node, "committedAt"))));
        } catch (RedisDataIntegrityException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new RedisDataIntegrityException("LKG mirror is damaged", exception);
        }
    }

    /** 异步读取有限大小的文件。 */
    private CompletionStage<String> readAsync() {
        CompletableFuture<String> result = new CompletableFuture<>();
        try {
            AsynchronousFileChannel channel = AsynchronousFileChannel.open(path, StandardOpenOption.READ);
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            readChunk(channel, bytes, 0, result);
        } catch (IOException exception) {
            result.completeExceptionally(exception);
        }
        return result;
    }

    /** 分块读取并在超过上限时拒绝。 */
    private void readChunk(AsynchronousFileChannel channel, ByteArrayOutputStream bytes,
                           long position, CompletableFuture<String> result) {
        int remaining = MAX_MIRROR_BYTES - bytes.size();
        // 已恰好读满上限时再探测 1 字节：EOF 正常结束，任何额外字节都按超限拒绝。
        ByteBuffer buffer = ByteBuffer.allocate(remaining == 0 ? 1 : Math.min(8192, remaining));
        channel.read(buffer, position, null, new CompletionHandler<>() {
            @Override
            public void completed(Integer count, Object ignored) {
                if (count < 0) {
                    close(channel);
                    result.complete(new String(bytes.toByteArray(), StandardCharsets.UTF_8));
                    return;
                }
                if (count == 0) {
                    readChunk(channel, bytes, position, result);
                    return;
                }
                buffer.flip();
                byte[] chunk = new byte[count];
                buffer.get(chunk);
                if (bytes.size() + count > MAX_MIRROR_BYTES) {
                    close(channel);
                    result.completeExceptionally(new RedisDataIntegrityException("LKG mirror exceeds size limit"));
                    return;
                }
                bytes.writeBytes(chunk);
                readChunk(channel, bytes, position + count, result);
            }

            @Override
            public void failed(Throwable failure, Object ignored) {
                close(channel);
                result.completeExceptionally(failure);
            }
        });
    }

    /** 异步分块写入文件。 */
    private CompletionStage<Void> writeAsync(Path temporary, byte[] content) {
        CompletableFuture<Void> result = new CompletableFuture<>();
        try {
            AsynchronousFileChannel channel = AsynchronousFileChannel.open(temporary,
                    StandardOpenOption.CREATE, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING);
            writeChunk(channel, content, 0, result);
        } catch (IOException exception) {
            result.completeExceptionally(exception);
        }
        return result;
    }

    /** 分块写入并关闭 channel。 */
    private void writeChunk(AsynchronousFileChannel channel, byte[] content, long position,
                            CompletableFuture<Void> result) {
        int length = (int) Math.min(8192, content.length - position);
        if (length == 0) {
            close(channel);
            result.complete(null);
            return;
        }
        channel.write(ByteBuffer.wrap(content, (int) position, length), position, null, new CompletionHandler<>() {
            @Override
            public void completed(Integer count, Object ignored) {
                if (count <= 0) {
                    close(channel);
                    result.completeExceptionally(new IOException("LKG mirror write made no progress"));
                    return;
                }
                writeChunk(channel, content, position + count, result);
            }

            @Override
            public void failed(Throwable failure, Object ignored) {
                close(channel);
                result.completeExceptionally(failure);
            }
        });
    }

    /** 用原子替换优先、普通替换兜底的方式发布完整镜像。 */
    private void moveIntoPlace(Path temporary) {
        try {
            try {
                Files.move(temporary, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException atomicFailure) {
                Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException exception) {
            throw new RedisDataIntegrityException("LKG mirror replacement failed", exception);
        }
    }

    /** 尽力清理由本次写入创建的唯一临时文件，不触碰其他并发写入文件。 */
    private static void deleteTemporary(Path temporary) {
        if (temporary == null) {
            return;
        }
        try {
            Files.deleteIfExists(temporary);
        } catch (IOException ignored) {
            // 镜像失败已经由主完成信号报告；清理失败不能覆盖更具体的写入诊断。
        }
    }

    /** 关闭异步文件 channel，避免恢复路径泄露文件句柄。 */
    private static void close(AsynchronousFileChannel channel) {
        try {
            channel.close();
        } catch (IOException ignored) {
            // 读取/写入已经有更具体的失败结果，关闭失败不能覆盖原始诊断。
        }
    }

    /** 从镜像 envelope 读取文本字段。 */
    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || !value.isTextual() || value.textValue().isBlank()) {
            throw new RedisDataIntegrityException("LKG mirror field is missing: " + field);
        }
        return value.textValue();
    }
}
