package top.cywu.magicops.diagnosis.service;

import org.springframework.stereotype.Service;
import top.cywu.magicops.diagnosis.model.CommandResult;
import top.cywu.magicops.diagnosis.model.CommandResult.Executed;
import top.cywu.magicops.diagnosis.model.CommandResult.Rejected;
import top.cywu.magicops.diagnosis.model.CommandResult.Refused;
import top.cywu.magicops.diagnosis.model.CommandTemplate;
import top.cywu.magicops.diagnosis.model.DiagnosisSession;

import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * 诊断命令执行（切片 42）。REST 与 WebSocket 两条通道都经过这里，保证校验顺序、
 * 输出脱敏和审计在两条通道上一致：
 * <ol>
 *   <li>会话存在、未关闭、属于当前操作人；</li>
 *   <li>模板已注册，参数满足约束；需要审批的模板拒绝；</li>
 *   <li>下发前回调 {@link Listener#onResolved}，输出逐帧脱敏后回调 {@link Listener#onFrame}；</li>
 *   <li>下发后写执行审计；被拒绝的请求写拒绝审计。</li>
 * </ol>
 */
@Service
public class DiagnosisCommandExecutor {

    /** 执行过程中的输出回调，由通道决定怎么呈现。 */
    public interface Listener {

        /** 命令确定下发、尚未交给 Tunnel 时调用一次。 */
        default void onResolved(CommandTemplate template, String resolvedCommand) {
        }

        /** 每收到一帧输出，脱敏后调用。 */
        default void onFrame(String maskedFrame) {
        }
    }

    private static final Listener NOOP = new Listener() {
    };

    private final SessionManager sessionManager;
    private final CommandTemplateRegistry templateRegistry;
    private final OutputMaskingService maskingService;
    private final TunnelClient tunnelClient;
    private final DiagnosisAuditService auditService;

    public DiagnosisCommandExecutor(SessionManager sessionManager,
                                    CommandTemplateRegistry templateRegistry,
                                    OutputMaskingService maskingService,
                                    TunnelClient tunnelClient,
                                    DiagnosisAuditService auditService) {
        this.sessionManager = sessionManager;
        this.templateRegistry = templateRegistry;
        this.maskingService = maskingService;
        this.tunnelClient = tunnelClient;
        this.auditService = auditService;
    }

    /**
     * 按模板 ID 执行（REST 通道）。
     */
    public CommandResult execute(String operator, Long sessionId, Long templateId,
                                 Map<String, String> parameters) {
        return execute(operator, sessionId, templateId, parameters, NOOP);
    }

    /**
     * 按模板名称执行（WebSocket 通道）。未注册的名称视为自由命令，同样写拒绝审计。
     */
    public CommandResult executeByName(String operator, Long sessionId, String templateName,
                                       Map<String, String> parameters, Listener listener) {
        Optional<CommandTemplate> template = templateRegistry.findByName(templateName);
        if (template.isEmpty()) {
            DiagnosisSession session = sessionManager.getSession(sessionId).orElse(null);
            if (session != null) {
                auditService.recordRejected(operator, session, null, templateName, null, parameters, null,
                        "未知命令模板");
            }
            return new Refused(Refused.Reason.TEMPLATE_NOT_FOUND, "未知命令模板: " + templateName);
        }
        return execute(operator, sessionId, template.get().id(), parameters, listener);
    }

    /**
     * 校验并下发一条诊断命令。
     *
     * @param operator     已认证的操作人，由调用方从登录身份取得
     * @param sessionId    诊断会话 ID
     * @param templateId   命令模板 ID
     * @param parameters   模板参数，可为空
     * @param listener     输出回调
     * @return 执行、拒绝或未执行的结果
     * @throws top.cywu.magicops.audit.service.AuditWriteException 执行审计写入失败
     */
    public CommandResult execute(String operator, Long sessionId, Long templateId,
                                 Map<String, String> parameters, Listener listener) {
        Optional<DiagnosisSession> found = sessionManager.getSession(sessionId);
        if (found.isEmpty()) {
            return new Refused(Refused.Reason.SESSION_NOT_FOUND, "会话不存在");
        }
        DiagnosisSession session = found.get();
        if (operator == null || !operator.equals(session.operator())) {
            return new Refused(Refused.Reason.NOT_OWNER, "只能在本人的诊断会话中执行命令");
        }
        if (session.status() != DiagnosisSession.SessionStatus.ACTIVE) {
            return new Refused(Refused.Reason.SESSION_CLOSED, "会话已关闭");
        }
        if (sessionManager.isExpired(session)) {
            // 定时清理还没跑到：就地置为 TIMEOUT，超时的会话不能再下发命令
            sessionManager.cleanupExpiredSessions();
            return new Refused(Refused.Reason.SESSION_CLOSED, "会话已超时关闭");
        }
        if (templateId == null) {
            return new Refused(Refused.Reason.TEMPLATE_NOT_FOUND, "模板不存在");
        }
        CommandTemplate template = templateRegistry.getTemplate(templateId).orElse(null);
        if (template == null) {
            return new Refused(Refused.Reason.TEMPLATE_NOT_FOUND, "模板不存在");
        }

        String resolvedCommand;
        try {
            resolvedCommand = templateRegistry.resolve(templateId, parameters);
        } catch (IllegalArgumentException e) {
            auditService.recordRejected(operator, session, template, parameters, null,
                    "参数不满足约束: " + e.getMessage());
            return new Refused(Refused.Reason.PARAMETER_INVALID, e.getMessage());
        }
        if (template.requiresApproval()) {
            auditService.recordRejected(operator, session, template, parameters, resolvedCommand, "需要额外审批");
            return new Rejected(template, resolvedCommand, "此命令需要额外审批");
        }

        MaskedOutput output = new MaskedOutput(listener);
        listener.onResolved(template, resolvedCommand);
        long startNanos = System.nanoTime();
        TunnelResult result;
        try {
            result = tunnelClient.execute(session.agentId(), resolvedCommand, output);
        } catch (RuntimeException e) {
            auditService.recordExecuted(operator, session, template, parameters, resolvedCommand,
                    false, false, e.getClass().getSimpleName() + ": " + e.getMessage(),
                    elapsedMs(startNanos), output.text());
            throw e;
        }
        auditService.recordExecuted(operator, session, template, parameters, resolvedCommand,
                result.success(), result.simulated(), result.message(),
                elapsedMs(startNanos), output.text());
        return new Executed(template, resolvedCommand, output.text(),
                result.success(), result.simulated(), result.message());
    }

    private static long elapsedMs(long startNanos) {
        return (System.nanoTime() - startNanos) / 1_000_000;
    }

    /** 每帧先脱敏再转发，同时累积脱敏后的全文供审计计算摘要。真实 Tunnel 可能从容器线程回调，故同步。 */
    private final class MaskedOutput implements Consumer<String> {

        private final Listener listener;
        private final StringBuilder text = new StringBuilder();

        private MaskedOutput(Listener listener) {
            this.listener = listener;
        }

        @Override
        public synchronized void accept(String frame) {
            String masked = maskingService.mask(frame);
            text.append(masked);
            listener.onFrame(masked);
        }

        private synchronized String text() {
            return text.toString();
        }
    }
}
