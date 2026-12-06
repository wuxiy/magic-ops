package top.cywu.magicops.crypto.service;

import org.junit.jupiter.api.Test;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.*;

/** 切片 50（E3）：RSA-OAEP 加解密。 */
class RsaCryptoServiceTest {

    private static KeyPair rsaKeyPair() throws Exception {
        KeyPairGenerator gen = KeyPairGenerator.getInstance("RSA");
        gen.initialize(2048);
        return gen.generateKeyPair();
    }

    private static String publicB64(KeyPair pair) {
        return Base64.getEncoder().encodeToString(pair.getPublic().getEncoded());
    }

    private static String privateB64(KeyPair pair) {
        return Base64.getEncoder().encodeToString(pair.getPrivate().getEncoded());
    }

    @Test
    void roundTrip() throws Exception {
        KeyPair pair = rsaKeyPair();
        RsaCryptoService sender = new RsaCryptoService();
        RsaCryptoService receiver = new RsaCryptoService();
        sender.registerKeyPair("exchange-1", publicB64(pair), null);
        receiver.registerKeyPair("exchange-1", null, privateB64(pair));

        String secret = "{{PASSWORD_wk6fjq3n}}";
        String ciphertext = sender.encrypt("exchange-1", secret);

        assertNotEquals(secret, ciphertext);
        assertEquals(secret, receiver.decrypt("exchange-1", ciphertext));
    }

    @Test
    void eachEncryptionUsesRandomPadding_soCiphertextsDiffer() throws Exception {
        KeyPair pair = rsaKeyPair();
        RsaCryptoService service = new RsaCryptoService();
        service.registerKeyPair("k", publicB64(pair), privateB64(pair));

        assertNotEquals(service.encrypt("k", "same"), service.encrypt("k", "same"),
                "OAEP 填充随机，同一明文两次加密的密文不同");
    }

    @Test
    void wrongKeyOrTamperedCiphertext_fails() throws Exception {
        KeyPair pairA = rsaKeyPair();
        KeyPair pairB = rsaKeyPair();
        RsaCryptoService service = new RsaCryptoService();
        service.registerKeyPair("a", publicB64(pairA), privateB64(pairA));
        service.registerKeyPair("b", publicB64(pairB), privateB64(pairB));

        String ciphertext = service.encrypt("a", "secret");
        assertThrows(IllegalStateException.class, () -> service.decrypt("b", ciphertext),
                "另一把私钥解不开");

        byte[] bytes = Base64.getDecoder().decode(ciphertext);
        bytes[bytes.length - 1] ^= 1;
        String tampered = Base64.getEncoder().encodeToString(bytes);
        assertThrows(IllegalStateException.class, () -> service.decrypt("a", tampered), "篡改后解密失败");
    }

    @Test
    void unregisteredOrInvalidKeys_failFast() throws Exception {
        KeyPair pair = rsaKeyPair();
        RsaCryptoService service = new RsaCryptoService();

        assertThrows(IllegalStateException.class, () -> service.encrypt("missing", "x"), "未注册公钥");
        service.registerKeyPair("k", publicB64(pair), privateB64(pair));
        assertThrows(IllegalStateException.class, () -> service.decrypt("k", "not-base64!"));
        assertThrows(IllegalStateException.class, () -> new RsaCryptoService()
                .registerKeyPair("bad", "not-a-key", null));
    }

    @Test
    void halvesCanBeRegisteredIndependently() throws Exception {
        KeyPair pair = rsaKeyPair();
        RsaCryptoService senderOnly = new RsaCryptoService();
        senderOnly.registerKeyPair("exchange", publicB64(pair), null);
        RsaCryptoService receiverOnly = new RsaCryptoService();
        receiverOnly.registerKeyPair("exchange", null, privateB64(pair));

        assertTrue(senderOnly.hasPublicKey("exchange"));
        assertFalse(senderOnly.hasPrivateKey("exchange"));
        assertTrue(receiverOnly.hasPrivateKey("exchange"));
        assertFalse(receiverOnly.hasPublicKey("exchange"));
        assertThrows(IllegalStateException.class, () -> senderOnly.decrypt("exchange", "x"),
                "发送侧没有私钥，不能解密");
    }
}
