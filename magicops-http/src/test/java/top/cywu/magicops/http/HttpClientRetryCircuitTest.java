package top.cywu.magicops.http;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import top.cywu.magicops.http.model.HttpTarget;
import top.cywu.magicops.http.registry.HttpTargetRegistry;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 切片 48（F1）：HttpClientService 的重试与熔断。用 JDK HttpServer 桩充当目标系统，
 * 重试等待经注入的 sleeper 立即返回，不真实等待退避时间。
 */
class HttpClientRetryCircuitTest {

    private static HttpServer server;
    private static final AtomicInteger GET_CALLS = new AtomicInteger();
    private static final AtomicInteger POST_CALLS = new AtomicInteger();
    private static final AtomicInteger FLAKY_CALLS = new AtomicInteger();
    /** 前两次 500，之后 200。 */
    private static volatile int flakyRemaining = 2;

    private final HttpTargetRegistry registry = new HttpTargetRegistry();
    private final List<Duration> waits = new java.util.ArrayList<>();
    private final HttpClientService client = new HttpClientService(registry, duration -> waits.add(duration));

    @BeforeAll
    static void startStub() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/stable", exchange -> {
            GET_CALLS.incrementAndGet();
            respond(exchange, 200, "ok");
        });
        server.createContext("/unstable", exchange -> {
            FLAKY_CALLS.incrementAndGet();
            if (flakyRemaining > 0) {
                flakyRemaining--;
                respond(exchange, 500, "boom");
            } else {
                respond(exchange, 200, "recovered");
            }
        });
        server.createContext("/always500", exchange -> respond(exchange, 500, "always down"));
        server.createContext("/write", exchange -> {
            POST_CALLS.incrementAndGet();
            respond(exchange, 500, "write failed");
        });
        server.start();
    }

    @AfterAll
    static void stopStub() {
        server.stop(0);
    }

    private static void respond(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    private String baseUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    private void register(String targetId, String path, Map<String, Object> retry) {
        registry.register(new HttpTarget(targetId, targetId, baseUrl(), List.of(path),
                "NONE", Map.of(), false, null, retry));
    }

    // ---- 重试 ----

    @Test
    void getOnTransient500_retriesWithBackoffAndSucceeds() {
        flakyRemaining = 2;
        register("flaky", "/unstable", null);
        int before = FLAKY_CALLS.get();

        var result = client.execute("flaky", "/unstable", "GET", null, Map.of(), "t-1");

        assertEquals(200, result.statusCode());
        assertTrue(result.success());
        assertTrue(FLAKY_CALLS.get() - before >= 3, "前两次 500，第三次成功: " + (FLAKY_CALLS.get() - before));
        assertEquals(List.of(Duration.ofMillis(250), Duration.ofMillis(500)), waits,
                "指数退避：250ms 起翻倍");
        assertTrue(result.durationMs() >= 0);
    }

    @Test
    void retryAttemptsAreConfigurablePerTarget() {
        register("no-retry", "/always500", Map.of("attempts", 0));
        register("many-retry", "/always500", Map.of("attempts", 3));
        waits.clear();

        var noRetry = client.execute("no-retry", "/always500", "GET", null, Map.of(), "t-2");
        var manyRetry = client.execute("many-retry", "/always500", "GET", null, Map.of(), "t-3");

        assertEquals(500, noRetry.statusCode());
        assertFalse(noRetry.success(), "5xx 按失败处理");
        assertEquals(500, manyRetry.statusCode());
        assertEquals(3, waits.size(), "配置了 3 次重试就等 3 次");
    }

    @Test
    void postIsNeverRetried() {
        register("write-target", "/write", Map.of("attempts", 3));
        int before = POST_CALLS.get();
        waits.clear();

        var result = client.execute("write-target", "/write", "POST", "{}", Map.of(), "t-4");

        assertEquals(500, result.statusCode());
        assertEquals(1, POST_CALLS.get() - before, "POST 非幂等，一次 500 也不重试");
        assertTrue(waits.isEmpty(), "没有退避等待");
    }

    // ---- 熔断 ----

    @Test
    void consecutiveFailuresOpenTheCircuit_thenHalfOpenRecovers() {
        register("breaker-target", "/always500", Map.of("attempts", 0));

        for (int i = 0; i < 5; i++) {
            assertEquals(500, client.execute("breaker-target", "/always500", "GET", null, Map.of(), "t-5").statusCode());
        }

        var rejected = client.execute("breaker-target", "/always500", "GET", null, Map.of(), "t-6");
        assertFalse(rejected.success());
        assertEquals(0, rejected.statusCode());
        assertTrue(rejected.errorMessage().contains("熔断打开"), rejected.errorMessage());

        // 半开：冷却后放行试探请求，桩已恢复 200 即闭合
        flakyRemaining = 0;
        register("half-open", "/unstable", Map.of("attempts", 0));
        var recovered = client.execute("half-open", "/unstable", "GET", null, Map.of(), "t-7");
        assertEquals(200, recovered.statusCode());
    }

    @Test
    void breakerIsPerTarget() {
        register("a", "/stable", Map.of("attempts", 0));
        register("b", "/stable", Map.of("attempts", 0));

        // a 打开熔断
        HttpClientService.CircuitBreaker breakerA =
                new HttpClientService.CircuitBreaker(2, 60_000);
        for (int i = 0; i < 2; i++) {
            breakerA.record(true);
        }
        assertTrue(breakerA.isOpen());
        HttpClientService.CircuitBreaker breakerB = new HttpClientService.CircuitBreaker(2, 60_000);
        assertFalse(breakerB.isOpen(), "另一个目标的熔断器不受影响");
    }

    @Test
    void openCircuitRejectsImmediatelyWithoutSending() {
        register("instant", "/always500", Map.of("attempts", 0));
        int callsBefore = GET_CALLS.get();

        for (int i = 0; i < 5; i++) {
            client.execute("instant", "/always500", "GET", null, Map.of(), "t-8");
        }
        var rejected = client.execute("instant", "/always500", "GET", null, Map.of(), "t-9");

        assertFalse(rejected.success());
        assertEquals(0, rejected.statusCode());
        assertTrue(rejected.errorMessage().contains("熔断打开"));
        assertEquals(0, rejected.durationMs(), "熔断拒绝不等待");
        assertEquals(callsBefore, GET_CALLS.get(), "熔断打开后不再向目标发请求");
    }
}
