package top.cywu.magicops.diagnosis.api;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import top.cywu.magicops.audit.repository.AuditRecordRepository;
import top.cywu.magicops.audit.service.AuditService;
import top.cywu.magicops.diagnosis.model.DiagnosisSession;
import top.cywu.magicops.diagnosis.service.CommandTemplateRegistry;
import top.cywu.magicops.diagnosis.service.DiagnosisAuditService;
import top.cywu.magicops.diagnosis.service.DiagnosisCommandExecutor;
import top.cywu.magicops.diagnosis.service.OutputMaskingService;
import top.cywu.magicops.diagnosis.service.SessionManager;
import top.cywu.magicops.diagnosis.service.TunnelClient;
import top.cywu.magicops.diagnosis.service.TunnelResult;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 切片 42：诊断 REST 接口的操作人绑定、结果映射和审计查询的分页上限。
 * 方法上的权限注解由 Console 集成测试覆盖（{@code DiagnosisAuditIntegrationTest}）。
 */
class DiagnosisControllerTest {

    private final SessionManager sessionManager = new SessionManager();
    private final CommandTemplateRegistry registry = new CommandTemplateRegistry();
    private final AuditRecordRepository auditRepository = mock(AuditRecordRepository.class);
    private DiagnosisController controller;

    @BeforeEach
    void setUp() {
        TunnelClient tunnel = new TunnelClient() {
            @Override
            public TunnelResult execute(String agentId, String command, java.util.function.Consumer<String> outputConsumer) {
                outputConsumer.accept("Connection: password=secret123\n");
                return TunnelResult.ofSimulated();
            }

            @Override
            public boolean isRealTunnelEnabled() {
                return false;
            }
        };
        controller = new DiagnosisController(sessionManager, registry, new DiagnosisCommandExecutor(
                sessionManager, registry, new OutputMaskingService(), tunnel,
                new DiagnosisAuditService(new AuditService())), auditRepository);
        registry.register("thread-top", "thread -n {count}", "\\d+",
                top.cywu.magicops.diagnosis.model.CommandTemplate.RiskLevel.LOW, false, "线程");
        registry.register("retransform", "retransform {path}", null,
                top.cywu.magicops.diagnosis.model.CommandTemplate.RiskLevel.CRITICAL, true, "重加载");
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    private static void login(String username) {
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(username, "n/a", List.of()));
    }

    @Test
    void createSession_operatorIsTheLoggedInUser_notTheRequestBody() {
        login("alice");

        ResponseEntity<DiagnosisSession> response = controller.createSession(Map.of(
                "targetApp", "app-1", "targetHost", "10.0.0.1", "targetPort", 8080, "operatorId", 999));

        assertEquals(HttpStatus.CREATED, response.getStatusCode());
        assertEquals("alice", response.getBody().operator(), "请求体自报的 operatorId 不被采信");
    }

    @Test
    void createSession_acceptsTimeoutMinutes_withinRange() {
        login("alice");

        ResponseEntity<DiagnosisSession> response = controller.createSession(Map.of(
                "targetApp", "app-1", "targetHost", "10.0.0.1", "targetPort", 8080, "timeoutMinutes", 5));

        assertEquals(5, response.getBody().timeoutMinutes());
        assertThrows(IllegalArgumentException.class, () -> controller.createSession(Map.of(
                "targetApp", "app-2", "targetHost", "10.0.0.2", "targetPort", 8080, "timeoutMinutes", 1441)),
                "超过上限的超时时间被拒绝");
        assertThrows(IllegalArgumentException.class, () -> controller.createSession(Map.of(
                "targetApp", "app-2", "targetHost", "10.0.0.2", "targetPort", 8080, "timeoutMinutes", -1)),
                "负数超时时间被拒绝");
    }

    @Test
    void createSession_withoutAuthenticatedUser_isDenied() {
        assertThrows(AccessDeniedException.class, () -> controller.createSession(Map.of(
                "targetApp", "app-1", "targetHost", "10.0.0.1")));
    }

    @Test
    void execute_returnsMaskedOutputOnSuccess() {
        login("alice");
        DiagnosisSession session = sessionManager.createSession("app-1", "10.0.0.1", 8080, null, "alice");

        ResponseEntity<Map<String, Object>> response = controller.executeCommand(session.id(), Map.of(
                "templateId", registry.findByName("thread-top").orElseThrow().id(),
                "parameters", Map.of("count", "5")));

        assertEquals(HttpStatus.OK, response.getStatusCode());
        Map<String, Object> body = response.getBody();
        assertEquals("thread -n 5", body.get("resolvedCommand"));
        assertEquals("SIMULATED", body.get("status"));
        assertEquals(true, body.get("simulated"));
        assertEquals("Connection: password=***\n", body.get("output"), "REST 通道同样只返回脱敏后的输出");
    }

    @Test
    void execute_needingApproval_returns403WithRiskLevel() {
        login("alice");
        DiagnosisSession session = sessionManager.createSession("app-1", "10.0.0.1", 8080, null, "alice");

        ResponseEntity<Map<String, Object>> response = controller.executeCommand(session.id(), Map.of(
                "templateId", registry.findByName("retransform").orElseThrow().id(),
                "parameters", Map.of("path", "/tmp/A.class")));

        assertEquals(HttpStatus.FORBIDDEN, response.getStatusCode());
        assertEquals("CRITICAL", response.getBody().get("riskLevel"));
        assertEquals("此命令需要额外审批", response.getBody().get("error"));
    }

    @Test
    void execute_inAnotherUsersSession_returns403() {
        login("alice");
        DiagnosisSession session = sessionManager.createSession("app-1", "10.0.0.1", 8080, null, "bob");

        ResponseEntity<Map<String, Object>> response = controller.executeCommand(session.id(), Map.of(
                "templateId", registry.findByName("thread-top").orElseThrow().id()));

        assertEquals(HttpStatus.FORBIDDEN, response.getStatusCode());
        assertEquals("只能在本人的诊断会话中执行命令", response.getBody().get("error"));
    }

    @Test
    void execute_inClosedSession_returns400_andUnknownTargets_becomeNotFound() {
        login("alice");
        DiagnosisSession session = sessionManager.createSession("app-1", "10.0.0.1", 8080, null, "alice");
        long templateId = registry.findByName("thread-top").orElseThrow().id();
        sessionManager.closeSession(session.id());

        assertEquals(HttpStatus.BAD_REQUEST,
                controller.executeCommand(session.id(), Map.of("templateId", templateId)).getStatusCode());
        assertThrows(IllegalArgumentException.class,
                () -> controller.executeCommand(99999L, Map.of("templateId", templateId)),
                "会话不存在沿用全局处理器的 404");
        assertThrows(IllegalArgumentException.class,
                () -> controller.executeCommand(
                        sessionManager.createSession("app-2", "10.0.0.2", 8080, null, "alice").id(),
                        Map.of("templateId", 424242L)));
    }

    @Test
    void auditQuery_isNewestFirst_andPageSizeIsCapped() {
        controller.diagnosisAudit(null, -3, 5000);

        verify(auditRepository).findByEntityType("DiagnosisSession",
                PageRequest.of(0, DiagnosisController.MAX_AUDIT_PAGE_SIZE, Sort.by("eventTimestamp").descending()));
    }

    @Test
    void auditQuery_canBeScopedToOneSession() {
        when(auditRepository.findByEntityTypeAndEntityId(any(), any(), any())).thenReturn(null);

        ResponseEntity<?> response = controller.diagnosisAudit(7L, 2, 50);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        verify(auditRepository).findByEntityTypeAndEntityId("DiagnosisSession", "7",
                PageRequest.of(2, 50, Sort.by("eventTimestamp").descending()));
    }
}
