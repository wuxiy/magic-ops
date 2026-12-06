package top.cywu.magicops.runtime.pipeline;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Runtime 限流过滤器测试。契约见 {@link RateLimitFilter} 的类注释：
 *
 * <ul>
 *   <li>同一 IP 每分钟超过 60 次返回 429</li>
 *   <li>Runtime 没有 SPA/静态资源链，所有路径一律计数（与 Console 的 SPA 链豁免是刻意差异）</li>
 *   <li>429 响应为 UTF-8 编码 JSON，中文提示正常显示</li>
 * </ul>
 */
class RateLimitFilterTest {

    private static final String ERROR_MESSAGE = "请求过于频繁，请稍后再试";

    private final RateLimitFilter filter = new RateLimitFilter();

    /** 同一 IP 第 61 次请求返回 429，前 60 次放行。 */
    @Test
    void requestsOverSixtyPerMinute_return429() throws Exception {
        for (int i = 1; i <= 60; i++) {
            MockHttpServletResponse response = passThrough("/api/packages");
            assertEquals(200, response.getStatus(), "第 " + i + " 次请求不应被限流");
        }

        MockHttpServletResponse rejected = passThrough("/api/packages");
        assertEquals(429, rejected.getStatus(), "第 61 次请求应返回 429");
    }

    /** Runtime 所有路径一律计数：actuator 探活同样消耗限流额度，不存在静态链豁免。 */
    @Test
    void allPathsCountIncludingActuator_noStaticExemption() throws Exception {
        for (int i = 1; i <= 60; i++) {
            MockHttpServletResponse response = passThrough("/actuator/health");
            assertEquals(200, response.getStatus(), "第 " + i + " 次 actuator 请求不应被限流");
        }
        assertEquals(429, passThrough("/actuator/health").getStatus(),
                "actuator 请求同样计入限流，第 61 次应返回 429");
        // 换一条路径仍被同一 IP 的计数拦截：限流按 IP 而非按路径
        assertEquals(429, passThrough("/api/packages").getStatus(),
                "限流按 IP 计数，IP 超限后其他路径也应 429");
    }

    /** 不同 IP 的计数相互独立。 */
    @Test
    void differentIps_haveIndependentBuckets() throws Exception {
        MockHttpServletRequest reqA = new MockHttpServletRequest("GET", "/api/packages");
        reqA.setRemoteAddr("10.0.0.1");
        for (int i = 0; i < 60; i++) {
            filter.doFilter(reqA, new MockHttpServletResponse(), new MockFilterChain());
        }
        assertEquals(429, statusOf(reqA), "10.0.0.1 超限后应 429");

        MockHttpServletRequest reqB = new MockHttpServletRequest("GET", "/api/packages");
        reqB.setRemoteAddr("10.0.0.2");
        assertEquals(200, statusOf(reqB), "10.0.0.2 不应受 10.0.0.1 计数影响");
    }

    /** 429 响应是 UTF-8 JSON，中文提示不以问号输出。 */
    @Test
    void rejected429_isUtf8JsonWithChineseMessage() throws Exception {
        for (int i = 0; i < 60; i++) {
            passThrough("/api/packages");
        }
        MockHttpServletResponse response = passThrough("/api/packages");

        assertEquals(429, response.getStatus());
        assertTrue(response.getContentType().startsWith("application/json"),
                "Content-Type 应为 JSON：" + response.getContentType());
        assertEquals(StandardCharsets.UTF_8.name(), response.getCharacterEncoding(),
                "响应字符集应为 UTF-8，否则中文会写成问号");
        // 用 UTF-8 显式解码原始字节：若按 ISO-8859-1 写出，此处解不出中文原文
        assertEquals("{\"error\":\"" + ERROR_MESSAGE + "\"}",
                response.getContentAsString(StandardCharsets.UTF_8));
    }

    /** 429 拦截时不应继续过滤器链；放行请求应继续过滤器链。 */
    @Test
    void rejectedRequest_doesNotContinueFilterChain() throws Exception {
        MockFilterChain allowed = new MockFilterChain();
        filter.doFilter(new MockHttpServletRequest("GET", "/api/packages"),
                new MockHttpServletResponse(), allowed);
        assertNotNull(allowed.getRequest(), "放行请求应继续过滤器链");

        for (int i = 1; i < 60; i++) {
            passThrough("/api/packages");
        }
        MockFilterChain rejected = new MockFilterChain();
        filter.doFilter(new MockHttpServletRequest("GET", "/api/packages"),
                new MockHttpServletResponse(), rejected);
        assertNull(rejected.getRequest(), "429 拦截的请求不应继续过滤器链");
    }

    /** 通过过滤器一次，返回响应以便断言。 */
    private MockHttpServletResponse passThrough(String path) throws Exception {
        return doPassThrough(new MockHttpServletRequest("GET", path));
    }

    private int statusOf(MockHttpServletRequest request) throws Exception {
        return doPassThrough(request).getStatus();
    }

    private MockHttpServletResponse doPassThrough(MockHttpServletRequest request) throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, new MockFilterChain());
        return response;
    }
}
