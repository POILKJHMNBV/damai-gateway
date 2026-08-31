package com.damai.gateway.application.service.routing;

import com.damai.gateway.application.model.GatewayRuntimeSnapshot;
import com.damai.gateway.application.port.in.routing.ActivationOutcome;
import com.damai.gateway.application.port.in.routing.GatewayRuntimeSnapshotQuery;
import com.damai.gateway.application.port.in.routing.IdempotencyKey;
import com.damai.gateway.application.port.in.routing.PolicyViolation;
import com.damai.gateway.application.port.in.routing.PublishRoutePolicyCommand;
import com.damai.gateway.application.port.in.routing.RollbackRoutePolicyCommand;
import com.damai.gateway.application.port.in.routing.RoutePolicyActivationResult;
import com.damai.gateway.application.port.in.routing.RoutePolicyPublicationResult;
import com.damai.gateway.application.port.in.routing.RoutePolicyPublicationUseCase;
import com.damai.gateway.application.port.in.routing.ValidateRoutePolicyCommand;
import com.damai.gateway.application.port.in.routing.ValidationResult;
import com.damai.gateway.application.port.out.ActivationClaimResult;
import com.damai.gateway.application.port.out.ActivationClaimStatus;
import com.damai.gateway.application.port.out.ActivationClaimToken;
import com.damai.gateway.application.port.out.ActivationCommitReceiptPolicy;
import com.damai.gateway.application.port.out.ActivationCommitReference;
import com.damai.gateway.application.port.out.ActivationIdempotencyKey;
import com.damai.gateway.application.port.out.ActivationIdempotencyPolicy;
import com.damai.gateway.application.port.out.ActivationOperationFingerprint;
import com.damai.gateway.application.port.out.PolicyActivationIdempotencyStore;
import com.damai.gateway.application.port.out.RevisionedActiveSnapshot;
import com.damai.gateway.application.port.out.RuntimeSnapshotStore;
import com.damai.gateway.application.port.out.SnapshotCommitOutcome;
import com.damai.gateway.application.port.out.SnapshotCommitReceipt;
import com.damai.gateway.application.port.out.SnapshotCommitResult;
import com.damai.gateway.application.port.out.StoredActivationResult;
import com.damai.gateway.application.port.out.StoredRoutePolicyDocument;
import com.damai.gateway.domain.DomainValidation;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 路由策略 PUBLISH/ROLLBACK 应用编排；它只通过异步端口完成校验、幂等和原子快照提交。
 *
 * <p>持久化提交是唯一线性化点。服务在提交前不修改运行时引用，提交后只接受更高
 * revision，并且把最终活动文档重新校验后构造成应用读模型。真实存储实现留在 T028。</p>
 */
public final class RoutePolicyPublicationService
        implements RoutePolicyPublicationUseCase, GatewayRuntimeSnapshotQuery {

    /** 完整 schema/语义/JCS 校验服务；它是签发可信文档的唯一入口。 */
    private final RoutePolicyValidationService validationService;
    /** 原子保存活动快照、历史和 commit receipt 的出站端口。 */
    private final RuntimeSnapshotStore snapshotStore;
    /** 原子绑定幂等键、指纹和 fencing token 的出站端口。 */
    private final PolicyActivationIdempotencyStore idempotencyStore;
    /** 处理中租约、完成 TTL 和最大条目数策略。 */
    private final ActivationIdempotencyPolicy idempotencyPolicy;
    /** 与完成 TTL 对齐的 commit receipt 保留策略。 */
    private final ActivationCommitReceiptPolicy receiptPolicy;
    /** 正常发布的有限历史条目上限。 */
    private final int maxHistoryEntries;
    /** 仅用于拒绝/来源不可用等非提交终态的完成时间。 */
    private final Clock clock;
    /** 进程内当前快照；空值明确表示应用尚未完成首次激活。 */
    private final AtomicReference<GatewayRuntimeSnapshot> runtimeSnapshot = new AtomicReference<>();

    /** 使用规范默认边界创建发布服务。 */
    public RoutePolicyPublicationService(
            RuntimeSnapshotStore snapshotStore, PolicyActivationIdempotencyStore idempotencyStore) {
        this(new RoutePolicyValidationService(), snapshotStore, idempotencyStore);
    }

    /** 使用默认幂等/回执策略创建发布服务。 */
    public RoutePolicyPublicationService(
            RoutePolicyValidationService validationService,
            RuntimeSnapshotStore snapshotStore,
            PolicyActivationIdempotencyStore idempotencyStore) {
        this(validationService, snapshotStore, idempotencyStore,
                new ActivationIdempotencyPolicy(Duration.ofMinutes(10), Duration.ofHours(24), 10_000),
                new ActivationCommitReceiptPolicy(Duration.ofHours(24), Duration.ofHours(24), 10_000),
                100, Clock.systemUTC());
    }

    /**
     * 创建可注入时钟和有限边界的发布服务，便于 fake store 测试不同失败和重放时序。
     *
     * @param validationService 完整策略校验与可信文档签发服务
     * @param snapshotStore 原子快照存储端口
     * @param idempotencyStore 幂等状态存储端口
     * @param idempotencyPolicy 幂等租约/TTL/容量策略
     * @param receiptPolicy receipt TTL/容量策略
     * @param maxHistoryEntries 正常发布的历史条目上限
     * @param clock 非提交终态使用的时间源
     */
    public RoutePolicyPublicationService(
            RoutePolicyValidationService validationService,
            RuntimeSnapshotStore snapshotStore,
            PolicyActivationIdempotencyStore idempotencyStore,
            ActivationIdempotencyPolicy idempotencyPolicy,
            ActivationCommitReceiptPolicy receiptPolicy,
            int maxHistoryEntries,
            Clock clock) {
        this.validationService = Objects.requireNonNull(validationService, "validationService must not be null");
        this.snapshotStore = Objects.requireNonNull(snapshotStore, "snapshotStore must not be null");
        this.idempotencyStore = Objects.requireNonNull(idempotencyStore, "idempotencyStore must not be null");
        this.idempotencyPolicy = Objects.requireNonNull(idempotencyPolicy, "idempotencyPolicy must not be null");
        this.receiptPolicy = Objects.requireNonNull(receiptPolicy, "receiptPolicy must not be null");
        if (receiptPolicy.idempotencyCompletedTtl().compareTo(idempotencyPolicy.completedTtl()) != 0) {
            throw new IllegalArgumentException("receipt and idempotency completed TTL must match");
        }
        if (maxHistoryEntries <= 0) {
            throw new IllegalArgumentException("maxHistoryEntries must be positive");
        }
        this.maxHistoryEntries = maxHistoryEntries;
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    /**
     * 执行外部 PUBLISH；指纹先绑定精确 raw JSON，随后才允许 claim 和可信文档签发。
     *
     * @param command 有界但不受信任的 raw JSON 与幂等键
     * @return 显式执行态或终态结果
     */
    @Override
    public CompletionStage<RoutePolicyPublicationResult> publish(PublishRoutePolicyCommand command) {
        Objects.requireNonNull(command, "command must not be null");
        return execute(new Operation(
                PolicyActivationMode.PUBLISH,
                command,
                null,
                command.idempotencyKey(),
                ActivationOperationFingerprintFactory.publish(command)));
    }

    /**
     * 执行外部显式 ROLLBACK；只从精确 version+checksum 历史文档重新校验后提交。
     *
     * @param command 仅含目标版本、checksum 和幂等键的回滚命令
     * @return 显式执行态或终态结果
     */
    @Override
    public CompletionStage<RoutePolicyPublicationResult> rollback(RollbackRoutePolicyCommand command) {
        Objects.requireNonNull(command, "command must not be null");
        return execute(new Operation(
                PolicyActivationMode.ROLLBACK,
                null,
                command,
                command.idempotencyKey(),
                ActivationOperationFingerprintFactory.rollback(command)));
    }

    /** 返回当前不可变运行时快照；请求方应在请求开始时读取一次。 */
    @Override
    public Optional<GatewayRuntimeSnapshot> currentSnapshot() {
        return Optional.ofNullable(runtimeSnapshot.get());
    }

    /** 仅在持久化 revision 严格更高时替换进程内快照，回滚不受 SemVer 高低影响。 */
    private void publishRuntimeSnapshot(RevisionedActiveSnapshot persisted, ValidatedRoutePolicyDocument document) {
        GatewayRuntimeSnapshot candidate = new GatewayRuntimeSnapshot(
                document.bundle(), persisted.revision(), persisted.committedAt());
        while (true) {
            GatewayRuntimeSnapshot current = runtimeSnapshot.get();
            if (current != null && candidate.revision() <= current.revision()) {
                return;
            }
            if (runtimeSnapshot.compareAndSet(current, candidate)) {
                return;
            }
        }
    }

    /** 将操作指纹与不透明且可重复计算的 receipt 引用绑定。 */
    private CompletionStage<RoutePolicyPublicationResult> execute(Operation operation) {
        ActivationIdempotencyKey key = new ActivationIdempotencyKey(operation.idempotencyKey().value());
        ActivationCommitReference reference = ActivationOperationFingerprintFactory.reference(key, operation.fingerprint());
        try {
            return idempotencyStore.claim(key, operation.fingerprint(), idempotencyPolicy)
                    .thenCompose(claim -> handleClaim(operation, key, reference, claim));
        } catch (RuntimeException exception) {
            return failed(exception);
        }
    }

    /** 处理 claim 四态；只有 CLAIMED owner 可以继续触发校验和提交。 */
    private CompletionStage<RoutePolicyPublicationResult> handleClaim(
            Operation operation,
            ActivationIdempotencyKey key,
            ActivationCommitReference reference,
            ActivationClaimResult claim) {
        if (claim == null) {
            return failed(new IllegalStateException("idempotency store returned null claim"));
        }
        return switch (claim.status()) {
            case IN_PROGRESS -> reconcileInProgress(operation, reference);
            case COMPLETED -> completed(RoutePolicyPublicationResult.completed(
                    replay(claim.completedResult().orElseThrow())));
            case CONFLICT -> completed(RoutePolicyPublicationResult.completed(terminal(
                    ActivationOutcome.CONFLICT, null, null,
                    "IDEMPOTENCY_KEY_PAYLOAD_CONFLICT", clock.instant())));
            case CLAIMED -> executeClaimed(operation, key, reference, claim.claimToken().orElseThrow());
        };
    }

    /**
     * 处理中状态不伪造终态；若 receipt 已证明提交完成，则恢复原提交事实。
     * 当前调用没有 fencing token，因此只返回 receipt 终态，不能冒充 owner 补写幂等记录。
     */
    private CompletionStage<RoutePolicyPublicationResult> reconcileInProgress(
            Operation operation, ActivationCommitReference reference) {
        return snapshotStore.loadCommitReceipt(reference).thenCompose(receipt -> {
            if (receipt.isEmpty()) {
                return completed(RoutePolicyPublicationResult.inProgress());
            }
            return restoreReceipt(operation, reference, null, receipt.get());
        });
    }

    /** claim owner 先检查是否已有 receipt，避免租约重获后重复提交同一操作。 */
    private CompletionStage<RoutePolicyPublicationResult> executeClaimed(
            Operation operation,
            ActivationIdempotencyKey key,
            ActivationCommitReference reference,
            ActivationClaimToken claimToken) {
        AtomicBoolean commitMayHaveSideEffects = new AtomicBoolean(false);
        CompletionStage<RoutePolicyPublicationResult> work;
        try {
            work = snapshotStore.loadCommitReceipt(reference).thenCompose(receipt -> {
                if (receipt.isPresent()) {
                    return restoreReceipt(operation, reference, claimToken, receipt.get());
                }
                return validateAndCommit(operation, key, reference, claimToken, commitMayHaveSideEffects);
            });
        } catch (RuntimeException exception) {
            work = failed(exception);
        }
        return work.handle((result, failure) -> {
            if (failure == null) {
                return completed(result);
            }
            Throwable unwrappedFailure = unwrap(failure);
            if (unwrappedFailure instanceof ClaimReleaseHandledFailure handled) {
                return RoutePolicyPublicationService.<RoutePolicyPublicationResult>failed(handled.originalFailure());
            }
            // 提交成功后的异常（例如 complete 之外的恢复错误）绝不能释放 claim。
            if (commitMayHaveSideEffects.get()) {
                return RoutePolicyPublicationService.<RoutePolicyPublicationResult>failed(unwrappedFailure);
            }
            return releaseAndFail(key, operation.fingerprint(), claimToken, unwrappedFailure);
        }).thenCompose(stage -> stage);
    }

    /** 完整校验并按动作进入版本水位 admission 或历史回滚加载。 */
    private CompletionStage<RoutePolicyPublicationResult> validateAndCommit(
            Operation operation,
            ActivationIdempotencyKey key,
            ActivationCommitReference reference,
            ActivationClaimToken claimToken,
            AtomicBoolean commitMayHaveSideEffects) {
        if (operation.mode() == PolicyActivationMode.PUBLISH) {
            try {
                ValidatedRoutePolicyDocument document = validationService.validateForActivation(
                        new ValidateRoutePolicyCommand(operation.publishCommand().candidate()));
                ActivateRoutePolicyCommand command = new ActivateRoutePolicyCommand(document, operation.idempotencyKey());
                return admitPublish(command, operation, key, reference, claimToken, commitMayHaveSideEffects);
            } catch (RoutePolicyValidationException exception) {
                return finishWithoutCommit(operation, key, claimToken, rejected(exception.result()));
            }
        }
        return loadAndValidateRollback(operation, key, reference, claimToken, commitMayHaveSideEffects);
    }

    /** 按 version+checksum 精确取得回滚原文，不能从 domain bundle 反向生成 JSON。 */
    private CompletionStage<RoutePolicyPublicationResult> loadAndValidateRollback(
            Operation operation,
            ActivationIdempotencyKey key,
            ActivationCommitReference reference,
            ActivationClaimToken claimToken,
            AtomicBoolean commitMayHaveSideEffects) {
        RollbackRoutePolicyCommand rollback = operation.rollbackCommand();
        return snapshotStore.loadHistoricalSnapshot(rollback.targetVersion(), rollback.targetChecksum())
                .thenCompose(optional -> {
                    if (optional.isEmpty()) {
                        return finishWithoutCommit(operation, key, claimToken, terminal(
                                ActivationOutcome.SOURCE_UNAVAILABLE,
                                rollback.targetVersion(), rollback.targetChecksum(),
                                "ROLLBACK_HISTORY_NOT_FOUND", clock.instant()));
                    }
                    StoredRoutePolicyDocument stored = optional.get();
                    if (!stored.version().equals(rollback.targetVersion())
                            || !stored.checksum().equals(rollback.targetChecksum())) {
                        return finishWithoutCommit(operation, key, claimToken, terminal(
                                ActivationOutcome.SOURCE_UNAVAILABLE,
                                rollback.targetVersion(), rollback.targetChecksum(),
                                "ROLLBACK_HISTORY_MISMATCH", clock.instant()));
                    }
                    try {
                        ValidatedRoutePolicyDocument document = validationService.validateForActivation(
                                new ValidateRoutePolicyCommand(new com.damai.gateway.application.port.in.routing.RoutePolicyCandidate(
                                        stored.rawJson())));
                        ActivateRoutePolicyCommand command = ActivateRoutePolicyCommand.rollback(
                                rollback.targetVersion(), rollback.targetChecksum(), operation.idempotencyKey());
                        return commitRollback(
                                command, document, operation, key, reference, claimToken, commitMayHaveSideEffects);
                    } catch (RoutePolicyValidationException exception) {
                        return finishWithoutCommit(operation, key, claimToken, rejected(exception.result()));
                    }
                });
    }

    /** 读取持久化最高水位，只有更高 precedence 才能进入 PUBLISH 原子提交。 */
    private CompletionStage<RoutePolicyPublicationResult> admitPublish(
            ActivateRoutePolicyCommand command,
            Operation operation,
            ActivationIdempotencyKey key,
            ActivationCommitReference reference,
            ActivationClaimToken claimToken,
            AtomicBoolean commitMayHaveSideEffects) {
        ValidatedRoutePolicyDocument document = command.validatedDocument();
        return snapshotStore.loadHighestAcceptedVersion().thenCompose(highest -> {
            if (highest.isPresent()) {
                int comparison = DomainValidation.comparePolicyVersions(document.version(), highest.get());
                if (comparison < 0) {
                    return finishWithoutCommit(operation, key, claimToken, terminal(
                            ActivationOutcome.REJECTED, document.version(), document.checksum(),
                            "VERSION_BELOW_HIGHEST_ACCEPTED", clock.instant()));
                }
                // 最高水位端口只返回版本，不能据版本文本推断 checksum；同 precedence 的
                // checksum 判定由 commitPublication 的原子 store 完成，避免应用层错误拒绝同内容重放。
            }
            return commitPublication(command, operation, key, reference, claimToken, commitMayHaveSideEffects);
        });
    }

    /** 提交正常发布；提交返回前不改变进程内 AtomicReference。 */
    private CompletionStage<RoutePolicyPublicationResult> commitPublication(
            ActivateRoutePolicyCommand command,
            Operation operation,
            ActivationIdempotencyKey key,
            ActivationCommitReference reference,
            ActivationClaimToken claimToken,
            AtomicBoolean commitMayHaveSideEffects) {
        ValidatedRoutePolicyDocument document = command.validatedDocument();
        StoredRoutePolicyDocument stored = storedDocument(document);
        // 从调用原子提交开始，客户端异常就可能表示“服务端已提交但响应丢失”；此后不得直接释放 claim。
        commitMayHaveSideEffects.set(true);
        try {
            return snapshotStore.commitPublication(reference, stored, maxHistoryEntries, receiptPolicy)
                    .handle((result, failure) -> failure == null
                            ? finishCommit(operation, key, reference, claimToken, stored, result)
                            : reconcileAmbiguousCommit(
                                    operation, reference, claimToken, unwrap(failure)))
                    .thenCompose(stage -> stage);
        } catch (RuntimeException exception) {
            return reconcileAmbiguousCommit(operation, reference, claimToken, exception);
        }
    }

    /** 提交显式回滚；revision 顺序由 store 管理，不能用 SemVer 阻止旧版本生效。 */
    private CompletionStage<RoutePolicyPublicationResult> commitRollback(
            ActivateRoutePolicyCommand command,
            ValidatedRoutePolicyDocument document,
            Operation operation,
            ActivationIdempotencyKey key,
            ActivationCommitReference reference,
            ActivationClaimToken claimToken,
            AtomicBoolean commitMayHaveSideEffects) {
        StoredRoutePolicyDocument stored = storedDocument(document);
        // 回滚与发布共用同一安全规则：提交调用发出后，异常结果不能证明没有持久化副作用。
        commitMayHaveSideEffects.set(true);
        try {
            return snapshotStore.commitRollback(reference, stored, receiptPolicy)
                    .handle((result, failure) -> failure == null
                            ? finishCommit(operation, key, reference, claimToken, stored, result)
                            : reconcileAmbiguousCommit(
                                    operation, reference, claimToken, unwrap(failure)))
                    .thenCompose(stage -> stage);
        } catch (RuntimeException exception) {
            return reconcileAmbiguousCommit(operation, reference, claimToken, exception);
        }
    }

    /** 将 store 的最终 active snapshot 转成读模型，并以其 revision/time 创建唯一成功结果。 */
    private CompletionStage<RoutePolicyPublicationResult> finishCommit(
            Operation operation,
            ActivationIdempotencyKey key,
            ActivationCommitReference reference,
            ActivationClaimToken claimToken,
            StoredRoutePolicyDocument requestedDocument,
            SnapshotCommitResult commitResult) {
        if (commitResult == null) {
            return failed(new IllegalStateException("snapshot store returned null commit result"));
        }
        if (commitResult.outcome() == SnapshotCommitOutcome.CONFLICT) {
            return finishWithoutCommit(operation, key, claimToken, terminal(
                    ActivationOutcome.CONFLICT, requestedDocument.version(), requestedDocument.checksum(),
                    "SNAPSHOT_COMMIT_CONFLICT", clock.instant()));
        }
        RevisionedActiveSnapshot persisted = commitResult.activeSnapshot().orElseThrow();
        try {
            ValidatedRoutePolicyDocument finalDocument = validateStoredDocument(persisted.activeDocument());
            publishRuntimeSnapshot(persisted, finalDocument);
            ActivationOutcome outcome = commitResult.outcome() == SnapshotCommitOutcome.IDEMPOTENT
                    ? ActivationOutcome.UNCHANGED
                    : operation.mode() == PolicyActivationMode.PUBLISH
                    ? ActivationOutcome.ACTIVATED : ActivationOutcome.ROLLED_BACK;
            RoutePolicyActivationResult activation = terminal(
                    outcome,
                    persisted.activeDocument().version(),
                    persisted.activeDocument().checksum(),
                    outcome.name(),
                    persisted.revision(),
                    persisted.committedAt());
            StoredActivationResult storedResult = storedResult(activation);
            return completeAndReturn(key, operation.fingerprint(), claimToken,
                    storedResult, activation, true);
        } catch (RuntimeException exception) {
            return failed(exception);
        }
    }

    /**
     * 对账提交调用的歧义失败；receipt 是唯一能够证明原子提交已经完成的事实。
     *
     * <p>查询失败或暂未查到 receipt 时保留原 claim 并返回原始异常，等待同一幂等操作后续重试。
     * 这里绝不 release，因为超时后的远端提交仍可能晚于当前客户端观测完成。</p>
     */
    private CompletionStage<RoutePolicyPublicationResult> reconcileAmbiguousCommit(
            Operation operation,
            ActivationCommitReference reference,
            ActivationClaimToken claimToken,
            Throwable commitFailure) {
        try {
            return snapshotStore.loadCommitReceipt(reference)
                    .handle((receipt, receiptFailure) -> {
                        if (receiptFailure != null || receipt == null || receipt.isEmpty()) {
                            return RoutePolicyPublicationService.<RoutePolicyPublicationResult>failed(commitFailure);
                        }
                        return restoreReceipt(operation, reference, claimToken, receipt.get());
                    })
                    .thenCompose(stage -> stage);
        } catch (RuntimeException receiptFailure) {
            return failed(commitFailure);
        }
    }

    /** receipt 恢复使用 receipt 的原始事实；active 已推进时 revision 门控阻止旧快照覆盖新快照。 */
    private CompletionStage<RoutePolicyPublicationResult> restoreReceipt(
            Operation operation,
            ActivationCommitReference reference,
            ActivationClaimToken claimToken,
            SnapshotCommitReceipt receipt) {
        try {
            if (!receipt.reference().equals(reference)) {
                throw new IllegalStateException("commit receipt reference does not match operation");
            }
            ValidatedRoutePolicyDocument document = validateStoredDocument(receipt.finalDocument());
            RevisionedActiveSnapshot persisted = new RevisionedActiveSnapshot(
                    receipt.revision(), receipt.finalDocument(), receipt.committedAt());
            publishRuntimeSnapshot(persisted, document);
            ActivationOutcome outcome = receipt.outcome() == SnapshotCommitOutcome.IDEMPOTENT
                    ? ActivationOutcome.UNCHANGED
                    : operation.mode() == PolicyActivationMode.PUBLISH
                    ? ActivationOutcome.ACTIVATED : ActivationOutcome.ROLLED_BACK;
            RoutePolicyActivationResult activation = terminal(
                    outcome, receipt.finalDocument().version(), receipt.finalDocument().checksum(),
                    outcome.name(), receipt.revision(), receipt.committedAt());
            StoredActivationResult stored = storedResult(activation);
            if (claimToken == null) {
                return completed(RoutePolicyPublicationResult.completed(activation));
            }
            ActivationIdempotencyKey key = new ActivationIdempotencyKey(operation.idempotencyKey().value());
            return completeAndReturn(key, operation.fingerprint(), claimToken, stored, activation, true);
        } catch (RuntimeException exception) {
            return failed(exception);
        }
    }

    /** 完成幂等记录；非持久化终态 complete 失败后才允许 release。 */
    private CompletionStage<RoutePolicyPublicationResult> finishWithoutCommit(
            Operation operation,
            ActivationIdempotencyKey key,
            ActivationClaimToken claimToken,
            RoutePolicyActivationResult result) {
        return completeAndReturn(key, operation.fingerprint(), claimToken, storedResult(result), result, false);
    }

    /** 统一 complete 成功、失败和安全 release 语义。 */
    private CompletionStage<RoutePolicyPublicationResult> completeAndReturn(
            ActivationIdempotencyKey key,
            ActivationOperationFingerprint fingerprint,
            ActivationClaimToken claimToken,
            StoredActivationResult stored,
            RoutePolicyActivationResult result,
            boolean durableCommit) {
        try {
            return idempotencyStore.complete(key, fingerprint, claimToken, stored, idempotencyPolicy)
                    .handle((ignored, failure) -> {
                        if (failure == null || durableCommit) {
                            // 提交成功后 receipt 是恢复依据，complete 异常不得释放 claim 或否定成功事实。
                            return completed(RoutePolicyPublicationResult.completed(result));
                        }
                        return releaseAndFail(key, fingerprint, claimToken, unwrap(failure));
                    }).thenCompose(stage -> stage);
        } catch (RuntimeException exception) {
            if (durableCommit) {
                return completed(RoutePolicyPublicationResult.completed(result));
            }
            return releaseAndFail(key, fingerprint, claimToken, exception);
        }
    }

    /** 没有提交副作用的瞬时失败可释放 claim；release 失败不得掩盖原始故障。 */
    private CompletionStage<RoutePolicyPublicationResult> releaseAndFail(
            ActivationIdempotencyKey key,
            ActivationOperationFingerprint fingerprint,
            ActivationClaimToken claimToken,
            Throwable failure) {
        try {
            return idempotencyStore.release(key, fingerprint, claimToken)
                    .handle((ignored, releaseFailure) -> failedResult(new ClaimReleaseHandledFailure(failure)))
                    .thenCompose(stage -> stage);
        } catch (RuntimeException releaseFailure) {
            return failed(new ClaimReleaseHandledFailure(failure));
        }
    }

    /** 将校验器签发的可信文档转换为不含 domain 的持久化文档。 */
    private static StoredRoutePolicyDocument storedDocument(ValidatedRoutePolicyDocument document) {
        return new StoredRoutePolicyDocument(document.version(), document.checksum(), document.rawJson());
    }

    /** 对 store 返回的最终 raw JSON 重新走完整校验，防止把候选对象冒充提交事实。 */
    private ValidatedRoutePolicyDocument validateStoredDocument(StoredRoutePolicyDocument document) {
        Objects.requireNonNull(document, "stored document must not be null");
        ValidatedRoutePolicyDocument validated = validationService.validateForActivation(
                new ValidateRoutePolicyCommand(new com.damai.gateway.application.port.in.routing.RoutePolicyCandidate(
                        document.rawJson())));
        if (!validated.version().equals(document.version()) || !validated.checksum().equals(document.checksum())) {
            throw new IllegalStateException("stored document metadata does not match its verified raw JSON");
        }
        return validated;
    }

    /** 把校验结果转换成安全拒绝终态，不携带 raw JSON 或 domain bundle。 */
    private RoutePolicyActivationResult rejected(ValidationResult result) {
        return terminal(
                ActivationOutcome.REJECTED,
                result.version().orElse(null),
                result.checksum().orElse(null),
                result.violations().stream().findFirst().map(PolicyViolation::code).orElse("POLICY_INVALID"),
                clock.instant());
    }

    /** 创建不含 revision 的非提交终态。 */
    private static RoutePolicyActivationResult terminal(
            ActivationOutcome outcome, String version, String checksum, String decisionCode, Instant completedAt) {
        return new RoutePolicyActivationResult(outcome, version, checksum, null, decisionCode, completedAt);
    }

    /** 创建携带持久化 revision 和提交时间的成功终态。 */
    private static RoutePolicyActivationResult terminal(
            ActivationOutcome outcome,
            String version,
            String checksum,
            String decisionCode,
            long revision,
            Instant committedAt) {
        return new RoutePolicyActivationResult(outcome, version, checksum, revision, decisionCode, committedAt);
    }

    /** 将公开结果保存为幂等端口使用的同一终态摘要。 */
    private static StoredActivationResult storedResult(RoutePolicyActivationResult result) {
        return new StoredActivationResult(
                result.outcome().name(),
                result.version().orElse(null),
                result.checksum().orElse(null),
                result.revision(),
                result.decisionCode(),
                result.completedAt());
    }

    /** 完成记录重放必须原样保持 outcome、元数据、revision、decisionCode 和时间。 */
    private static RoutePolicyActivationResult replay(StoredActivationResult stored) {
        return new RoutePolicyActivationResult(
                ActivationOutcome.valueOf(stored.outcome()),
                stored.version(),
                stored.checksum(),
                stored.revision().orElse(null),
                stored.decisionCode(),
                stored.completedAt());
    }

    /** 将失败保留为 CompletionStage 异常，避免在响应式/异步路径阻塞等待。 */
    private static <T> CompletionStage<T> failed(Throwable failure) {
        return CompletableFuture.failedFuture(failure);
    }

    /** 将普通值包装为已完成异步结果。 */
    private static <T> CompletionStage<T> completed(T value) {
        return CompletableFuture.completedFuture(value);
    }

    /** 将原始失败包装为发布用例失败 stage。 */
    private static CompletionStage<RoutePolicyPublicationResult> failedResult(Throwable failure) {
        return failed(failure);
    }

    /** CompletableFuture handle 可能包裹 CompletionException，保留最有用的原始原因。 */
    private static Throwable unwrap(Throwable failure) {
        return failure.getCause() == null ? failure : failure.getCause();
    }

    /** 标记已经尝试过 release，避免无提交终态的 complete 失败被外层再次释放。 */
    private static final class ClaimReleaseHandledFailure extends RuntimeException {

        /** 原始操作失败；该异常不向外泄露幂等键、指纹或策略文档。 */
        private final Throwable originalFailure;

        /** 保存原始失败原因，避免安全清理流程改变诊断语义。 */
        private ClaimReleaseHandledFailure(Throwable originalFailure) {
            super("claim release attempted");
            this.originalFailure = originalFailure;
        }

        /** 返回 release 之前的失败原因。 */
        private Throwable originalFailure() {
            return originalFailure;
        }
    }

    /** 一次外部调用的不可变内部上下文，指纹贯穿 claim、提交、complete 和 release。 */
    private record Operation(
            PolicyActivationMode mode,
            PublishRoutePolicyCommand publishCommand,
            RollbackRoutePolicyCommand rollbackCommand,
            IdempotencyKey idempotencyKey,
            ActivationOperationFingerprint fingerprint) {

        /** 校验 PUBLISH/ROLLBACK 载荷互斥，避免内部流程误用普通 bundle。 */
        private Operation {
            if (mode == null || idempotencyKey == null || fingerprint == null) {
                throw new IllegalArgumentException("operation fields must not be null");
            }
            if (mode == PolicyActivationMode.PUBLISH && (publishCommand == null || rollbackCommand != null)) {
                throw new IllegalArgumentException("publish operation payload is invalid");
            }
            if (mode == PolicyActivationMode.ROLLBACK && (rollbackCommand == null || publishCommand != null)) {
                throw new IllegalArgumentException("rollback operation payload is invalid");
            }
        }
    }
}
