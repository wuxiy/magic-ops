package top.cywu.magicops.crypto.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.util.concurrent.ConcurrentHashMap;

import javax.crypto.Cipher;

/**
 * RSA 加解密（切片 50，E3）。`security-and-governance.md` 第一阶段加解密围绕接口适配需求，
 * 其中 RSA 一项此前缺失。接口适配里 RSA 的用法是密钥协商级别的小数据保护
 * （如交换对称密钥），不是整段报文加密：RSA-OAEP 单块上限与密钥长度挂钩，
 * 大报文仍走 {@link CryptoService} 的 AES-GCM。
 *
 * <p>密钥是 Base64（PKCS8/X509），与签名密钥的编码格式一致；keyId 独立注册。
 */
@Service
public class RsaCryptoService {

    private static final Logger log = LoggerFactory.getLogger(RsaCryptoService.class);
    /** RSA-OAEP with SHA-256：OAEP 是当前唯一推荐的 RSA 加密填充。 */
    private static final String TRANSFORMATION = "RSA/ECB/OAEPWithSHA-256AndMGF1Padding";

    private final ConcurrentHashMap<String, PublicKey> publicKeys = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, PrivateKey> privateKeys = new ConcurrentHashMap<>();

    /**
     * 注册一对 RSA 密钥（发送与接收可以各注册一半）。
     */
    public void registerKeyPair(String keyId, String publicKeyB64, String privateKeyB64) {
        if (publicKeyB64 != null && !publicKeyB64.isBlank()) {
            publicKeys.put(keyId, loadPublicKey(publicKeyB64));
        }
        if (privateKeyB64 != null && !privateKeyB64.isBlank()) {
            privateKeys.put(keyId, loadPrivateKey(privateKeyB64));
        }
        log.info("rsa_key_registered keyId={} public={} private={}", keyId,
                publicKeys.containsKey(keyId), privateKeys.containsKey(keyId));
    }

    /**
     * 用公钥加密。Base64 输出。明文长度受密钥长度限制（2048 位密钥最多 190 字节）。
     */
    public String encrypt(String keyId, String plaintext) {
        PublicKey key = publicKeys.get(keyId);
        if (key == null) {
            throw new IllegalStateException("未注册 RSA 公钥: " + keyId);
        }
        try {
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, key);
            return Base64.getEncoder().encodeToString(cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("RSA 加密失败: " + e.getMessage(), e);
        }
    }

    /**
     * 用私钥解密 {@link #encrypt(String, String)} 的输出。
     */
    public String decrypt(String keyId, String ciphertext) {
        PrivateKey key = privateKeys.get(keyId);
        if (key == null) {
            throw new IllegalStateException("未注册 RSA 私钥: " + keyId);
        }
        try {
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, key);
            return new String(cipher.doFinal(Base64.getDecoder().decode(ciphertext)), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            throw new IllegalStateException("RSA 解密失败: " + e.getMessage(), e);
        }
    }

    public boolean hasPublicKey(String keyId) {
        return publicKeys.containsKey(keyId);
    }

    public boolean hasPrivateKey(String keyId) {
        return privateKeys.containsKey(keyId);
    }

    private static PublicKey loadPublicKey(String base64) {
        try {
            return KeyFactory.getInstance("RSA")
                    .generatePublic(new X509EncodedKeySpec(Base64.getDecoder().decode(base64)));
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            throw new IllegalStateException("RSA 公钥无法解析", e);
        }
    }

    private static PrivateKey loadPrivateKey(String base64) {
        try {
            return KeyFactory.getInstance("RSA")
                    .generatePrivate(new PKCS8EncodedKeySpec(Base64.getDecoder().decode(base64)));
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            throw new IllegalStateException("RSA 私钥无法解析", e);
        }
    }
}
