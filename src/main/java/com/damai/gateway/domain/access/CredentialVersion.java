package com.damai.gateway.domain.access;

import com.damai.gateway.domain.DomainValidation;

/**
 * 可稳定参与缓存键和轮换决策的凭证版本值对象。
 *
 * @param value 非空的凭证版本标识
 */
public record CredentialVersion(String value) implements Comparable<CredentialVersion> {

    /** 创建凭证版本并去除首尾空白。 */
    public CredentialVersion {
        value = DomainValidation.requiredText("credential version", value);
    }

    /** 按版本标识的字典顺序比较，用于确定性排序，不表达语义版本先后。 */
    @Override
    public int compareTo(CredentialVersion other) {
        return value.compareTo(other.value);
    }
}
