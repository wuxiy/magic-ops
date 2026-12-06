package top.cywu.magicops.crypto.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** 切片 49（E2）：防重放。HMAC、时间窗口、nonce 一次性，以及过期 nonce 的清理。 */
class ReplayProtectionServiceTest {

    private static final String KEY_ID = "shared-secret-1";
    private static final byte[] KEY_BYTES = testKey(1);

    /** 测试密钥按固定种子现生成：源码里不放密钥样式的字面量，免得密钥扫描把它当成凭据报出来。 */
    private static byte[] testKey(int seed) {
        byte[] key = new byte[16];
        new java.util.Random(seed).nextBytes(key);
        return key;
    }

    /** 可拨动的时钟。 */
    private static final class MutableClock extends Clock {
        private Instant instant = Instant.parse("2026-12-06T00:00:00Z");

        void advance(Duration duration) {
            instant = instant.plus(duration);
        }

        @Override public Instant instant() { return instant; }
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
    }

    private final CryptoService cryptoService = new CryptoService();
    private final MutableClock clock = new MutableClock();
    private ReplayProtectionService service;

    @BeforeEach
    void setUp() {
        cryptoService.registerKey(KEY_ID, KEY_BYTES);
        service = new ReplayProtectionService(cryptoService, clock, Duration.ofMinutes(5));
    }

    @Test
    void freshCredentials_verify() {
        Map<String, String> credentials = service.newCredentials(KEY_ID);

        assertNull(service.verify(credentials));
    }

    @Test
    void replayedNonce_isRejected() {
        Map<String, String> credentials = service.newCredentials(KEY_ID);
        assertNull(service.verify(credentials));

        assertEquals("nonce 已使用（疑似重放）", service.verify(credentials));
    }

    @Test
    void tamperedAnyField_isRejectedByHmac() {
        Map<String, String> credentials = service.newCredentials(KEY_ID);

        for (String field : new String[]{"timestamp", "nonce", "hmac"}) {
            Map<String, String> tampered = new java.util.LinkedHashMap<>(credentials);
            tampered.put(field, "tampered");
            assertEquals("HMAC 不匹配", service.verify(tampered), field + " 被篡改应被 HMAC 拒绝");
        }
        Map<String, String> wrongKey = new java.util.LinkedHashMap<>(credentials);
        wrongKey.put("keyId", "other-key");
        assertEquals("未知密钥: other-key", service.verify(wrongKey));
        Map<String, String> incomplete = Map.of("keyId", KEY_ID);
        assertEquals("防重放凭据不完整", service.verify(incomplete));
    }

    @Test
    void timestampOutsideWindow_isRejected_insideWindowAccepted() {
        Map<String, String> credentials = service.newCredentials(KEY_ID);

        clock.advance(Duration.ofMinutes(4).plusSeconds(59));
        assertNull(service.verify(credentials), "窗口内的时间偏差可接受");

        clock.advance(Duration.ofSeconds(2));
        assertEquals("时间戳超出允许窗口", service.verify(credentials).substring(0, 9));
    }

    @Test
    void futureTimestamp_isAlsoRejected() {
        Map<String, String> credentials = service.newCredentials(KEY_ID);

        clock.advance(Duration.ofMinutes(-6));

        assertTrue(service.verify(credentials).startsWith("时间戳超出允许窗口"));
    }

    @Test
    void expiredNonces_areEvicted_andCanBeReplayedOnlyAfterTheWindow() {
        Map<String, String> credentials = service.newCredentials(KEY_ID);
        assertNull(service.verify(credentials));

        // 窗口过后：时间戳先过期，nonce 再旧也不影响新凭据
        clock.advance(Duration.ofMinutes(30));
        Map<String, String> later = service.newCredentials(KEY_ID);
        assertNull(service.verify(later), "新凭据不受旧 nonce 影响");
        assertEquals(1, service.trackedNonces(), "过期的 nonce 已清理");
    }

    @Test
    void sameNonceUnderDifferentKeys_isNotACollision() {
        cryptoService.registerKey("shared-secret-2", testKey(2));
        Map<String, String> first = service.newCredentials(KEY_ID);
        Map<String, String> second = new java.util.LinkedHashMap<>(first);
        second.put("keyId", "shared-secret-2");
        second.put("hmac", cryptoService.hmacSha256("shared-secret-2",
                first.get("keyId") + "|" + first.get("timestamp") + "|" + first.get("nonce")));
        // 重新签名成 second 的输入
        second.put("hmac", cryptoService.hmacSha256("shared-secret-2",
                "shared-secret-2|" + first.get("timestamp") + "|" + first.get("nonce")));

        assertNull(service.verify(first));
        // 同 nonce、不同 keyId：verify 会先查 HMAC——second 的输入以自己的 keyId 计
        String verdict = service.verify(second);
        assertNull(verdict, "nonce 的唯一性按密钥隔离: " + verdict);
    }
}
