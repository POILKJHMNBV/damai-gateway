package com.damai.gateway.application.service.routing;

import com.damai.gateway.application.port.in.routing.PublishRoutePolicyCommand;
import com.damai.gateway.application.port.in.routing.RollbackRoutePolicyCommand;
import com.damai.gateway.application.port.out.ActivationOperationFingerprint;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/**
 * 生成激活操作指纹的包内工具；固定 V1 域并使用长度前缀消除字段边界歧义。
 */
final class ActivationOperationFingerprintFactory {

    /** 指纹预映像的固定协议域；它把发布操作与其他 SHA-256 用途隔离。 */
    private static final String DOMAIN = "damai.gateway.route-policy.activation.v1";

    /** 工具类不允许实例化。 */
    private ActivationOperationFingerprintFactory() {}

    /** 按模式和精确 raw JSON 生成发布指纹，绝不先解析或重排候选文本。 */
    static ActivationOperationFingerprint publish(PublishRoutePolicyCommand command) {
        return hash(ListFrame.of(DOMAIN, "PUBLISH", command.candidate().json()));
    }

    /** 按模式、严格版本和小写 checksum 生成回滚指纹。 */
    static ActivationOperationFingerprint rollback(RollbackRoutePolicyCommand command) {
        return hash(ListFrame.of(DOMAIN, "ROLLBACK", command.targetVersion(), command.targetChecksum()));
    }

    /**
     * 每个字段使用无符号语义的 4-byte big-endian 长度；长度超出 int 边界时拒绝，防止帧截断。
     */
    private static ActivationOperationFingerprint hash(ListFrame frame) {
        return new ActivationOperationFingerprint(digestHex(frame.bytes()));
    }

    /** 统一产生小写 SHA-256 摘要，只用于确定性操作指纹。 */
    private static String digestHex(byte[] bytes) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes);
            StringBuilder hex = new StringBuilder(digest.length * 2);
            for (byte value : digest) {
                hex.append(Character.forDigit((value >>> 4) & 0x0f, 16));
                hex.append(Character.forDigit(value & 0x0f, 16));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is required by the runtime", exception);
        }
    }

    /** 只在包内表达确定性字段帧，防止调用方退回无边界字符串拼接。 */
    private record ListFrame(byte[] bytes) {

        /** 用长度前缀编码字段；UTF-8 字节是精确载荷，不能按字符数计长。 */
        static ListFrame of(String... values) {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            for (String value : values) {
                byte[] encoded = value.getBytes(StandardCharsets.UTF_8);
                output.writeBytes(ByteBuffer.allocate(Integer.BYTES).putInt(encoded.length).array());
                output.writeBytes(encoded);
            }
            return new ListFrame(output.toByteArray());
        }
    }
}
