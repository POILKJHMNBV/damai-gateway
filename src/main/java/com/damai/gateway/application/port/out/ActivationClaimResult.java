package com.damai.gateway.application.port.out;

import java.util.Optional;

/**
 * 激活幂等键占用结果；只有已完成的同请求重放会携带先前结果。
 *
 * @param status 占用结果
 * @param claimToken 仅 CLAIMED owner 获得的不透明 fencing token
 * @param completedResult 已完成请求的结果摘要
 */
public record ActivationClaimResult(
        ActivationClaimStatus status,
        Optional<ActivationClaimToken> claimToken,
        Optional<StoredActivationResult> completedResult) {

    /** 创建占用结果并保证状态与结果载荷一致。 */
    public ActivationClaimResult {
        if (status == null || claimToken == null || completedResult == null) {
            throw new IllegalArgumentException("status, claimToken and completedResult must not be null");
        }
        if ((status == ActivationClaimStatus.CLAIMED) != claimToken.isPresent()) {
            throw new IllegalArgumentException("only CLAIMED results must carry a claim token");
        }
        if ((status == ActivationClaimStatus.COMPLETED) != completedResult.isPresent()) {
            throw new IllegalArgumentException("only COMPLETED claims may carry a stored result");
        }
    }
}
