package top.cywu.magicops.runtime.pipeline;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.*;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpServletResponseWrapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import top.cywu.magicops.core.masking.SensitiveDataMasker;

import java.io.*;
import java.nio.charset.StandardCharsets;

/**
 * 响应脱敏过滤器。对 JSON 响应中的敏感字段进行遮蔽。
 *
 * <p>规则只有一份，在 {@link SensitiveDataMasker}（切片 45）：凭据、患者姓名、地址、医保卡号、就诊卡号
 * 这类字段整值替换为 ***；字符串里的身份证号、手机号、连接串密码和 {@code token=...} 一类凭据按模式遮蔽；
 * 嵌套对象和数组逐层处理。
 */
@Component
@Order(10)
public class ResponseMaskingFilter implements Filter {

    private static final Logger log = LoggerFactory.getLogger(ResponseMaskingFilter.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        if (!(response instanceof HttpServletResponse httpResp)) {
            chain.doFilter(request, response);
            return;
        }

        // 包装 response 以捕获输出
        CharResponseWrapper wrapper = new CharResponseWrapper(httpResp);
        chain.doFilter(request, wrapper);

        String contentType = wrapper.getContentType();
        if (contentType != null && contentType.contains("application/json")) {
            String original = wrapper.getOutput();
            String masked = maskJson(original);
            byte[] maskedBytes = masked.getBytes(StandardCharsets.UTF_8);
            httpResp.setContentLength(maskedBytes.length);
            httpResp.getOutputStream().write(maskedBytes);
        } else {
            httpResp.getOutputStream().write(wrapper.getOutputBytes());
        }
    }

    @SuppressWarnings("unchecked")
    private String maskJson(String json) {
        if (json == null || json.isBlank()) return json;
        try {
            Object obj = MAPPER.readValue(json, Object.class);
            Object masked = SensitiveDataMasker.maskValue(obj);
            return MAPPER.writeValueAsString(masked);
        } catch (Exception e) {
            // 非标准 JSON，做字符串级脱敏
            return maskString(json);
        }
    }

    private String maskString(String text) {
        return SensitiveDataMasker.maskText(text);
    }

    /**
     * Response 包装器，捕获字符输出。
     */
    private static class CharResponseWrapper extends HttpServletResponseWrapper {
        private final StringWriter output = new StringWriter();
        private final PrintWriter writer = new PrintWriter(output);

        public CharResponseWrapper(HttpServletResponse response) {
            super(response);
        }

        @Override
        public PrintWriter getWriter() {
            return writer;
        }

        public String getOutput() {
            writer.flush();
            return output.toString();
        }

        public byte[] getOutputBytes() {
            return getOutput().getBytes(StandardCharsets.UTF_8);
        }
    }
}
