package top.cywu.magicops.console.pipeline;

import jakarta.servlet.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.util.AntPathMatcher;
import top.cywu.magicops.console.SecurityConfig;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 限流过滤器（Console 侧，切片 35）。
 *
 * <p>基于固定窗口计数，按客户端 IP 限制请求频率：每分钟 60 次/IP，超出返回 429，
 * 429 响应为 UTF-8 编码的 JSON。
 *
 * <p>{@link SecurityConfig#SPA_STATIC_CHAIN_PATTERNS SPA 静态资源链}上的请求
 * （SPA 页面、favicon、portal/console/diagnosis 前端资源、magic-api 编辑器）
 * 不计数也不限流：整页刷新会集中拉取大量静态资源，若计入配额会把同 IP 的
 * API 请求一起挤成 429。
 *
 * <p>Runtime 侧 {@code top.cywu.magicops.runtime.pipeline.RateLimitFilter} 不承接静态资源，
 * 保持全路径限流。单实例限流；多实例部署后应迁移到 Redis 共享计数。
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 1)
public class RateLimitFilter implements Filter {

    private static final Logger log = LoggerFactory.getLogger(RateLimitFilter.class);

    private static final int MAX_REQUESTS_PER_MINUTE = 60;
    private static final long WINDOW_MS = 60_000L;

    private final Map<String, ClientBucket> buckets = new ConcurrentHashMap<>();
    private final AntPathMatcher pathMatcher = new AntPathMatcher();

    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        if (request instanceof HttpServletRequest httpRequest && isStaticResourceChain(httpRequest)) {
            chain.doFilter(request, response);
            return;
        }

        String clientIp = request.getRemoteAddr();
        ClientBucket bucket = buckets.compute(clientIp, (key, existing) -> {
            long now = System.currentTimeMillis();
            if (existing == null || now - existing.windowStart() > WINDOW_MS) {
                return new ClientBucket(now, new AtomicInteger(1));
            }
            existing.count().incrementAndGet();
            return existing;
        });

        if (bucket.count().get() > MAX_REQUESTS_PER_MINUTE) {
            log.warn("rate_limit_exceeded ip={} count={}", clientIp, bucket.count().get());
            HttpServletResponse httpResp = (HttpServletResponse) response;
            httpResp.setStatus(429);
            httpResp.setContentType("application/json;charset=UTF-8");
            httpResp.getWriter().write("{\"error\":\"请求过于频繁，请稍后再试\"}");
            return;
        }

        chain.doFilter(request, response);
    }

    /**
     * 判断请求是否命中 SecurityConfig 放行静态资源的 SPA 链。
     * 与 securityMatcher 一致，按去掉 context path 后的路径做 Ant 匹配。
     */
    private boolean isStaticResourceChain(HttpServletRequest request) {
        String uri = request.getRequestURI();
        String contextPath = request.getContextPath();
        String path = (contextPath.isEmpty() || !uri.startsWith(contextPath))
                ? uri : uri.substring(contextPath.length());
        for (String pattern : SecurityConfig.SPA_STATIC_CHAIN_PATTERNS) {
            if (pathMatcher.match(pattern, path)) {
                return true;
            }
        }
        return false;
    }

    private record ClientBucket(long windowStart, AtomicInteger count) {}
}
