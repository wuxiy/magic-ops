package top.cywu.magicops.crypto.service;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 防重放校验（切片 49，E2）。给外部调用的请求加时间戳和 HMAC 后，接收方在这里校验：
 * <ol>
 *   <li>HMAC 匹配（证明请求未被篡改，且持有共享密钥）；</li>
 *   <li>时间戳在允许的窗口内（默认 ±5 分钟，`security-and-governance.md` 的接口适配安全约束）；</li>
 *   <li>nonce 没有用过（同一密钥下每个 nonce 只接受一次）。</li>
 * </ol>
 *
 * <p>已见过的 nonce 在内存里保留“窗口长度 + 缓冲”，之后清理：重放只有在时间窗口内才可能发生，
 * 过期的 nonce 会先被时间戳检查拒绝，不需要永久保存。
 *
 * <p>HMAC 的签名输入是 {@code keyId|timestamp|nonce} 三段拼接（{@link #signingInput}），
 * 调用方直接用 {@link #newCredentials(String)} 生成整套凭据，接收方 {@link #verify(Map)}。
 */
public class ReplayProtectionService {

    /** nonce 在两个维度上唯一：密钥 + nonce。同一密钥内的 nonce 不允许重复使用。 */
    private record Key(String keyId, String nonce) {
    }

    private final CryptoService cryptoService;
    private final Clock clock;
    private final Duration window;
    /** nonce 首次出现的时间，用于过期清理。 */
    private final Map<Key, Long> seenAt = new ConcurrentHashMap<>();

    public ReplayProtectionService(CryptoService cryptoService) {
        this(cryptoService, Clock.systemUTC(), Duration.ofMinutes(5));
    }

    ReplayProtectionService(CryptoService cryptoService, Clock clock, Duration window) {
        this.cryptoService = cryptoService;
        this.clock = clock;
        this.window = window;
    }

    /**
     * 生成一次调用的防重放凭据：时间戳、nonce 和覆盖三者的 HMAC。
     * 调用方把三个值随请求发送。
     */
    public Map<String, String> newCredentials(String keyId) {
        String timestamp = String.valueOf(clock.instant().toEpochMilli());
        String nonce = java.util.UUID.randomUUID().toString();
        String mac = cryptoService.hmacSha256(keyId, signingInput(keyId, timestamp, nonce));
        Map<String, String> credentials = new LinkedHashMap<>();
        credentials.put("keyId", keyId);
        credentials.put("timestamp", timestamp);
        credentials.put("nonce", nonce);
        credentials.put("hmac", mac);
        return credentials;
    }

    /**
     * 校验防重放凭据。
     *
     * @return 通过时返回 {@code null}；否则返回拒绝原因（给审计或错误响应用）
     */
    public String verify(Map<String, String> credentials) {
        String keyId = credentials.get("keyId");
        String timestamp = credentials.get("timestamp");
        String nonce = credentials.get("nonce");
        String mac = credentials.get("hmac");
        if (keyId == null || timestamp == null || nonce == null || mac == null) {
            return "防重放凭据不完整";
        }
        if (!cryptoService.hasKey(keyId)) {
            return "未知密钥: " + keyId;
        }
        if (!cryptoService.verifyHmac(keyId, signingInput(keyId, timestamp, nonce), mac)) {
            return "HMAC 不匹配";
        }
        long requestTime;
        try {
            requestTime = Long.parseLong(timestamp);
        } catch (NumberFormatException e) {
            return "时间戳不合法";
        }
        long drift = Math.abs(clock.instant().toEpochMilli() - requestTime);
        if (drift > window.toMillis()) {
            return "时间戳超出允许窗口: " + drift + "ms";
        }
        Key key = new Key(keyId, nonce);
        long now = clock.instant().toEpochMilli();
        if (seenAt.putIfAbsent(key, now) != null) {
            return "nonce 已使用（疑似重放）";
        }
        evictExpired(now);
        return null;
    }

    /** 签名输入：三个字段按固定顺序拼接。 */
    private static String signingInput(String keyId, String timestamp, String nonce) {
        return keyId + "|" + timestamp + "|" + nonce;
    }

    private void evictExpired(long now) {
        long keepUntil = window.toMillis() + window.toMillis();
        seenAt.entrySet().removeIf(entry -> now - entry.getValue() > keepUntil);
    }

    /** 测试用：当前记录的 nonce 数量。 */
    int trackedNonces() {
        return seenAt.size();
    }
}
