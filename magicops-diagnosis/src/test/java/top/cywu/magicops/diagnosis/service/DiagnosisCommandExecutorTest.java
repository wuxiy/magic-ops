package top.cywu.magicops.diagnosis.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import top.cywu.magicops.audit.model.AuditEventType;
import top.cywu.magicops.audit.model.AuditRecord;
import top.cywu.magicops.audit.repository.AuditRecordRepository;
import top.cywu.magicops.audit.service.AuditService;
import top.cywu.magicops.audit.service.AuditWriteException;
import top.cywu.magicops.diagnosis.model.CommandResult;
import top.cywu.magicops.diagnosis.model.CommandResult.Executed;
import top.cywu.magicops.diagnosis.model.CommandResult.Rejected;
import top.cywu.magicops.diagnosis.model.CommandResult.Refused;
import top.cywu.magicops.diagnosis.model.CommandResult.Reason;
import top.cywu.magicops.diagnosis.model.CommandTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import top.cywu.magicops.diagnosis.model.CommandTemplate.RiskLevel;
import top.cywu.magicops.diagnosis.model.DiagnosisSession;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 切片 42：诊断命令执行。REST 与 WebSocket 共用这一条路径，这里覆盖：
 * 会话归属、模板与参数校验、输出脱敏、执行与拒绝审计、超时会话、审计写入失败。
 */
class DiagnosisCommandExecutorTest {

    private static final String ALICE = "alice";
    private static final String BOB = "bob";

    private SessionManager sessionManager;
    private CommandTemplateRegistry registry;
    private AuditService auditService;
    private StubTunnel tunnel;
    private DiagnosisCommandExecutor executor;
    private final List<String> framesSeenByChannel = new ArrayList<>();

    /** 可编程的 Tunnel 桩：记录下发的命令，按需输出帧或抛异常。 */
    private static final class StubTunnel implements TunnelClient {
        private String agentId;
        private String command;
        private List<String> frames = List.of();
        private RuntimeException failure;

        @Override
        public TunnelResult execute(String agentId, String command, Consumer<String> outputConsumer) {
            this.agentId = agentId;
            this.command = command;
            if (failure != null) {
                throw failure;
            }
            frames.forEach(outputConsumer);
            return TunnelResult.ofSimulated();
        }

        @Override
        public boolean isRealTunnelEnabled() {
            return false;
        }
    }

    @BeforeEach
    void setUp() {
        sessionManager = new SessionManager();
        registry = new CommandTemplateRegistry();
        auditService = new AuditService();
        tunnel = new StubTunnel();
        executor = new DiagnosisCommandExecutor(sessionManager, registry, new OutputMaskingService(),
                tunnel, new DiagnosisAuditService(auditService));
        registry.register("thread-top", "thread -n {count}", "\\d+", RiskLevel.LOW, false, "线程");
        registry.register("watch-method", "watch {class} {method} {params}", null, RiskLevel.MEDIUM, false, "观察");
        registry.register("retransform", "retransform {path}", null, RiskLevel.CRITICAL, true, "重加载");
    }

    private DiagnosisSession session(String operator) {
        return sessionManager.createSession("app-1", "10.0.0.1", 8080, "agent-1", operator);
    }

    private long templateId(String name) {
        return registry.findByName(name).orElseThrow().id();
    }

    private List<AuditRecord> audits() {
        return auditService.findAll();
    }

    private AuditRecord onlyAudit() {
        assertEquals(1, audits().size(), "应恰好写一条审计: " + audits());
        return audits().get(0);
    }

    // ---- 正常执行与执行审计 ----

    @Test
    void executedCommand_writesCriticalAuditWithCommandParamsDigestOperatorTime() {
        DiagnosisSession session = session(ALICE);
        tunnel.frames = List.of("ID  NAME\n", "1   main\n");

        CommandResult result = executor.execute(ALICE, session.id(), templateId("thread-top"), Map.of("count", "5"));

        assertInstanceOf(Executed.class, result);
        assertEquals("thread -n 5", tunnel.command, "下发给 Tunnel 的是解析后的命令");
        assertEquals("agent-1", tunnel.agentId);

        AuditRecord audit = onlyAudit();
        assertEquals(AuditEventType.DIAGNOSIS_COMMAND_EXECUTED, audit.eventType());
        assertTrue(audit.critical(), "执行审计是关键审计");
        assertEquals(ALICE, audit.operator(), "操作人是登录用户");
        assertEquals(DiagnosisAuditService.SESSION_ENTITY_TYPE, audit.entityType());
        assertEquals(String.valueOf(session.id()), audit.entityId());
        assertNotNull(audit.timestamp());
        Map<String, Object> details = audit.details();
        assertEquals("thread -n 5", details.get("resolvedCommand"));
        assertEquals("thread-top", details.get("templateName"));
        assertEquals("5", details.get("param.count"));
        assertEquals("LOW", details.get("riskLevel"));
        assertEquals("10.0.0.1", details.get("targetHost"));
        assertEquals("SUCCESS", details.get("status"));
        assertEquals(true, details.get("simulated"));
        String maskedOutput = "ID  NAME\n1   main\n";
        assertEquals(maskedOutput.length(), details.get("outputChars"));
        assertEquals(DiagnosisAuditService.sha256(maskedOutput), details.get("outputSha256"));
        assertFalse(details.containsValue(maskedOutput), "审计不落输出原文");
    }

    @Test
    void output_isMaskedForChannelAndForDigest() {
        DiagnosisSession session = session(ALICE);
        tunnel.frames = List.of("Connection: password=secret123\n", "Patient phone: 13812345678\n");

        CommandResult result = executor.execute(ALICE, session.id(), templateId("thread-top"), Map.of("count", "5"),
                new DiagnosisCommandExecutor.Listener() {
                    @Override
                    public void onFrame(String maskedFrame) {
                        framesSeenByChannel.add(maskedFrame);
                    }
                });

        String masked = "Connection: password=***\nPatient phone: 138****5678\n";
        assertEquals(List.of("Connection: password=***\n", "Patient phone: 138****5678\n"),
                framesSeenByChannel, "通道逐帧拿到的都是脱敏后的输出");
        assertEquals(masked, ((Executed) result).output(), "调用方拿到的是脱敏后的输出");
        assertFalse(((Executed) result).output().contains("secret123"));
        assertEquals(DiagnosisAuditService.sha256(masked), onlyAudit().details().get("outputSha256"));
    }

    @Test
    void resolvedHeader_isEmittedBeforeDispatch() {
        DiagnosisSession session = session(ALICE);
        tunnel.frames = List.of("frame-1\n");
        List<String> events = new ArrayList<>();

        executor.execute(ALICE, session.id(), templateId("thread-top"), Map.of("count", "5"),
                new DiagnosisCommandExecutor.Listener() {
                    @Override
                    public void onResolved(CommandTemplate template, String resolvedCommand) {
                        events.add("resolved:" + resolvedCommand + " dispatched=" + tunnel.command);
                    }

                    @Override
                    public void onFrame(String maskedFrame) {
                        events.add("frame dispatched=" + tunnel.command);
                    }
                });

        assertEquals(List.of("resolved:thread -n 5 dispatched=null", "frame dispatched=thread -n 5"), events);
    }

    @Test
    void nullParameters_areAccepted() {
        DiagnosisSession session = session(ALICE);

        CommandResult result = executor.execute(ALICE, session.id(), templateId("thread-top"), null);

        // 模板带 {count} 占位而没有参数：占位符原样保留，仍然是一次真实下发
        assertEquals("thread -n {count}", tunnel.command);
        assertInstanceOf(Executed.class, result);
    }

    // ---- 拒绝与未执行 ----

    @Test
    void templateRequiringApproval_isRejectedAuditedAndNotDispatched() {
        DiagnosisSession session = session(ALICE);

        CommandResult result = executor.execute(ALICE, session.id(), templateId("retransform"), Map.of("path", "/tmp/A.class"));

        assertInstanceOf(Rejected.class, result);
        assertNull(tunnel.command, "需要审批的命令不得下发");
        AuditRecord audit = onlyAudit();
        assertEquals(AuditEventType.DIAGNOSIS_COMMAND_REJECTED, audit.eventType());
        assertFalse(audit.critical(), "拒绝审计不是关键审计");
        assertEquals("需要额外审批", audit.details().get("reason"));
        assertEquals("CRITICAL", audit.details().get("riskLevel"));
        assertEquals("retransform /tmp/A.class", audit.details().get("resolvedCommand"));
        assertEquals("/tmp/A.class", audit.details().get("param.path"));
    }

    @Test
    void parameterViolatingConstraint_isRefusedAuditedAndNotDispatched() {
        DiagnosisSession session = session(ALICE);

        CommandResult result = executor.execute(ALICE, session.id(), templateId("thread-top"), Map.of("count", "5; rm -rf /"));

        assertInstanceOf(Refused.class, result);
        assertEquals(Reason.PARAMETER_INVALID, ((Refused) result).reason());
        assertNull(tunnel.command);
        assertEquals("参数 count 不满足约束: \\d+", ((Refused) result).error());
        AuditRecord audit = onlyAudit();
        assertEquals(AuditEventType.DIAGNOSIS_COMMAND_REJECTED, audit.eventType());
        assertTrue(((String) audit.details().get("reason")).startsWith("参数不满足约束"));
        assertNull(audit.details().get("resolvedCommand"), "解析不出的命令没有可记录的完整命令");
    }

    @Test
    void unknownTemplateName_freeCommandAttempt_isAudited() {
        DiagnosisSession session = session(ALICE);

        CommandResult result = executor.executeByName(ALICE, session.id(), "ognl", Map.of("expr", "@System@exit(0)"), null);

        assertInstanceOf(Refused.class, result);
        assertEquals(Reason.TEMPLATE_NOT_FOUND, ((Refused) result).reason());
        assertNull(tunnel.command);
        AuditRecord audit = onlyAudit();
        assertEquals(AuditEventType.DIAGNOSIS_COMMAND_REJECTED, audit.eventType());
        assertEquals("ognl", audit.details().get("templateName"));
        assertNull(audit.details().get("templateId"));
        assertEquals("未知命令模板", audit.details().get("reason"));
    }

    @Test
    void otherUsersSession_isRefusedWithoutAudit() {
        DiagnosisSession session = session(BOB);

        CommandResult result = executor.execute(ALICE, session.id(), templateId("thread-top"), Map.of("count", "5"));

        assertEquals(Reason.NOT_OWNER, ((Refused) result).reason());
        assertNull(tunnel.command);
        assertTrue(audits().isEmpty(), "未通过归属校验的请求不写审计");
    }

    @Test
    void missingOperator_isRefused() {
        DiagnosisSession session = session(ALICE);

        CommandResult result = executor.execute(null, session.id(), templateId("thread-top"), Map.of("count", "5"));

        assertEquals(Reason.NOT_OWNER, ((Refused) result).reason());
        assertNull(tunnel.command);
    }

    @Test
    void closedSession_andUnknownTargets_areRefusedWithoutAudit() {
        DiagnosisSession closed = session(ALICE);
        DiagnosisSession open = sessionManager.createSession("app-2", "10.0.0.2", 8080, null, ALICE);
        sessionManager.closeSession(closed.id());

        assertEquals(Reason.SESSION_CLOSED,
                ((Refused) executor.execute(ALICE, closed.id(), templateId("thread-top"), null)).reason());
        assertEquals(Reason.SESSION_NOT_FOUND,
                ((Refused) executor.execute(ALICE, 99999L, templateId("thread-top"), null)).reason());
        assertEquals(Reason.TEMPLATE_NOT_FOUND,
                ((Refused) executor.execute(ALICE, open.id(), 424242L, null)).reason());
        assertEquals(Reason.TEMPLATE_NOT_FOUND,
                ((Refused) executor.execute(ALICE, open.id(), null, null)).reason());
        assertNull(tunnel.command);
        assertTrue(audits().isEmpty());
    }

    // ---- 会话超时（B5） ----

    @Test
    void expiredSession_isClosedOnTheSpotAndRefused() {
        MutableClock clock = new MutableClock();
        SessionManager timed = new SessionManager(clock);
        DiagnosisSession session = timed.createSession("app-1", "10.0.0.1", 8080, "agent-1", ALICE);
        DiagnosisCommandExecutor executorWithClock = new DiagnosisCommandExecutor(timed, registry,
                new OutputMaskingService(), tunnel, new DiagnosisAuditService(auditService));

        clock.advance(Duration.ofMinutes(30));
        CommandResult result = executorWithClock.execute(
                ALICE, session.id(), templateId("thread-top"), Map.of("count", "5"));

        assertEquals(Reason.SESSION_CLOSED, ((Refused) result).reason());
        assertEquals("会话已超时关闭", ((Refused) result).error());
        assertEquals(DiagnosisSession.SessionStatus.TIMEOUT, timed.getSession(session.id()).orElseThrow().status());
        assertNull(tunnel.command, "超时会话不得再下发命令");
        assertTrue(audits().isEmpty());
    }

    // ---- 失败路径 ----

    @Test
    void tunnelFailure_isAuditedAsFailedAndPropagated() {
        DiagnosisSession session = session(ALICE);
        tunnel.failure = new IllegalStateException("tunnel down");

        assertThrows(IllegalStateException.class,
                () -> executor.execute(ALICE, session.id(), templateId("thread-top"), Map.of("count", "5")));

        Map<String, Object> details = onlyAudit().details();
        assertEquals("FAILED", details.get("status"));
        assertEquals("IllegalStateException: tunnel down", details.get("errorMessage"));
        assertNotNull(details.get("outputSha256"));
    }

    @Test
    void auditWriteFailure_propagatesSoOutputIsNotReportedAsSuccess() {
        DiagnosisSession session = session(ALICE);
        AuditService failing = new AuditService();
        AuditRecordRepository repository = mock(AuditRecordRepository.class);
        when(repository.save(any())).thenThrow(new IllegalStateException("db down"));
        ReflectionTestUtils.setField(failing, "repository", repository);
        DiagnosisCommandExecutor executorWithFailingAudit = new DiagnosisCommandExecutor(
                sessionManager, registry, new OutputMaskingService(), tunnel, new DiagnosisAuditService(failing));

        assertThrows(AuditWriteException.class,
                () -> executorWithFailingAudit.execute(ALICE, session.id(), templateId("thread-top"), Map.of("count", "5")));

        assertEquals("thread -n 5", tunnel.command, "审计在命令下发之后写入");
    }
}
