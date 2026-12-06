package top.cywu.magicops.diagnosis.api;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;
import top.cywu.magicops.audit.entity.AuditRecordEntity;
import top.cywu.magicops.audit.repository.AuditRecordRepository;
import top.cywu.magicops.core.model.Permissions;
import top.cywu.magicops.diagnosis.model.CommandResult;
import top.cywu.magicops.diagnosis.model.CommandResult.Executed;
import top.cywu.magicops.diagnosis.model.CommandResult.Rejected;
import top.cywu.magicops.diagnosis.model.CommandResult.Refused;
import top.cywu.magicops.diagnosis.model.CommandTemplate;
import top.cywu.magicops.diagnosis.model.DiagnosisSession;
import top.cywu.magicops.diagnosis.service.DiagnosisActor;
import top.cywu.magicops.diagnosis.service.DiagnosisAuditService;
import top.cywu.magicops.diagnosis.service.CommandTemplateRegistry;
import top.cywu.magicops.diagnosis.service.DiagnosisCommandExecutor;
import top.cywu.magicops.diagnosis.service.SessionManager;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 诊断中心 REST API。
 *
 * <p>操作人一律取登录身份：会话的 {@code operator}、命令审计的 operator 都是当前用户，
 * 请求体里自报的身份不被采信。命令执行走 {@link DiagnosisCommandExecutor}，与 WebSocket 通道
 * 共用校验、脱敏和审计。
 */
@RestController
@RequestMapping("/api/diagnosis")
public class DiagnosisController {

    /** 审计查询单页上限，避免一次拉走过多记录。 */
    static final int MAX_AUDIT_PAGE_SIZE = 200;

    private final SessionManager sessionManager;
    private final CommandTemplateRegistry templateRegistry;
    private final DiagnosisCommandExecutor executor;
    private final AuditRecordRepository auditRepository;

    public DiagnosisController(SessionManager sessionManager,
                               CommandTemplateRegistry templateRegistry,
                               DiagnosisCommandExecutor executor,
                               AuditRecordRepository auditRepository) {
        this.sessionManager = sessionManager;
        this.templateRegistry = templateRegistry;
        this.executor = executor;
        this.auditRepository = auditRepository;
    }

    // ---- 会话管理 ----

    @PostMapping("/sessions")
    @PreAuthorize("hasAuthority('" + Permissions.DIAGNOSIS_SESSION_CREATE + "')")
    public ResponseEntity<DiagnosisSession> createSession(@RequestBody Map<String, Object> request) {
        String targetApp = (String) request.get("targetApp");
        String targetHost = (String) request.get("targetHost");
        int targetPort = ((Number) request.getOrDefault("targetPort", 8080)).intValue();
        String agentId = (String) request.get("agentId");
        int timeoutMinutes = request.get("timeoutMinutes") instanceof Number number
                ? number.intValue()
                : SessionManager.DEFAULT_TIMEOUT_MINUTES;

        DiagnosisSession session = sessionManager.createSession(
                targetApp, targetHost, targetPort, agentId, currentOperator(), timeoutMinutes);
        return ResponseEntity.status(HttpStatus.CREATED).body(session);
    }

    @GetMapping("/sessions")
    @PreAuthorize("hasAuthority('" + Permissions.DIAGNOSIS_SESSION_CREATE + "')")
    public ResponseEntity<List<DiagnosisSession>> listSessions() {
        return ResponseEntity.ok(sessionManager.getAllSessions());
    }

    @PostMapping("/sessions/{id}/close")
    @PreAuthorize("hasAuthority('" + Permissions.DIAGNOSIS_SESSION_CREATE + "')")
    public ResponseEntity<DiagnosisSession> closeSession(@PathVariable Long id) {
        return ResponseEntity.ok(sessionManager.closeSession(id));
    }

    // ---- 命令模板 ----

    @GetMapping("/templates")
    public ResponseEntity<List<CommandTemplate>> listTemplates() {
        return ResponseEntity.ok(templateRegistry.getAll());
    }

    @PostMapping("/templates")
    @PreAuthorize("hasAuthority('" + Permissions.DIAGNOSIS_TEMPLATE_MANAGE + "')")
    public ResponseEntity<CommandTemplate> registerTemplate(@RequestBody Map<String, Object> request) {
        String name = (String) request.get("name");
        String command = (String) request.get("command");
        String constraints = (String) request.get("parameterConstraints");
        CommandTemplate.RiskLevel riskLevel =
                CommandTemplate.RiskLevel.valueOf((String) request.getOrDefault("riskLevel", "LOW"));
        boolean requiresApproval = Boolean.TRUE.equals(request.get("requiresApproval"));
        String description = (String) request.get("description");

        CommandTemplate template = templateRegistry.register(
                name, command, constraints, riskLevel, requiresApproval, description);
        return ResponseEntity.status(HttpStatus.CREATED).body(template);
    }

    // ---- 命令执行 ----

    @PostMapping("/sessions/{sessionId}/execute")
    @PreAuthorize("hasAuthority('" + Permissions.DIAGNOSIS_SESSION_CREATE + "')")
    public ResponseEntity<Map<String, Object>> executeCommand(
            @PathVariable Long sessionId,
            @RequestBody Map<String, Object> request) {
        Long templateId = request.get("templateId") instanceof Number number
                ? number.longValue()
                : null;
        @SuppressWarnings("unchecked")
        Map<String, String> parameters = (Map<String, String>) request.get("parameters");

        CommandResult result = executor.execute(currentOperator(), sessionId, templateId, parameters);

        if (result instanceof Refused refused) {
            return switch (refused.reason()) {
                case SESSION_CLOSED -> ResponseEntity.badRequest().body(Map.of("error", refused.error()));
                case NOT_OWNER -> ResponseEntity.status(HttpStatus.FORBIDDEN)
                        .body(Map.of("error", refused.error()));
                // 会话或模板不存在、参数不满足约束：沿用全局处理器的 404
                default -> throw new IllegalArgumentException(refused.error());
            };
        }
        if (result instanceof Rejected rejected) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of(
                    "error", rejected.reason(),
                    "command", rejected.resolvedCommand(),
                    "riskLevel", rejected.template().riskLevel().name()));
        }

        Executed executed = (Executed) result;
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("sessionId", sessionId);
        response.put("templateId", executed.template().id());
        response.put("resolvedCommand", executed.resolvedCommand());
        response.put("status", executed.success() ? executed.message() : "FAILED");
        response.put("simulated", executed.simulated());
        response.put("output", executed.output());
        if (!executed.success()) {
            response.put("error", executed.message());
            return ResponseEntity.status(HttpStatus.BAD_GATEWAY).body(response);
        }
        return ResponseEntity.ok(response);
    }

    // ---- 诊断审计查询（切片 42） ----

    /**
     * 诊断命令审计，按时间倒序。只有同时持有 {@code diagnosis:audit:read} 的角色可用。
     *
     * @param sessionId 只看某个诊断会话；为空时看全部
     */
    @GetMapping("/audit")
    @PreAuthorize("hasAuthority('" + Permissions.DIAGNOSIS_AUDIT_READ + "')")
    public ResponseEntity<Page<AuditRecordEntity>> diagnosisAudit(
            @RequestParam(required = false) Long sessionId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        PageRequest pageable = PageRequest.of(Math.max(page, 0),
                Math.min(Math.max(size, 1), MAX_AUDIT_PAGE_SIZE),
                Sort.by("eventTimestamp").descending());
        return ResponseEntity.ok(sessionId != null
                ? auditRepository.findByEntityTypeAndEntityId(
                        DiagnosisAuditService.SESSION_ENTITY_TYPE, String.valueOf(sessionId), pageable)
                : auditRepository.findByEntityType(DiagnosisAuditService.SESSION_ENTITY_TYPE, pageable));
    }

    private static String currentOperator() {
        return DiagnosisActor.operator(SecurityContextHolder.getContext().getAuthentication())
                .orElseThrow(() -> new AccessDeniedException("诊断操作必须由已认证用户发起"));
    }
}
