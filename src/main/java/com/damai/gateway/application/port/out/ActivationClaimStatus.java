package com.damai.gateway.application.port.out;

/** 激活幂等键原子占用的稳定结果。 */
public enum ActivationClaimStatus {
    /** 当前调用首次占用该幂等键，可以继续执行。 */
    CLAIMED,
    /** 相同请求仍在处理中，调用方不得重复执行副作用。 */
    IN_PROGRESS,
    /** 相同请求已经完成，可以返回已保存结果。 */
    COMPLETED,
    /** 相同幂等键曾绑定不同请求指纹，必须返回冲突。 */
    CONFLICT
}
