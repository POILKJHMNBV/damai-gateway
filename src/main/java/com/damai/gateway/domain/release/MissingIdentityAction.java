package com.damai.gateway.domain.release;

/** 无法取得任何稳定灰度身份时的处置方式。 */
public enum MissingIdentityAction {
    /** 回到稳定版本，生产环境默认使用。 */
    STABLE,
    /** 拒绝请求，适用于必须具备稳定身份的内部策略。 */
    REJECT,
    /** 随机选择版本，会降低会话稳定性，生产环境不应默认使用。 */
    RANDOM
}
