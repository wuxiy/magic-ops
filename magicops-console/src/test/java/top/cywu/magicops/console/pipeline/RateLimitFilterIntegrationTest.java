package top.cywu.magicops.console.pipeline;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Console 限流过滤器集成测试（真实过滤链，含 Spring Security）。
 *
 * <p>覆盖 backlog 验收：SPA/静态资源链请求不计入限流；/api 超过每分钟 60 次仍 429；
 * 429 为 UTF-8 JSON 且中文提示可读。每个用例使用独立源 IP，避免与其他用例共享限流桶。
 */
@SpringBootTest
@AutoConfigureMockMvc
class RateLimitFilterIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    /** 为请求指定独立源 IP，隔离限流桶。 */
    private static RequestPostProcessor remoteIp(String ip) {
        return request -> {
            request.setRemoteAddr(ip);
            return request;
        };
    }

    @Test
    void staticResourceChain_notRateLimitedThroughFullChain() throws Exception {
        // 仓库内置静态资源（/、favicon、portal 页面）应 200；
        // console/diagnosis/magic 前端为构建产物、测试环境无文件，404 也证明未被限流
        String[] uris = {
                "/", "/favicon.ico", "/portal/index.html",
                "/console/index.html", "/diagnosis/", "/magic/webjars/app.js",
        };
        for (String uri : uris) {
            for (int i = 0; i < 70; i++) {
                int status = mockMvc.perform(get(uri).with(remoteIp("10.77.0.1")))
                        .andReturn().getResponse().getStatus();
                assertNotEquals(429, status, uri + " 属静态资源链，不应被限流");
            }
        }
    }

    @Test
    void apiRequests_rateLimitedThroughFullChain() throws Exception {
        // 前 60 次放行（未认证请求由安全链返回 401），不应触发限流
        for (int i = 0; i < 60; i++) {
            int status = mockMvc.perform(get("/api/scripts").with(remoteIp("10.77.0.2")))
                    .andReturn().getResponse().getStatus();
            assertNotEquals(429, status, "第 " + (i + 1) + " 次请求不应被限流");
        }
        // 第 61 次被限流为 429，且为 UTF-8 JSON、中文提示完整
        mockMvc.perform(get("/api/scripts").with(remoteIp("10.77.0.2")))
                .andExpect(status().isTooManyRequests())
                .andExpect(content().contentType("application/json;charset=UTF-8"))
                .andExpect(jsonPath("$.error").value("请求过于频繁，请稍后再试"));
    }
}
