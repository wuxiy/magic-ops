package top.cywu.magicops.console.pipeline;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Console 限流过滤器单元测试。
 *
 * <p>覆盖 backlog 两项缺陷：静态资源被计入每 IP 每分钟 60 次配额导致整页刷新 429；
 * 429 响应未声明字符集，中文提示经默认 ISO-8859--1 写出变成问号。
 */
class RateLimitFilterTest {

    private static final String TOO_MANY_REQUESTS_BODY = "{\"error\":\"请求过于频繁，请稍后再试\"}";

    private final RateLimitFilter filter = new RateLimitFilter();

    private MockHttpServletRequest request(String uri) {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", uri);
        request.setRemoteAddr("10.1.2.3");
        return request;
    }

    /** 放行一次请求并断言其进入后续过滤链。 */
    private void assertPassed(String uri) throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();
        filter.doFilter(request(uri), response, chain);
        assertEquals(200, response.getStatus(), uri + " 应放行");
        assertNotNull(chain.getRequest(), uri + " 应进入后续过滤链");
    }

    @Test
    void staticResourceChain_neverRateLimited() throws Exception {
        String[] staticUris = {
                "/", "/favicon.ico",
                "/portal", "/portal/", "/portal/index.html", "/portal/assets/app.js",
                "/console", "/console/", "/console/index.html", "/console/assets/js/app.abc123.js",
                "/diagnosis", "/diagnosis/", "/diagnosis/index.html", "/diagnosis/assets/css/main.css",
                "/magic/index.html", "/magic/webjars/bootstrap/5/js/bootstrap.min.js",
        };
        // 同一 IP 连续整页刷新量级的静态请求，远超每分钟 60 次也不应 429
        for (String uri : staticUris) {
            for (int i = 0; i < 100; i++) {
                assertPassed(uri);
            }
        }
    }

    @Test
    void staticResourceChain_doesNotConsumeApiQuota() throws Exception {
        // 先以静态资源请求远超 60 次
        for (int i = 0; i < 200; i++) {
            assertPassed(i % 2 == 0 ? "/portal/index.html" : "/console/assets/js/app.js");
        }
        // 静态请求不计入配额，随后的 API 请求按全新窗口计数，不应被挤成 429
        assertPassed("/api/scripts");
    }

    @Test
    void apiRequests_limitedAfter60PerMinute() throws Exception {
        for (int i = 1; i <= 60; i++) {
            assertPassed("/api/scripts");
        }
        // 第 61 次：同 IP 每分钟超过 60 次 → 429，且不再进入后续过滤链
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();
        filter.doFilter(request("/api/scripts"), response, chain);
        assertEquals(429, response.getStatus(), "第 61 次请求应返回 429");
        assertNull(chain.getRequest(), "超限请求不应进入后续过滤链");
    }

    @Test
    void nonStaticPaths_stillLimited() throws Exception {
        // 静态链之外的路径（如 actuator）维持限流，不受本次豁免影响
        for (int i = 1; i <= 60; i++) {
            assertPassed("/actuator/health");
        }
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();
        filter.doFilter(request("/actuator/health"), response, chain);
        assertEquals(429, response.getStatus(), "静态链之外的超限请求应返回 429");
    }

    @Test
    void tooManyRequests_bodyIsUtf8JsonWithChineseMessage() throws Exception {
        for (int i = 0; i < 60; i++) {
            assertPassed("/api/scripts");
        }
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();
        filter.doFilter(request("/api/scripts"), response, chain);

        assertEquals(429, response.getStatus());
        assertEquals("application/json;charset=UTF-8", response.getContentType());
        assertEquals("UTF-8", response.getCharacterEncoding());
        // 未设置字符集时默认按 ISO-8859--1 写出，中文会变成问号
        assertEquals(TOO_MANY_REQUESTS_BODY, response.getContentAsString());
    }
}
