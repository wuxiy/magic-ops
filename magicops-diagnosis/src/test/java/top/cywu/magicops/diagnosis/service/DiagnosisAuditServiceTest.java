package top.cywu.magicops.diagnosis.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import top.cywu.magicops.audit.entity.AuditRecordEntity;
import top.cywu.magicops.audit.masking.AuditMaskingService;
import top.cywu.magicops.audit.model.AuditEventType;
import top.cywu.magicops.audit.repository.AuditRecordRepository;
import top.cywu.magicops.audit.service.AuditService;
import top.cywu.magicops.audit.service.AuditWriteException;
import top.cywu.magicops.diagnosis.model.CommandTemplate;
import top.cywu.magicops.diagnosis.model.DiagnosisSession;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 切片 42：诊断审计记录的落库形态。走真实的 {@link AuditService} 持久化分支（仓库换成桩），
 * 验证按 key 名称的脱敏和关键/非关键的失败语义。
 */
class DiagnosisAuditServiceTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    private final AuditService auditService = new AuditService();
    private final AuditRecordRepository repository = mock(AuditRecordRepository.class);
    private final DiagnosisAuditService service = new DiagnosisAuditService(auditService);
    private final SessionManager sessionManager = new SessionManager();
    private final List<AuditRecordEntity> saved = new ArrayList<>();

    @BeforeEach
    void persistWithMasking() {
        when(repository.save(any())).thenAnswer(inv -> {
            saved.add(inv.getArgument(0));
            return inv.getArgument(0);
        });
        ReflectionTestUtils.setField(auditService, "repository", repository);
        ReflectionTestUtils.setField(auditService, "maskingService", new AuditMaskingService());
    }

    private static CommandTemplate template() {
        return new CommandTemplate(7L, "watch-method", "watch {class} {method} {params}", null,
                CommandTemplate.RiskLevel.MEDIUM, false, "观察");
    }

    private DiagnosisSession session() {
        return sessionManager.createSession("app-1", "10.0.0.1", 8080, "agent-1", "alice");
    }

    private static Map<String, Object> details(AuditRecordEntity entity) throws Exception {
        return JSON.readValue(entity.getDetails(), new TypeReference<>() {
        });
    }

    @Test
    void sensitiveParameterNames_areMaskedWhenPersisted() throws Exception {
        DiagnosisSession session = session();

        service.recordExecuted("alice", session, template(),
                Map.of("class", "com.example.OrderService", "password", "p@ssw0rd"), "watch a b c",
                true, true, "EXECUTED", 12, "out");

        AuditRecordEntity entity = saved.get(0);
        assertEquals("DIAGNOSIS_COMMAND_EXECUTED", entity.getEventType());
        assertEquals("DiagnosisSession", entity.getEntityType());
        assertEquals(String.valueOf(session.id()), entity.getEntityId());
        assertEquals("alice", entity.getOperator());
        assertTrue(entity.isCritical());
        Map<String, Object> details = details(entity);
        assertEquals("***", details.get("param.password"), "敏感名称的参数落库前被审计脱敏遮蔽");
        assertEquals("com.example.OrderService", details.get("param.class"));
        assertEquals(3, details.get("outputChars"));
        assertEquals(DiagnosisAuditService.sha256("out"), details.get("outputSha256"));
    }

    @Test
    void failedExecution_keepsErrorMessage_andIsCritical() throws Exception {
        service.recordExecuted("alice", session(), template(), Map.of(), "watch a b c",
                false, false, "AGENT_OFFLINE", 5, "");

        AuditRecordEntity entity = saved.get(0);
        assertTrue(entity.isCritical());
        assertEquals("FAILED", details(entity).get("status"));
        assertEquals("AGENT_OFFLINE", details(entity).get("errorMessage"));
        assertEquals(0, details(entity).get("outputChars"));
    }

    @Test
    void rejection_isNotCritical_andKeepsTemplateNameForFreeCommands() throws Exception {
        service.recordRejected("alice", session(), null, "ognl", null, Map.of("expr", "x"), null, "未知命令模板");

        AuditRecordEntity entity = saved.get(0);
        assertEquals("DIAGNOSIS_COMMAND_REJECTED", entity.getEventType());
        assertFalse(entity.isCritical());
        assertEquals("ognl", details(entity).get("templateName"));
        assertEquals("REJECTED", details(entity).get("status"));
    }

    @Test
    void criticalExecution_failsClosedWhenAuditStorageIsDown() {
        when(repository.save(any())).thenThrow(new IllegalStateException("db down"));

        assertThrows(AuditWriteException.class, () -> service.recordExecuted("alice", session(), template(),
                Map.of(), "watch a b c", true, true, "EXECUTED", 1, "out"));
    }

    @Test
    void rejection_survivesAuditStorageFailure() {
        when(repository.save(any())).thenThrow(new IllegalStateException("db down"));

        assertDoesNotThrow(() -> service.recordRejected("alice", session(), template(),
                Map.of(), null, "需要额外审批"));
    }

    @Test
    void sha256_matchesKnownVector() {
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
                DiagnosisAuditService.sha256(""));
    }
}
