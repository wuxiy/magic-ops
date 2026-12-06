package top.cywu.magicops.runtime.query;

import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * 一次查询执行的调用方信息（切片 45，C2）。执行审计的调用方与请求 IP 来自当前请求；
 * HTTP 之外调用（定时任务、测试）没有这些信息，按“未提供”处理。
 *
 * <p>调用方取当前请求的认证名：Runtime 的查询与修复 API 走 Basic 认证，
 * 认证名就是调用系统的标识。取不到时为空，审计 operator 回退为发布人。
 */
public record RequestCaller(String caller, String remoteAddress) {

    private static final RequestCaller ABSENT = new RequestCaller(null, null);

    /** 当前请求的调用方与源 IP；不在 HTTP 请求上下文里时返回“未提供”。 */
    public static RequestCaller current() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
            var request = attributes.getRequest();
            String caller = null;
            if (request.getUserPrincipal() != null && request.getUserPrincipal().getName() != null) {
                caller = request.getUserPrincipal().getName();
            }
            return new RequestCaller(caller, request.getRemoteAddr());
        }
        return ABSENT;
    }

    static RequestCaller absent() {
        return ABSENT;
    }
}
