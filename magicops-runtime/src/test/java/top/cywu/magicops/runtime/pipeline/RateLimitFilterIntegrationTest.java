package top.cywu.magicops.runtime.pipeline;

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
 * Runtime 限流集成测试：走真实过滤链（含 Spring Security）。
 *
 * <p>Runtime 没有 SPA 静态链，放行的运维端点同样计数：同一 IP 每分钟第 61 次返回 429，
 * 且 429 是 UTF-8 编码的 JSON，中文提示可读。用独立的源 IP，避免与其他用例共享限流桶。
 */
@SpringBootTest(properties = {
        "magicops.runtime.push-secret=deact-secret",
        "MAGICOPS_ENVIRONMENT=development"
})
@AutoConfigureMockMvc
class RateLimitFilterIntegrationTest {

    private static final String CLIENT_IP = "10.88.0.1";

    @Autowired
    private MockMvc mockMvc;

    private static RequestPostProcessor remoteIp(String ip) {
        return request -> {
            request.setRemoteAddr(ip);
            return request;
        };
    }

    @Test
    void permitAllPath_rateLimitedThroughRealChain() throws Exception {
        for (int i = 1; i <= 60; i++) {
            int status = mockMvc.perform(get("/actuator/health").with(remoteIp(CLIENT_IP)))
                    .andReturn().getResponse().getStatus();
            assertNotEquals(429, status, "第 " + i + " 次请求不应被限流");
        }

        mockMvc.perform(get("/actuator/health").with(remoteIp(CLIENT_IP)))
                .andExpect(status().isTooManyRequests())
                .andExpect(content().contentType("application/json;charset=UTF-8"))
                .andExpect(jsonPath("$.error").value("请求过于频繁，请稍后再试"));
    }

    @Test
    void otherIp_notAffected() throws Exception {
        int status = mockMvc.perform(get("/actuator/health").with(remoteIp("10.88.0.2")))
                .andReturn().getResponse().getStatus();
        assertNotEquals(429, status, "另一个 IP 不受他人计数影响");
    }
}
