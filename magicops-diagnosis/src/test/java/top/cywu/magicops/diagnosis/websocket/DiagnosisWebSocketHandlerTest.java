package top.cywu.magicops.diagnosis.websocket;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import top.cywu.magicops.audit.model.AuditEventType;
import top.cywu.magicops.audit.model.AuditRecord;
import top.cywu.magicops.audit.service.AuditService;
import top.cywu.magicops.diagnosis.model.DiagnosisSession;
import top.cywu.magicops.diagnosis.service.CommandTemplateRegistry;
import top.cywu.magicops.diagnosis.service.DiagnosisAuditService;
import top.cywu.magicops.diagnosis.service.DiagnosisCommandExecutor;
import top.cywu.magicops.diagnosis.service.OutputMaskingService;
import top.cywu.magicops.diagnosis.service.SessionManager;
import top.cywu.magicops.diagnosis.service.TunnelClient;
import top.cywu.magicops.diagnosis.service.TunnelResult;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 切片 42：WebSocket 通道的命令执行。诊断前端走的就是这条通道，验证它与 REST 一样
 * 写审计、输出脱敏，且只能连入本人的会话。
 */
class DiagnosisWebSocketHandlerTest {

    private final SessionManager sessionManager = new SessionManager();
    private final AuditService auditService = new AuditService();
    private final List<String> dispatched = new ArrayList<>();
    private final List<String> sent = new ArrayList<>();
    private DiagnosisWebSocketHandler handler;

    @BeforeEach
    void setUp() {
        CommandTemplateRegistry registry = new CommandTemplateRegistry();
        registry.register("thread-top", "thread -n {count}", "\\d+",
                top.cywu.magicops.diagnosis.model.CommandTemplate.RiskLevel.LOW, false, "线程");
        registry.register("retransform", "retransform {path}", null,
                top.cywu.magicops.diagnosis.model.CommandTemplate.RiskLevel.CRITICAL, true, "重加载");
        TunnelClient tunnel = new TunnelClient() {
            @Override
            public TunnelResult execute(String agentId, String command, Consumer<String> outputConsumer) {
                dispatched.add(command);
                outputConsumer.accept("Connection: password=secret123\n");
                outputConsumer.accept("ID  NAME\n");
                return TunnelResult.ofSimulated();
            }

            @Override
            public boolean isRealTunnelEnabled() {
                return false;
            }
        };
        DiagnosisCommandExecutor executor = new DiagnosisCommandExecutor(
                sessionManager, registry, new OutputMaskingService(), tunnel, new DiagnosisAuditService(auditService));
        handler = new DiagnosisWebSocketHandler(sessionManager, executor);
    }

    private WebSocketSession wsSession(Long sessionId, String operator) throws Exception {
        WebSocketSession ws = mock(WebSocketSession.class);
        Map<String, Object> attributes = new HashMap<>();
        if (sessionId != null) {
            attributes.put(DiagnosisHandshakeInterceptor.ATTR_SESSION_ID, sessionId);
        }
        if (operator != null) {
            attributes.put(DiagnosisHandshakeInterceptor.ATTR_OPERATOR, operator);
        }
        when(ws.getAttributes()).thenReturn(attributes);
        when(ws.getId()).thenReturn("ws-1");
        when(ws.isOpen()).thenReturn(true);
        doAnswer(inv -> {
            sent.add(((TextMessage) inv.getArgument(0)).getPayload());
            return null;
        }).when(ws).sendMessage(any());
        return ws;
    }

    private DiagnosisSession session(String operator) {
        return sessionManager.createSession("app-1", "10.0.0.1", 8080, "agent-1", operator);
    }

    @Test
    void connectionToOwnSession_isAccepted() throws Exception {
        DiagnosisSession session = session("alice");
        WebSocketSession ws = wsSession(session.id(), "alice");

        handler.afterConnectionEstablished(ws);

        assertEquals(1, sent.size());
        assertTrue(sent.get(0).startsWith("已连接到诊断会话 " + session.id()));
        verify(ws, never()).close(any());
    }

    @Test
    void connectionToAnotherUsersSession_isClosed() throws Exception {
        DiagnosisSession session = session("bob");
        WebSocketSession ws = wsSession(session.id(), "alice");

        handler.afterConnectionEstablished(ws);

        assertEquals(List.of("ERROR: 只能在本人的诊断会话中执行命令"), sent);
        verify(ws).close(CloseStatus.POLICY_VIOLATION);
    }

    @Test
    void command_isAuditedWithHandshakeOperator_andOutputIsMasked() throws Exception {
        DiagnosisSession session = session("alice");
        WebSocketSession ws = wsSession(session.id(), "alice");

        handler.handleTextMessage(ws, new TextMessage("thread-top count=5"));

        assertEquals(List.of("thread -n 5"), dispatched);
        assertEquals("[thread-top] Resolved: thread -n 5", sent.get(0), "命令头先于输出帧发出");
        assertEquals("Connection: password=***\n", sent.get(1), "输出帧经脱敏后下发");
        assertEquals("ID  NAME\n", sent.get(2));

        List<AuditRecord> audits = auditService.findAll();
        assertEquals(1, audits.size());
        AuditRecord audit = audits.get(0);
        assertEquals(AuditEventType.DIAGNOSIS_COMMAND_EXECUTED, audit.eventType());
        assertEquals("alice", audit.operator(), "操作人是握手时的登录用户，不是消息里的内容");
        assertEquals(String.valueOf(session.id()), audit.entityId());
        assertEquals("thread -n 5", audit.details().get("resolvedCommand"));
    }

    @Test
    void commandNeedingApproval_isRejectedAndAudited_withoutDispatch() throws Exception {
        DiagnosisSession session = session("alice");
        WebSocketSession ws = wsSession(session.id(), "alice");

        handler.handleTextMessage(ws, new TextMessage("retransform path=/tmp/A.class"));

        assertTrue(dispatched.isEmpty(), "需要审批的命令不得下发");
        assertEquals(List.of("REJECTED: 命令 [retransform] 风险等级=CRITICAL，需要额外审批"), sent);
        AuditRecord audit = auditService.findAll().get(0);
        assertEquals(AuditEventType.DIAGNOSIS_COMMAND_REJECTED, audit.eventType());
        assertEquals("需要额外审批", audit.details().get("reason"));
    }

    @Test
    void freeCommand_isRejectedAndAudited() throws Exception {
        DiagnosisSession session = session("alice");
        WebSocketSession ws = wsSession(session.id(), "alice");

        handler.handleTextMessage(ws, new TextMessage("ognl expr=@System@exit(0)"));

        assertTrue(dispatched.isEmpty());
        assertEquals(List.of("ERROR: 未知命令模板: ognl"), sent);
        AuditRecord audit = auditService.findAll().get(0);
        assertEquals(AuditEventType.DIAGNOSIS_COMMAND_REJECTED, audit.eventType());
        assertEquals("ognl", audit.details().get("templateName"));
    }

    @Test
    void missingOperator_commandIsNotExecuted() throws Exception {
        DiagnosisSession session = session("alice");
        WebSocketSession ws = wsSession(session.id(), null);

        handler.handleTextMessage(ws, new TextMessage("thread-top count=5"));

        assertTrue(dispatched.isEmpty());
        assertTrue(auditService.findAll().isEmpty());
        assertEquals(List.of("ERROR: 无法识别诊断会话或操作人，请重新建立连接"), sent);
    }

    @Test
    void blankMessage_isIgnored() throws Exception {
        WebSocketSession ws = wsSession(session("alice").id(), "alice");

        handler.handleTextMessage(ws, new TextMessage("   "));

        assertEquals(List.of("ERROR: 空命令"), sent);
        assertTrue(dispatched.isEmpty());
    }

    /** 把没有会话属性的连接也挡住：不能因为握手检查而省略消息阶段的校验。 */
    @Test
    void messageWithoutSessionAttribute_isRefused() throws Exception {
        WebSocketSession ws = wsSession(null, "alice");

        handler.handleTextMessage(ws, new TextMessage("thread-top count=5"));

        assertTrue(dispatched.isEmpty());
        assertEquals(List.of("ERROR: 无法识别诊断会话或操作人，请重新建立连接"), sent);
    }
}
