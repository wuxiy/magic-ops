package top.cywu.magicops.diagnosis.websocket;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.http.server.ServletServerHttpResponse;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.security.Principal;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 切片 42：WebSocket 握手的身份与权限校验。WebSocket 通道不经过 {@code @PreAuthorize}，
 * 没有诊断权限的登录用户不能绕过 REST 的权限检查连进来执行命令。
 */
class DiagnosisHandshakeInterceptorTest {

    private static final String PATH = "/api/diagnosis/ws/sessions/12";

    private final DiagnosisHandshakeInterceptor interceptor = new DiagnosisHandshakeInterceptor();

    private record Outcome(boolean allowed, int status, Map<String, Object> attributes) {
    }

    private Outcome handshake(Principal principal, String path, boolean withHttpSession) throws Exception {
        MockHttpServletRequest servletRequest = new MockHttpServletRequest("GET", path);
        if (principal != null) {
            servletRequest.setUserPrincipal(principal);
        }
        if (withHttpSession) {
            servletRequest.getSession(true);
        }
        MockHttpServletResponse servletResponse = new MockHttpServletResponse();
        Map<String, Object> attributes = new HashMap<>();

        boolean allowed = interceptor.beforeHandshake(
                new ServletServerHttpRequest(servletRequest),
                new ServletServerHttpResponse(servletResponse), null, attributes);

        return new Outcome(allowed, servletResponse.getStatus(), attributes);
    }

    private static Authentication user(String name, String... authorities) {
        return UsernamePasswordAuthenticationToken.authenticated(name, "n/a",
                Arrays.stream(authorities).map(SimpleGrantedAuthority::new).toList());
    }

    @Test
    void operatorWithSessionPermission_isAccepted_andOperatorIsRecorded() throws Exception {
        Outcome outcome = handshake(user("alice", "diagnosis:session:create"), PATH, false);

        assertTrue(outcome.allowed());
        assertEquals(HttpStatus.OK.value(), outcome.status());
        assertEquals(12L, outcome.attributes().get(DiagnosisHandshakeInterceptor.ATTR_SESSION_ID));
        assertEquals("alice", outcome.attributes().get(DiagnosisHandshakeInterceptor.ATTR_OPERATOR),
                "后续命令审计的 operator 取自握手时记下的登录用户名");
    }

    @Test
    void authenticatedUserWithoutDiagnosisPermission_isRejected() throws Exception {
        Outcome outcome = handshake(user("developer", "script:create", "audit:read"), PATH, false);

        assertFalse(outcome.allowed());
        assertEquals(HttpStatus.FORBIDDEN.value(), outcome.status());
        assertTrue(outcome.attributes().isEmpty());
    }

    @Test
    void noPrincipal_isRejected_evenWhenHttpSessionExists() throws Exception {
        Outcome outcome = handshake(null, PATH, true);

        assertFalse(outcome.allowed(), "仅有 HTTP session 不再作为放行条件");
        assertEquals(HttpStatus.FORBIDDEN.value(), outcome.status());
        assertTrue(outcome.attributes().isEmpty());
    }

    @Test
    void anonymousToken_isRejected() throws Exception {
        AnonymousAuthenticationToken anonymous = new AnonymousAuthenticationToken(
                "key", "anonymousUser", java.util.List.of(new SimpleGrantedAuthority("ROLE_ANONYMOUS")));

        Outcome outcome = handshake(anonymous, PATH, false);

        assertFalse(outcome.allowed());
        assertEquals(HttpStatus.FORBIDDEN.value(), outcome.status());
    }

    @Test
    void malformedSessionId_isRejectedAsBadRequest() throws Exception {
        Outcome outcome = handshake(user("alice", "diagnosis:session:create"),
                "/api/diagnosis/ws/sessions/not-a-number", false);

        assertFalse(outcome.allowed());
        assertEquals(HttpStatus.BAD_REQUEST.value(), outcome.status());
    }
}
