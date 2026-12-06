package top.cywu.magicops.http;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import top.cywu.magicops.http.model.HttpTarget;
import top.cywu.magicops.http.registry.HttpTargetRegistry;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;

/**
 * HTTP 客户端服务。通过已注册目标系统执行 HTTP 请求。
 *
 * <p>规则：
 * <ul>
 *   <li>脚本不能调用任意 URL</li>
 *   <li>目标系统必须已注册</li>
 *   <li>路径必须在 allowlist 内</li>
 *   <li>支持超时、重试和熔断</li>
 * </ul>
 *
 * <p>重试与熔断（切片 48，F1）：
 * <ul>
 *   <li>重试只对连接失败和 5xx 重试幂等方法（GET/PUT/DELETE），指数退避（250ms 起翻倍），默认 2 次，
 *       可按目标配置（{@code retry} 条目）；4xx 不重试——服务器已经给了明确答复。</li>
 *   <li>熔断：连续 {@code failureThreshold}（默认 5）次失败即打开，{@code openSeconds}（默认 30）秒后半开，
 *       半开的第一 个请求决定闭合或再次打开。失败包括 IO 异常和 5xx。</li>
 * </ul>
 */
@Service
public class HttpClientService {

    private static final Logger log = LoggerFactory.getLogger(HttpClientService.class);
    private static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(30);
    private static final int DEFAULT_RETRY_ATTEMPTS = 2;
    private static final int DEFAULT_FAILURE_THRESHOLD = 5;
    private static final int DEFAULT_OPEN_SECONDS = 30;
    private static final Duration BACKOFF_BASE = Duration.ofMillis(250);
    private static final int DEFAULT_MAX_RETRIES = 10;

    private final HttpTargetRegistry registry;
    private final HttpClient httpClient;
    /** 供测试注入同步重试间隔。 */
    private final Sleeper sleeper;

    /** 每个目标的熔断器。 */
    private final java.util.concurrent.ConcurrentHashMap<String, CircuitBreaker> breakers =
            new java.util.concurrent.ConcurrentHashMap<>();

    @org.springframework.beans.factory.annotation.Autowired
    public HttpClientService(HttpTargetRegistry registry) {
        this(registry, Thread::sleep);
    }

    HttpClientService(HttpTargetRegistry registry, Sleeper sleeper) {
        this.registry = registry;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(DEFAULT_TIMEOUT)
                .build();
        this.sleeper = sleeper;
    }

    /** 测试可注入的等待函数。 */
    @FunctionalInterface
    interface Sleeper {
        void sleep(Duration duration) throws InterruptedException;
    }

    /**
     * 向已注册目标发送 HTTP 请求。
     *
     * @param targetId 目标 ID
     * @param path     请求路径（必须在 allowlist 内）
     * @param method   HTTP 方法
     * @param body     请求体（可为 null）
     * @param headers  额外请求头
     * @param traceId  追踪 ID（透传）
     * @return HTTP 响应结果
     */
    public HttpResponseResult execute(String targetId, String path, String method,
                                      String body, Map<String, String> headers,
                                      String traceId) {
        // 1. 检查目标是否已注册
        HttpTarget target = registry.getTarget(targetId)
                .orElseThrow(() -> new IllegalArgumentException("目标未注册: " + targetId));

        // 2. 检查路径是否在 allowlist 内
        if (!target.isPathAllowed(path)) {
            throw new IllegalArgumentException("路径不在 allowlist 内: " + path);
        }

        // 3. 构建请求
        String url = target.baseUrl() + path;
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(DEFAULT_TIMEOUT)
                .header("Content-Type", "application/json")
                .header("X-Trace-Id", traceId);

        // 添加额外请求头
        if (headers != null) {
            headers.forEach(builder::header);
        }

        // 设置 HTTP 方法
        HttpRequest.BodyPublisher bodyPublisher = body != null
                ? HttpRequest.BodyPublishers.ofString(body)
                : HttpRequest.BodyPublishers.noBody();

        switch (method.toUpperCase()) {
            case "GET" -> builder.GET();
            case "POST" -> builder.POST(bodyPublisher);
            case "PUT" -> builder.PUT(bodyPublisher);
            case "DELETE" -> builder.DELETE();
            default -> throw new IllegalArgumentException("不支持的 HTTP 方法: " + method);
        }

        // 4. 熔断打开时不再发出请求
        CircuitBreaker breaker = breakers.computeIfAbsent(targetId, k -> new CircuitBreaker());
        if (!breaker.allowRequest()) {
            return new HttpResponseResult(0, null, 0, false,
                    "目标 " + targetId + " 熔断打开，拒绝请求");
        }

        // 5. 带重试地发送请求
        boolean retriableMethod = isRetriableMethod(method);
        int attempts = retryAttempts(target);
        long startTime = System.currentTimeMillis();
        String lastError = null;
        for (int attempt = 0; attempt <= attempts; attempt++) {
            try {
                HttpResponse<String> response = httpClient.send(builder.build(),
                        HttpResponse.BodyHandlers.ofString());
                int status = response.statusCode();
                if (retriableMethod && isRetryableStatus(status) && attempt < attempts) {
                    if (backoff(targetId, attempt, status, traceId)) {
                        continue;
                    }
                    break; // 等待被中断：不再重试，按当前结果返回
                }
                long duration = System.currentTimeMillis() - startTime;
                log.info("http_request targetId={} path={} method={} status={} durationMs={} attempt={} traceId={}",
                        targetId, path, method, status, duration, attempt + 1, traceId);
                boolean failure = status >= 500;
                breaker.record(failure);
                return new HttpResponseResult(status, response.body(), duration, !failure, null);
            } catch (Exception e) {
                lastError = e.getClass().getSimpleName() + ": " + e.getMessage();
                if (retriableMethod && attempt < attempts && backoff(targetId, attempt, 0, traceId)) {
                    continue;
                }
                break;
            }
        }
        long duration = System.currentTimeMillis() - startTime;
        log.error("http_request_failed targetId={} path={} attempts={} traceId={}",
                targetId, path, attempts + 1, traceId);
        breaker.record(true);
        return new HttpResponseResult(0, null, duration, false, lastError);
    }

    private static boolean isRetriableMethod(String method) {
        return method != null && !"POST".equalsIgnoreCase(method);
    }

    private static boolean isRetryableStatus(int status) {
        return status >= 500;
    }

    /** 请求失败后的退避等待；重试间隔满 250ms 翻倍，目标可通过 {@code retry} 配置。 */
    /** 退避等待；返回 false 表示等待被中断，调用方应停止重试。 */
    private boolean backoff(String targetId, int attempt, int status, String traceId) {
        long millis = BACKOFF_BASE.toMillis() << attempt;
        log.warn("http_retry targetId={} nextAttempt={} backoffMs={} lastStatus={} traceId={}",
                targetId, attempt + 2, millis, status, traceId);
        try {
            sleeper.sleep(Duration.ofMillis(millis));
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    /** 从目标的 retry 配置读重试次数（0 到 10），无配置时为默认 2 次。 */
    private static int retryAttempts(HttpTarget target) {
        if (target == null) {
            return DEFAULT_RETRY_ATTEMPTS;
        }
        Object raw = target.retry() == null ? null : target.retry().get("attempts");
        if (raw instanceof Number number) {
            return Math.min(Math.max(number.intValue(), 0), DEFAULT_MAX_RETRIES);
        }
        return DEFAULT_RETRY_ATTEMPTS;
    }

    /**
     * 每目标的熔断器：连续失败达阈值即打开，冷却后半开试探。线程安全。
     */
    static final class CircuitBreaker {
        private final int threshold;
        private final long openMillis;
        private final Object lock = new Object();
        private int consecutiveFailures;
        private long openedAt;

        CircuitBreaker() {
            this(DEFAULT_FAILURE_THRESHOLD, DEFAULT_OPEN_SECONDS * 1000L);
        }

        CircuitBreaker(int threshold, long openMillis) {
            this.threshold = threshold;
            this.openMillis = openMillis;
        }

        boolean allowRequest() {
            synchronized (lock) {
                if (openedAt == 0) {
                    return true;
                }
                if (System.currentTimeMillis() - openedAt >= openMillis) {
                    openedAt = 0; // 半开：放行一个请求试探
                    return true;
                }
                return false;
            }
        }

        void record(boolean failure) {
            synchronized (lock) {
                if (failure) {
                    if (++consecutiveFailures >= threshold) {
                        openedAt = System.currentTimeMillis();
                    }
                } else {
                    consecutiveFailures = 0;
                }
            }
        }

        boolean isOpen() {
            synchronized (lock) {
                return openedAt != 0;
            }
        }
    }

    /**
     * HTTP 响应结果。
     */
    public record HttpResponseResult(
            int statusCode,
            String body,
            long durationMs,
            boolean success,
            String errorMessage
    ) {}
}
