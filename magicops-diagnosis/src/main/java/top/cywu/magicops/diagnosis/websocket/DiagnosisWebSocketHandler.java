package top.cywu.magicops.diagnosis.websocket;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import top.cywu.magicops.diagnosis.model.CommandResult;
import top.cywu.magicops.diagnosis.model.CommandTemplate;
import top.cywu.magicops.diagnosis.model.DiagnosisSession;
import top.cywu.magicops.diagnosis.service.DiagnosisCommandExecutor;
import top.cywu.magicops.diagnosis.service.SessionManager;

import java.util.HashMap;
import java.util.Map;

/**
 * 诊断中心 WebSocket 消息处理器。
 *
 * <p>客户端通过 WebSocket 连接后发送文本命令，服务端解析命令模板、下发并流式返回脱敏后的输出。
 * 校验、脱敏与审计都在 {@link DiagnosisCommandExecutor} 里，与 REST 通道一致。
 *
 * <p>消息协议（纯文本）：
 * <pre>
 *   客户端发送: &lt;templateName&gt; [key1=value1 key2=value2 ...]
 *   服务端返回: 执行结果文本（含脱敏处理）
 * </pre>
 *
 * <p>示例：
 * <pre>
 *   &gt; thread-top10 count=5
 *   &lt; [thread-top10] Resolved: thread -n 5
 *   &lt; (模拟) Arthas 输出: ...
 * </pre>
 */
@Component
public class DiagnosisWebSocketHandler extends TextWebSocketHandler {

    private static final Logger log = LoggerFactory.getLogger(DiagnosisWebSocketHandler.class);

    private final SessionManager sessionManager;
    private final DiagnosisCommandExecutor executor;

    public DiagnosisWebSocketHandler(SessionManager sessionManager, DiagnosisCommandExecutor executor) {
        this.sessionManager = sessionManager;
        this.executor = executor;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) throws Exception {
        Long sessionId = getDiagnosisSessionId(session);
        if (sessionId == null) {
            log.warn("ws_connected_no_session_id wsSessionId={}", session.getId());
            session.sendMessage(new TextMessage("ERROR: 无法识别诊断会话 ID"));
            session.close(CloseStatus.BAD_DATA);
            return;
        }

        // 验证诊断会话存在且为 ACTIVE 状态
        var diagnosisSession = sessionManager.getSession(sessionId);
        if (diagnosisSession.isEmpty()) {
            log.warn("ws_connected_session_not_found diagnosisSessionId={}", sessionId);
            session.sendMessage(new TextMessage("ERROR: 诊断会话不存在: " + sessionId));
            session.close(CloseStatus.BAD_DATA);
            return;
        }

        DiagnosisSession ds = diagnosisSession.get();
        if (ds.status() != DiagnosisSession.SessionStatus.ACTIVE) {
            log.warn("ws_connected_session_inactive diagnosisSessionId={} status={}", sessionId, ds.status());
            session.sendMessage(new TextMessage("ERROR: 诊断会话已关闭 (状态: " + ds.status() + ")"));
            session.close(CloseStatus.BAD_DATA);
            return;
        }

        // 只允许创建会话的用户连入：命令审计的 operator 与会话的操作人保持一致
        String operator = getOperator(session);
        if (operator == null || !operator.equals(ds.operator())) {
            log.warn("ws_connected_forbidden diagnosisSessionId={} operator={}", sessionId, operator);
            session.sendMessage(new TextMessage("ERROR: 只能在本人的诊断会话中执行命令"));
            session.close(CloseStatus.POLICY_VIOLATION);
            return;
        }

        log.info("ws_connected wsSessionId={} diagnosisSessionId={} target={}:{}",
                session.getId(), sessionId, ds.targetHost(), ds.targetPort());
        session.sendMessage(new TextMessage("已连接到诊断会话 " + sessionId
                + " [" + ds.targetApp() + " @ " + ds.targetHost() + ":" + ds.targetPort() + "]"));
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) throws Exception {
        String payload = message.getPayload();
        if (payload == null || payload.isBlank()) {
            session.sendMessage(new TextMessage("ERROR: 空命令"));
            return;
        }

        Long sessionId = getDiagnosisSessionId(session);
        String operator = getOperator(session);
        log.debug("ws_message wsSessionId={} diagnosisSessionId={} payload={}", session.getId(), sessionId, payload);

        if (sessionId == null || operator == null) {
            session.sendMessage(new TextMessage("ERROR: 无法识别诊断会话或操作人，请重新建立连接"));
            return;
        }

        try {
            ParsedCommand parsed = parseCommand(payload.trim());

            CommandResult result = executor.executeByName(operator, sessionId, parsed.templateName(),
                    parsed.parameters(), new DiagnosisCommandExecutor.Listener() {
                        @Override
                        public void onResolved(CommandTemplate template,
                                               String resolvedCommand) {
                            send(session, "[" + template.name() + "] Resolved: " + resolvedCommand);
                        }

                        @Override
                        public void onFrame(String maskedFrame) {
                            send(session, maskedFrame);
                        }
                    });

            switch (result) {
                case CommandResult.Executed executed -> {
                    if (!executed.success()) {
                        send(session, "ERROR: 命令执行失败: " + executed.message());
                    }
                }
                case CommandResult.Rejected rejected -> send(session, "REJECTED: 命令 [" + rejected.template().name()
                        + "] 风险等级=" + rejected.template().riskLevel() + "，需要额外审批");
                case CommandResult.Refused refused -> send(session, "ERROR: " + refused.error());
            }

        } catch (IllegalArgumentException e) {
            send(session, "ERROR: " + e.getMessage());
        } catch (Exception e) {
            log.error("ws_execution_error wsSessionId={}", session.getId(), e);
            send(session, "ERROR: 命令执行异常: " + e.getMessage());
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) throws Exception {
        Long sessionId = getDiagnosisSessionId(session);
        log.info("ws_disconnected wsSessionId={} diagnosisSessionId={} status={}",
                session.getId(), sessionId, status);
    }

    @Override
    public void handleTransportError(WebSocketSession session, Throwable exception) throws Exception {
        Long sessionId = getDiagnosisSessionId(session);
        log.error("ws_transport_error wsSessionId={} diagnosisSessionId={}", session.getId(), sessionId, exception);
        if (session.isOpen()) {
            session.close(CloseStatus.SERVER_ERROR);
        }
    }

    // ---- 内部方法 ----

    private Long getDiagnosisSessionId(WebSocketSession session) {
        Object value = session.getAttributes().get(DiagnosisHandshakeInterceptor.ATTR_SESSION_ID);
        return value instanceof Long ? (Long) value : null;
    }

    /** 握手时记下的登录用户名。 */
    private String getOperator(WebSocketSession session) {
        Object value = session.getAttributes().get(DiagnosisHandshakeInterceptor.ATTR_OPERATOR);
        return value instanceof String ? (String) value : null;
    }

    /** 逐帧输出。真实 Tunnel 可能从容器线程回调，发送需要与连接关闭互斥。 */
    private static void send(WebSocketSession session, String text) {
        try {
            synchronized (session) {
                if (session.isOpen()) {
                    session.sendMessage(new TextMessage(text));
                }
            }
        } catch (Exception e) {
            log.warn("ws_send_failed wsSessionId={}", session.getId(), e);
        }
    }

    /**
     * 解析客户端发送的文本命令。
     * 格式: templateName [key1=value1 key2=value2 ...]
     */
    ParsedCommand parseCommand(String input) {
        String[] parts = input.split("\\s+", 2);
        String templateName = parts[0];

        Map<String, String> parameters = new HashMap<>();
        if (parts.length > 1) {
            String[] pairs = parts[1].trim().split("\\s+");
            for (String pair : pairs) {
                int eq = pair.indexOf('=');
                if (eq > 0 && eq < pair.length() - 1) {
                    parameters.put(pair.substring(0, eq), pair.substring(eq + 1));
                }
            }
        }

        return new ParsedCommand(templateName, parameters);
    }

    /**
     * 解析后的命令结构。
     */
    record ParsedCommand(String templateName, Map<String, String> parameters) {}
}
