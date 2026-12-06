package top.cywu.magicops.runtime.pipeline;

import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 切片 45（C1）：Runtime JSON 响应的脱敏走共享规则。除了原有的凭据字段和号码，
 * 患者姓名、地址、医保卡号、就诊卡号以及嵌套结构里的同类字段也要遮蔽。
 */
class ResponseMaskingFilterTest {

    private final ResponseMaskingFilter filter = new ResponseMaskingFilter();

    private String filterJson(String json, String contentType) throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = (req, resp) -> {
            resp.setContentType(contentType);
            resp.getWriter().write(json);
        };
        filter.doFilter(new MockHttpServletRequest(), response, chain);
        return response.getContentAsString(StandardCharsets.UTF_8);
    }

    @Test
    void jsonResponses_areMaskedRecursively() throws Exception {
        String json = """
                {"traceId":"t-1","rows":[{"id":1,"patientName":"张三","address":"北京市朝阳区","medicalCardNo":"MZ001",
                 "idCardNo":"110101199001011234","phone":"13812341234","token":"abc","ipAddress":"10.0.0.8"}],
                 "count":1,"ok":true}
                """;

        String masked = filterJson(json, "application/json");

        assertFalse(masked.contains("张三"), masked);
        assertFalse(masked.contains("北京市朝阳区"), masked);
        assertFalse(masked.contains("MZ001"), masked);
        assertFalse(masked.contains("110101199001011234"), masked);
        assertFalse(masked.contains("13812341234"), masked);
        assertFalse(masked.contains("\"abc\""), masked);
        assertTrue(masked.contains("\"ipAddress\":\"10.0.0.8\""), "IP 地址不是患者地址: " + masked);
        assertTrue(masked.contains("\"traceId\":\"t-1\""));
        assertTrue(masked.contains("\"count\":1"));
        assertTrue(masked.contains("\"id\":1"));
    }

    @Test
    void nonJsonResponses_arePassedThrough() throws Exception {
        assertEquals("<html>13812341234</html>", filterJson("<html>13812341234</html>", "text/html"));
    }
}
