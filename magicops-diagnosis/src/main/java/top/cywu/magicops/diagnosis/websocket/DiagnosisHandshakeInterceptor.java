package top.cywu.magicops.diagnosis.websocket;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.security.core.Authentication;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;
import top.cywu.magicops.core.model.Permissions;
import top.cywu.magicops.diagnosis.service.DiagnosisActor;

import java.security.Principal;
import java.util.Map;

/**
 * WebSocket 握手拦截器。在握手阶段校验身份与权限，并提取诊断会话 ID。
 *
 * <p>规则：
 * <ul>
 *   <li>未认证用户被拒绝连接</li>
 *   <li>WebSocket 通道不经过 {@code @PreAuthorize}，这里按 REST 相同的权限码
 *       {@code diagnosis:session:create} 校验</li>
 *   <li>登录用户名记入 WebSocket 属性，后续每条命令的审计 operator 都取自这里</li>
 *   <li>从 URI 路径中提取 sessionId 并存入 WebSocket 属性</li>
 * </ul>
 */
public class DiagnosisHandshakeInterceptor implements HandshakeInterceptor {

    private static final Logger log = LoggerFactory.getLogger(DiagnosisHandshakeInterceptor.class);

    static final String ATTR_SESSION_ID = "diagnosisSessionId";
    /** 握手时记下的登录用户名。 */
    static final String ATTR_OPERATOR = "diagnosisOperator";

    @Override
    public boolean beforeHandshake(ServerHttpRequest request, ServerHttpResponse response,
                                   WebSocketHandler wsHandler, Map<String, Object> attributes) throws Exception {

        // 1. 身份与权限
        Principal principal = request.getPrincipal();
        Authentication authentication = principal instanceof Authentication auth ? auth : null;
        String operator = DiagnosisActor.operator(authentication).orElse(null);
        if (operator == null || !DiagnosisActor.hasAuthority(authentication, Permissions.DIAGNOSIS_SESSION_CREATE)) {
            log.warn("ws_handshake_rejected reason=forbidden uri={} operator={}", request.getURI(), operator);
            response.setStatusCode(HttpStatus.FORBIDDEN);
            return false;
        }

        // 2. 从 URI 路径提取 sessionId
        //    预期格式: /api/diagnosis/ws/sessions/{sessionId}
        Long sessionId = extractSessionId(request);
        if (sessionId == null) {
            log.warn("ws_handshake_rejected reason=invalid_session_id uri={}", request.getURI());
            response.setStatusCode(HttpStatus.BAD_REQUEST);
            return false;
        }

        attributes.put(ATTR_SESSION_ID, sessionId);
        attributes.put(ATTR_OPERATOR, operator);
        log.info("ws_handshake_ok sessionId={} operator={}", sessionId, operator);
        return true;
    }

    @Override
    public void afterHandshake(ServerHttpRequest request, ServerHttpResponse response,
                               WebSocketHandler wsHandler, Exception exception) {
        // 无需额外处理
    }

    /**
     * 从 URI 路径末尾提取诊断会话 ID。
     * 路径格式：/api/diagnosis/ws/sessions/{sessionId}
     */
    private Long extractSessionId(ServerHttpRequest request) {
        String path = request.getURI().getPath();
        if (path == null) return null;

        // 取最后一段路径
        int lastSlash = path.lastIndexOf('/');
        if (lastSlash < 0 || lastSlash == path.length() - 1) return null;

        String segment = path.substring(lastSlash + 1);
        try {
            return Long.parseLong(segment);
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
