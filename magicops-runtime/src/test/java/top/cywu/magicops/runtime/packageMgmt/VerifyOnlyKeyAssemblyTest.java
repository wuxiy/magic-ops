package top.cywu.magicops.runtime.packageMgmt;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import top.cywu.magicops.sign.SigningService;
import top.cywu.magicops.sign.key.KeyProvider;
import top.cywu.magicops.sign.model.PackageManifest;
import top.cywu.magicops.sign.model.PublishPackage;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 切片 44（E1）：Runtime 只持有公钥验签材料（ADR 0001）。
 *
 * <p>以生产等价的密钥配置（不允许临时密钥、不配置 KeyStore）只提供公钥启动 Runtime：
 * 应用能启动，能验签发布包，并且进程里取不到私钥。
 */
@SpringBootTest(properties = {
        "magicops.runtime.push-secret=deact-secret",
        "MAGICOPS_ENVIRONMENT=development",
        "magicops.sign.allow-ephemeral-keys=false",
        "magicops.sign.keystore.path=",
        "MAGICOPS_PRIVATE_KEY=",
        "MAGICOPS_KEY_ID=verify-only-test"
})
class VerifyOnlyKeyAssemblyTest {

    /** 签名方（Console）持有的密钥对；Runtime 只拿到其中的公钥。 */
    private static final KeyPair SIGNING_KEYS = generate();

    @Autowired
    private KeyProvider keyProvider;

    @Autowired
    private SigningService signingService;

    @DynamicPropertySource
    static void publicKeyOnly(DynamicPropertyRegistry registry) {
        registry.add("MAGICOPS_PUBLIC_KEY",
                () -> Base64.getEncoder().encodeToString(SIGNING_KEYS.getPublic().getEncoded()));
    }

    private static KeyPair generate() {
        try {
            KeyPairGenerator gen = KeyPairGenerator.getInstance("RSA");
            gen.initialize(2048);
            return gen.generateKeyPair();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private PublishPackage signedPackage(Map<String, Object> metadata, boolean tamper) {
        PackageManifest manifest = new PackageManifest("hospital-a", "production", "1.0.0", "1.0.0", "operator",
                Instant.parse("2026-12-06T00:00:00Z"), "verify-only-test", List.of(),
                signingService.hashMetadata(metadata), "policy-hash", "SHA256withRSA", null);
        byte[] signature = signingService.sign(
                signingService.buildSigningInput(manifest, metadata, Map.of()), SIGNING_KEYS.getPrivate());
        if (tamper) {
            signature[signature.length - 1] ^= 1;
        }
        return new PublishPackage(manifest, Map.of(), metadata, Map.of(), signature);
    }

    @Test
    void runtimeStartsWithPublicKeyOnly_andVerifiesPackagesSignedByTheConsole() {
        assertFalse(keyProvider.hasPrivateKey(), "Runtime 不持有签名私钥");
        assertEquals(SIGNING_KEYS.getPublic(), keyProvider.getPublicKey());
        assertEquals("verify-only-test", keyProvider.getKeyId());
        assertTrue(keyProvider.isTrustedKeyId("verify-only-test"));

        Map<String, Object> metadata = Map.of("environment", "production", "scriptCount", 1);
        assertTrue(signingService.verifyPackage(signedPackage(metadata, false), keyProvider.getPublicKey()),
                "Console 用私钥签的发布包能验过");
        assertFalse(signingService.verifyPackage(signedPackage(metadata, true), keyProvider.getPublicKey()),
                "篡改签名后验签失败");
    }

    @Test
    void privateKeyIsNotHeld_signingFailsExplicitly() {
        IllegalStateException ex = assertThrows(IllegalStateException.class, keyProvider::getPrivateKey);
        assertTrue(ex.getMessage().contains("不能签名"), ex.getMessage());
    }
}
