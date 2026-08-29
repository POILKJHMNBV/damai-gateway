package com.damai.gateway.application.service.routing;

import com.damai.gateway.application.port.in.routing.IdempotencyKey;
import com.damai.gateway.application.port.in.routing.RoutePolicyCandidate;
import com.damai.gateway.domain.routing.GatewayDefaults;
import com.damai.gateway.domain.routing.RoutePolicyBundle;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.lang.reflect.Modifier;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** 可信策略文档契约测试，证明普通领域 bundle 不能绕过校验直接进入 PUBLISH。 */
class ValidatedRoutePolicyDocumentTest {

    private static final String CHECKSUM = "a".repeat(64);

    @Test
    void validatorIssuedDocumentBindsRawJsonBundleAndVerifiedMetadata() {
        RoutePolicyCandidate candidate = new RoutePolicyCandidate("{\n  \"version\": \"1.0.0\"\n}");
        RoutePolicyBundle bundle = new RoutePolicyBundle(
                "1.0.0", Instant.parse("2026-08-28T00:00:00Z"), CHECKSUM,
                List.of(), Map.of(), Map.of(), Map.of(), Map.of(), new GatewayDefaults());

        ValidatedRoutePolicyDocument document = ValidatedRoutePolicyDocument.issueFromValidator(
                candidate, bundle, "1.0.0", CHECKSUM);
        ActivateRoutePolicyCommand command = new ActivateRoutePolicyCommand(document, "publish-key");

        assertEquals(candidate.json(), document.rawJson());
        assertEquals(bundle, document.bundle());
        assertEquals("1.0.0", document.version());
        assertEquals(CHECKSUM, document.checksum());
        assertEquals(document, command.validatedDocument());
        assertFalse(document.toString().contains(candidate.json()));
        assertThrows(IllegalArgumentException.class, () -> new ActivateRoutePolicyCommand(
                PolicyActivationMode.ROLLBACK, document, "1.0.0", CHECKSUM,
                new IdempotencyKey("rollback-key")));
        assertThrows(IllegalArgumentException.class, () -> ValidatedRoutePolicyDocument.issueFromValidator(
                candidate, bundle, "1.0.1", CHECKSUM));
        assertThrows(IllegalArgumentException.class, () -> ValidatedRoutePolicyDocument.issueFromValidator(
                candidate, bundle, "1.0.0", "b".repeat(64)));
    }

    @Test
    void validatorIssuerIsNotPubliclyCallableOutsideRoutingBoundary() throws Exception {
        java.lang.reflect.Method issuer = ValidatedRoutePolicyDocument.class.getDeclaredMethod(
                "issueFromValidator", RoutePolicyCandidate.class, RoutePolicyBundle.class, String.class, String.class);

        assertFalse(Modifier.isPublic(ValidatedRoutePolicyDocument.class.getModifiers()));
        assertFalse(Modifier.isPublic(issuer.getModifiers()));
        assertFalse(Modifier.isProtected(issuer.getModifiers()));
        for (java.lang.reflect.Constructor<?> constructor : ValidatedRoutePolicyDocument.class.getDeclaredConstructors()) {
            assertFalse(Modifier.isPublic(constructor.getModifiers()));
            assertFalse(Modifier.isProtected(constructor.getModifiers()));
        }
    }
}
