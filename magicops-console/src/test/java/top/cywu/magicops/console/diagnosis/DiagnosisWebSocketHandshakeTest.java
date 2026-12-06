package top.cywu.magicops.console.diagnosis;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.json.JsonMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.handler.AbstractWebSocketHandler;
import top.cywu.magicops.audit.entity.AuditRecordEntity;
import top.cywu.magicops.audit.repository.AuditRecordRepository;
import top.cywu.magicops.diagnosis.service.SessionManager;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 切片 42：在真实 Servlet 容器里验证诊断 WebSocket 的握手鉴权与命令审计链路。
 *
 * <p>MockMvc 不经过真正的握手分发，这里用 Tomcat 和标准 WebSocket 客户端走一遍。
 * 类名以 Test 结尾，surefire 默认包含，`make test` 会跑到它。
 * <ul>
 *   <li>持有 {@code diagnosis:session:create} 的用户能握手，命令经 WebSocket 下发并写审计；</li>
 *   <li>没有该权限的登录用户（开发人员）和未认证请求握手被拒；</li>
 *   <li>另一个用户不能连入他人的诊断会话。</li>
 * </ul>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties =
        // 独立的内存库：这个类会启动第二个 Spring 上下文，会话 ID 与默认上下文各自从 1 开始编号，
        // 共用同一个库会让按会话 ID 查审计的断言读到另一个上下文的记录
        "spring.datasource.url=jdbc:h2:mem:magicops-console-ws-it;DB_CLOSE_DELAY=-1;MODE=PostgreSQL")
class DiagnosisWebSocketHandshakeTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String SESSION_TYPE = "DiagnosisSession";
    private static final String FORBIDDEN_MESSAGE = "ERROR: 只能在本人的诊断会话中执行命令";
    private static final long AWAIT_MILLIS = 5_000;

    @LocalServerPort
    private int port;

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private AuditRecordRepository auditRepository;

    @Autowired
    private SessionManager sessionManager;

    private final StandardWebSocketClient client = new StandardWebSocketClient();

    /** 收集服务端文本帧和关闭状态的处理器。 */
    private static final class RecordingHandler extends AbstractWebSocketHandler {
        private final List<String> messages = new CopyOnWriteArrayList<>();
        private volatile CloseStatus closeStatus;

        @Override
        protected void handleTextMessage(WebSocketSession session, TextMessage message) {
            messages.add(message.getPayload());
        }

        @Override
        public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
            closeStatus = status;
        }

        List<String> messages() {
            return messages;
        }

        void awaitMessages(int count) throws InterruptedException {
            long deadline = System.currentTimeMillis() + AWAIT_MILLIS;
            while (messages.size() < count && System.currentTimeMillis() < deadline) {
                Thread.sleep(20);
            }
        }

        CloseStatus awaitClose() throws InterruptedException {
            long deadline = System.currentTimeMillis() + AWAIT_MILLIS;
            while (closeStatus == null && System.currentTimeMillis() < deadline) {
                Thread.sleep(20);
            }
            return closeStatus;
        }
    }

    /** 一次握手的结果：成功时带会话与处理器，被拒时带异常。 */
    private record Attempt(WebSocketSession session, RecordingHandler handler, Throwable error) {
        boolean rejected() {
            return error != null;
        }
    }

    private Attempt handshake(String authorization, long sessionId) {
        WebSocketHttpHeaders headers = new WebSocketHttpHeaders();
        if (authorization != null) {
            headers.add(HttpHeaders.AUTHORIZATION, authorization);
        }
        RecordingHandler handler = new RecordingHandler();
        try {
            WebSocketSession session = client.doHandshake(handler, headers,
                    new URI("ws://localhost:" + port + "/api/diagnosis/ws/sessions/" + sessionId))
                    .get(AWAIT_MILLIS, TimeUnit.MILLISECONDS);
            return new Attempt(session, handler, null);
        } catch (Exception e) {
            return new Attempt(null, handler, e);
        }
    }

    private static String basic(String username, String password) {
        return "Basic " + Base64.getEncoder().encodeToString(
                (username + ":" + password).getBytes(StandardCharsets.UTF_8));
    }

    private JsonNode postAsAdmin(String path, String body) throws Exception {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        var response = rest.withBasicAuth("admin", "magicops-admin")
                .postForEntity(path, new HttpEntity<>(body, headers), String.class);
        assertEquals(HttpStatus.CREATED, response.getStatusCode(), "响应体: " + response.getBody());
        return JSON.readTree(response.getBody());
    }

    private long createSession(String host) throws Exception {
        return postAsAdmin("/api/diagnosis/sessions",
                "{\"targetApp\":\"ws-app\",\"targetHost\":\"" + host + "\",\"targetPort\":8080}")
                .get("id").asLong();
    }

    /** 命令头先于执行审计到达，审计断言前轮询等待。 */
    private AuditRecordEntity awaitExecutedAudit(long sessionId, String templateName) throws InterruptedException {
        long deadline = System.currentTimeMillis() + AWAIT_MILLIS;
        while (System.currentTimeMillis() < deadline) {
            for (AuditRecordEntity record : auditRepository.findByEntityTypeAndEntityId(
                    SESSION_TYPE, String.valueOf(sessionId))) {
                if ("DIAGNOSIS_COMMAND_EXECUTED".equals(record.getEventType())
                        && record.getDetails() != null
                        && record.getDetails().contains("\"templateName\":\"" + templateName + "\"")) {
                    return record;
                }
            }
            Thread.sleep(20);
        }
        return fail("WebSocket 通道的命令应写执行审计");
    }

    @Test
    void operatorHandshake_succeeds_andWebSocketCommandIsAudited() throws Exception {
        long sessionId = createSession("10.62.0.1");
        postAsAdmin("/api/diagnosis/templates",
                "{\"name\":\"ws-thread\",\"command\":\"thread -n {count}\",\"riskLevel\":\"LOW\"}");

        Attempt attempt = handshake(basic("admin", "magicops-admin"), sessionId);
        assertFalse(attempt.rejected(), "持有诊断权限的用户握手应成功: " + attempt.error());
        attempt.handler().awaitMessages(1);
        attempt.session().sendMessage(new TextMessage("ws-thread count=5"));
        attempt.handler().awaitMessages(2);
        List<String> messages = attempt.handler().messages();
        assertTrue(messages.get(0).startsWith("已连接到诊断会话 " + sessionId), "连接建立后先收到欢迎消息");
        assertTrue(messages.contains("[ws-thread] Resolved: thread -n 5"), "命令头经 WebSocket 回传: " + messages);

        AuditRecordEntity audit = awaitExecutedAudit(sessionId, "ws-thread");
        assertEquals("admin", audit.getOperator(), "审计操作人是握手时的登录用户");
        assertTrue(audit.isCritical());
        attempt.session().close();
    }

    @Test
    void userWithoutDiagnosisPermission_cannotHandshake() throws Exception {
        long sessionId = createSession("10.62.0.2");

        Attempt attempt = handshake(basic("developer", "dev123"), sessionId);

        assertTrue(attempt.rejected(), "WebSocket 通道与 REST 一样要求 diagnosis:session:create");
    }

    @Test
    void unauthenticatedHandshake_isRejected() throws Exception {
        long sessionId = createSession("10.62.0.3");

        assertTrue(handshake(null, sessionId).rejected(), "未认证请求不能建立诊断 WebSocket");
    }

    @Test
    void anotherUser_cannotConnectToSomeoneElsesSession() throws Exception {
        var foreign = sessionManager.createSession("ws-app", "10.62.0.4", 8080, null, "someone-else");

        Attempt attempt = handshake(basic("admin", "magicops-admin"), foreign.id());

        if (attempt.rejected()) {
            return; // 握手阶段即被拒同样满足要求
        }
        // 握手通过（admin 有诊断权限），连接建立后服务端发现会话不属于本人
        attempt.handler().awaitMessages(1);
        assertEquals(List.of(FORBIDDEN_MESSAGE), attempt.handler().messages(), "他人会话只返回拒绝原因");
        assertEquals(CloseStatus.POLICY_VIOLATION, attempt.handler().awaitClose());
    }
}
