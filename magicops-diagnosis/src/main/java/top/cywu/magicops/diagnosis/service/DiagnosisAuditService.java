package top.cywu.magicops.diagnosis.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import top.cywu.magicops.audit.model.AuditEventType;
import top.cywu.magicops.audit.model.AuditRecord;
import top.cywu.magicops.audit.service.AuditService;
import top.cywu.magicops.diagnosis.model.CommandTemplate;
import top.cywu.magicops.diagnosis.model.DiagnosisSession;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 诊断命令审计（切片 42）。REST 与 WebSocket 两条执行通道都经过这里。
 *
 * <p>每条审计记录包含需求要求的五项：命令（模板名与解析后的完整命令）、参数、输出摘要、操作人、时间。
 * 输出摘要只记脱敏后输出的字符数和 SHA-256，不落输出原文：Arthas 输出里可能带患者对象，
 * 而审计脱敏只按 key 名称和号码模式处理，挡不住正文里的敏感内容。
 *
 * <p>执行审计是关键审计：写入失败抛出 {@code AuditWriteException}，调用方不返回输出。
 * 拒绝审计不是关键审计，拒绝本身不依赖审计存储。
 */
@Service
public class DiagnosisAuditService {

    /** 诊断审计挂在诊断会话这个实体上，{@code GET /api/audit/entity/DiagnosisSession/{id}} 按同一口径查询。 */
    public static final String SESSION_ENTITY_TYPE = "DiagnosisSession";

    /** 参数在 details 里的 key 前缀。名称含 password、token 等的参数由审计脱敏按 key 名称遮蔽。 */
    static final String PARAM_PREFIX = "param.";

    private static final Logger log = LoggerFactory.getLogger(DiagnosisAuditService.class);

    private final AuditService auditService;

    public DiagnosisAuditService(AuditService auditService) {
        this.auditService = auditService;
    }

    /**
     * 记录一次已下发的诊断命令。
     *
     * @param maskedOutput 脱敏后的输出，只用于计算摘要
     */
    public void recordExecuted(String operator, DiagnosisSession session, CommandTemplate template,
                               Map<String, String> parameters, String resolvedCommand,
                               boolean success, boolean simulated, String message,
                               long durationMs, String maskedOutput) {
        Map<String, Object> details = sessionDetails(session);
        details.put("templateId", template.id());
        details.put("templateName", template.name());
        details.put("riskLevel", template.riskLevel().name());
        details.put("resolvedCommand", resolvedCommand);
        putParameters(details, parameters);
        details.put("status", success ? "SUCCESS" : "FAILED");
        details.put("simulated", simulated);
        details.put("durationMs", durationMs);
        details.put("outputChars", maskedOutput.length());
        details.put("outputSha256", sha256(maskedOutput));
        if (!success) {
            details.put("errorMessage", message);
        }
        auditService.write(AuditRecord.critical(AuditEventType.DIAGNOSIS_COMMAND_EXECUTED,
                SESSION_ENTITY_TYPE, String.valueOf(session.id()), operator, details));
        log.info("diagnosis_command_executed sessionId={} template={} status={} operator={}",
                session.id(), template.name(), success ? "SUCCESS" : "FAILED", operator);
    }

    /**
     * 记录一次已注册模板被拒绝、没有下发的命令。{@code resolvedCommand} 是本要下发的完整命令，
     * 参数不满足约束时命令解析不出来，传空。
     */
    public void recordRejected(String operator, DiagnosisSession session, CommandTemplate template,
                               Map<String, String> parameters, String resolvedCommand, String reason) {
        recordRejected(operator, session, template.id(), template.name(), template.riskLevel().name(),
                parameters, resolvedCommand, reason);
    }

    /**
     * 记录一次被拒绝、没有下发的命令。未注册的模板名称（自由命令的尝试）没有模板对象，
     * {@code templateId} 为空、{@code templateName} 取请求里的名字。
     */
    public void recordRejected(String operator, DiagnosisSession session, Long templateId, String templateName,
                               String riskLevel, Map<String, String> parameters,
                               String resolvedCommand, String reason) {
        Map<String, Object> details = sessionDetails(session);
        details.put("templateId", templateId);
        details.put("templateName", templateName);
        if (riskLevel != null) {
            details.put("riskLevel", riskLevel);
        }
        if (resolvedCommand != null) {
            details.put("resolvedCommand", resolvedCommand);
        }
        putParameters(details, parameters);
        details.put("status", "REJECTED");
        details.put("reason", reason);
        auditService.write(AuditRecord.of(AuditEventType.DIAGNOSIS_COMMAND_REJECTED,
                SESSION_ENTITY_TYPE, String.valueOf(session.id()), operator, details));
        log.warn("diagnosis_command_rejected sessionId={} template={} reason={} operator={}",
                session.id(), templateName, reason, operator);
    }

    private static Map<String, Object> sessionDetails(DiagnosisSession session) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("targetApp", session.targetApp());
        details.put("targetHost", session.targetHost());
        details.put("targetPort", session.targetPort());
        return details;
    }

    private static void putParameters(Map<String, Object> details, Map<String, String> parameters) {
        if (parameters == null) {
            return;
        }
        for (Map.Entry<String, String> param : parameters.entrySet()) {
            details.put(PARAM_PREFIX + param.getKey(), param.getValue());
        }
    }

    static String sha256(String text) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("JVM 不支持 SHA-256", e);
        }
    }
}
