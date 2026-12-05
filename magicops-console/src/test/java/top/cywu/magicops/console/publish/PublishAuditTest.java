package top.cywu.magicops.console.publish;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import top.cywu.magicops.audit.model.AuditEventType;
import top.cywu.magicops.audit.model.AuditRecord;
import top.cywu.magicops.audit.service.AuditService;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 切片 39：Console 发布与下线审计集成测试。
 *
 * <p>用 JDK 内置 HttpServer 充当 Runtime 桩，覆盖关闭标准：
 * <ul>
 *   <li>发布成功：Console 审计含 {@code PACKAGE_SIGNED} 与 {@code PACKAGE_PUSHED}，操作人为登录用户</li>
 *   <li>推送被 Runtime 拒绝：只有 {@code PACKAGE_SIGNED}，没有 {@code PACKAGE_PUSHED}</li>
 *   <li>下线成功：Console 审计含 {@code PACKAGE_DEACTIVATED}，带操作人和原因</li>
 *   <li>下线被 Runtime 拒绝：不写审计</li>
 *   <li>发布不存在的脚本：返回 404，不签名、不推送</li>
 * </ul>
 */
@SpringBootTest
@AutoConfigureMockMvc
class PublishAuditTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String ADMIN = "admin";
    private static final String ADMIN_PASS = "magicops-admin";
    private static final String DEVELOPER = "developer";
    private static final String DEV_PASS = "dev123";
    private static final String APPROVER = "approver";
    private static final String APPR_PASS = "appr123";

    private static final String ENTITY_TYPE = "PublishPackage";
    /** PackageBuildService 目前对每个发布包固定使用该版本号。 */
    private static final String PACKAGE_VERSION = "1.0.0";

    private static final AtomicInteger packageStatus = new AtomicInteger(200);
    private static final AtomicInteger deactivateStatus = new AtomicInteger(200);
    private static final List<String> receivedPackages = new CopyOnWriteArrayList<>();
    private static final List<String> receivedDeactivations = new CopyOnWriteArrayList<>();
    private static HttpServer runtime;
    /** 下线原因的唯一序号，见 {@link #uniqueReason(String)}。 */
    private static final AtomicInteger reasonSequence = new AtomicInteger();

    // 在类加载时启动桩，保证 Spring 解析 magicops.runtime.url 时端口已就绪
    static {
        try {
            runtime = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        } catch (IOException e) {
            throw new IllegalStateException("无法启动 Runtime 桩", e);
        }
        runtime.createContext("/api/packages/deactivate", exchange -> {
            receivedDeactivations.add(readBody(exchange));
            respond(exchange, deactivateStatus.get());
        });
        runtime.createContext("/api/packages", exchange -> {
            receivedPackages.add(readBody(exchange));
            respond(exchange, packageStatus.get());
        });
        runtime.start();
    }

    @DynamicPropertySource
    static void runtimeUrl(DynamicPropertyRegistry registry) {
        registry.add("magicops.runtime.url",
                () -> "http://127.0.0.1:" + runtime.getAddress().getPort());
    }

    @AfterAll
    static void stopRuntime() {
        runtime.stop(0);
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private AuditService auditService;

    @BeforeEach
    void resetStub() {
        packageStatus.set(200);
        deactivateStatus.set(200);
    }

    @Test
    void publishAcceptedByRuntime_recordsSignedAndPushed() throws Exception {
        long scriptId = createApprovedScript("publish-audit-accepted");
        int packagesBefore = receivedPackages.size();

        mockMvc.perform(publishAsAdmin(scriptId))
                .andExpect(status().isOk());

        assertEquals(packagesBefore + 1, receivedPackages.size(), "Runtime 桩应收到一个发布包");

        AuditRecord signed = only(publishAudit(scriptId, AuditEventType.PACKAGE_SIGNED));
        assertEquals(ADMIN, signed.operator(), "签名审计的操作人应为登录用户");
        assertEquals(PACKAGE_VERSION, signed.entityId());
        assertTrue(signed.critical(), "签名审计应为关键审计");
        assertEquals("development", signed.details().get("environment"));
        assertNotNull(signed.details().get("keyId"), "签名审计应记录 keyId");
        assertEquals(1, signed.details().get("scriptCount"));

        AuditRecord pushed = only(publishAudit(scriptId, AuditEventType.PACKAGE_PUSHED));
        assertEquals(ADMIN, pushed.operator(), "推送审计的操作人应为登录用户");
        assertEquals(PACKAGE_VERSION, pushed.entityId());
        assertTrue(pushed.critical(), "推送审计应为关键审计");
        assertTrue(String.valueOf(pushed.details().get("runtimeUrl")).contains("127.0.0.1"),
                "推送审计应记录 Runtime 地址");
    }

    @Test
    void publishRejectedByRuntime_recordsSignedOnly() throws Exception {
        long scriptId = createApprovedScript("publish-audit-rejected");
        packageStatus.set(422);

        MvcResult result = mockMvc.perform(publishAsAdmin(scriptId))
                .andExpect(status().isBadGateway())
                .andReturn();

        assertEquals("push_failed", json(result).get("status").asText());
        assertEquals(1, publishAudit(scriptId, AuditEventType.PACKAGE_SIGNED).size(),
                "推送前已签名，应保留 PACKAGE_SIGNED");
        assertTrue(publishAudit(scriptId, AuditEventType.PACKAGE_PUSHED).isEmpty(),
                "推送被拒不应记录 PACKAGE_PUSHED");
    }

    @Test
    void publishMissingScript_returns404WithoutSigningOrPushing() throws Exception {
        int packagesBefore = receivedPackages.size();

        MvcResult result = mockMvc.perform(publishAsAdmin(999999L))
                .andExpect(status().isNotFound())
                .andReturn();

        assertEquals("error", json(result).get("status").asText(), "响应体形状应保持不变");
        assertEquals(packagesBefore, receivedPackages.size(), "脚本不存在时不应推送");
    }

    @Test
    void deactivateAcceptedByRuntime_recordsOperatorAndReason() throws Exception {
        String reason = uniqueReason("审计测试下线");

        mockMvc.perform(deactivateAsAdmin(reason))
                .andExpect(status().isOk());

        AuditRecord record = only(deactivateAudit(reason));
        assertEquals(ADMIN, record.operator(), "下线审计的操作人应为登录用户");
        assertEquals("active", record.entityId());
        assertTrue(record.critical(), "下线审计应为关键审计");
        assertEquals("console", record.details().get("stage"));
        assertEquals(reason, record.details().get("reason"));

        String body = receivedDeactivations.get(receivedDeactivations.size() - 1);
        assertTrue(body.contains("\"operator\":\"admin\""), "下线请求应携带操作人");
    }

    @Test
    void deactivateRejectedByRuntime_recordsNothing() throws Exception {
        String reason = uniqueReason("被拒的下线");
        deactivateStatus.set(401);

        MvcResult result = mockMvc.perform(deactivateAsAdmin(reason))
                .andExpect(status().isBadGateway())
                .andReturn();

        assertEquals("deactivate_failed", json(result).get("status").asText());
        assertTrue(deactivateAudit(reason).isEmpty(), "Runtime 未接受下线时不应写审计");
    }

    @Test
    void deactivateWithoutReason_usesDefaultReason() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/scripts/deactivate")
                        .with(httpBasic(ADMIN, ADMIN_PASS))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":null}"))
                .andExpect(status().isOk())
                .andReturn();

        assertEquals("未提供", json(result).get("reason").asText());
        AuditRecord record = auditService.findByEntity(ENTITY_TYPE, "active").stream()
                .filter(r -> r.eventType() == AuditEventType.PACKAGE_DEACTIVATED)
                .filter(r -> "console".equals(r.details().get("stage")))
                .filter(r -> "未提供".equals(r.details().get("reason")))
                .reduce((a, b) -> b)
                .orElseThrow(() -> new AssertionError("缺省原因的下线也应写审计"));
        assertEquals(ADMIN, record.operator());
    }

    // ---------- helpers ----------

    /**
     * 生成唯一的下线原因。不用 {@code System.nanoTime()}：它是开机以来的纳秒数，可能恰好是 11 位数字，
     * 会被 {@link top.cywu.magicops.audit.masking.AuditMaskingService} 当作手机号打码，
     * 落库后的 reason 就与发送的不一致，用例随即失败（CI runner 开机 10 到 100 秒之间时必然触发）。
     */
    private static String uniqueReason(String prefix) {
        return prefix + "-" + reasonSequence.incrementAndGet();
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder publishAsAdmin(long scriptId) {
        return post("/api/scripts/publish")
                .with(httpBasic(ADMIN, ADMIN_PASS))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"scriptIds\":[" + scriptId + "],\"environment\":\"development\"}");
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder deactivateAsAdmin(String reason) {
        return post("/api/scripts/deactivate")
                .with(httpBasic(ADMIN, ADMIN_PASS))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"" + reason + "\"}");
    }

    private JsonNode json(MvcResult result) throws Exception {
        return JSON.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    /** 发布包审计按 details.scriptIds 区分：版本号固定，无法作为唯一标识。 */
    private List<AuditRecord> publishAudit(long scriptId, AuditEventType type) {
        return auditService.findByEntity(ENTITY_TYPE, PACKAGE_VERSION).stream()
                .filter(r -> r.eventType() == type)
                .filter(r -> String.valueOf(r.details().get("scriptIds")).equals("[" + scriptId + "]"))
                .toList();
    }

    private List<AuditRecord> deactivateAudit(String reason) {
        return auditService.findByEntity(ENTITY_TYPE, "active").stream()
                .filter(r -> r.eventType() == AuditEventType.PACKAGE_DEACTIVATED)
                .filter(r -> "console".equals(r.details().get("stage")))
                .filter(r -> reason.equals(r.details().get("reason")))
                .toList();
    }

    private AuditRecord only(List<AuditRecord> records) {
        assertEquals(1, records.size(), "应恰好有一条审计记录: " + records);
        return records.get(0);
    }

    /** developer 创建并提交，approver 审批，得到可发布的 APPROVED 脚本。 */
    private long createApprovedScript(String name) throws Exception {
        MvcResult create = mockMvc.perform(post("/api/scripts")
                        .with(httpBasic(DEVELOPER, DEV_PASS))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"" + name + "\",\"projectCode\":\"hospital-a\","
                                + "\"scriptType\":\"DYNAMIC_QUERY\"}"))
                .andExpect(status().isCreated())
                .andReturn();
        long scriptId = json(create).get("id").asLong();

        mockMvc.perform(put("/api/scripts/" + scriptId + "/draft")
                        .with(httpBasic(DEVELOPER, DEV_PASS))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"SELECT 1\",\"routePath\":\"/api/audit-" + scriptId
                                + "\",\"routeMethod\":\"GET\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/scripts/" + scriptId + "/versions")
                        .with(httpBasic(DEVELOPER, DEV_PASS))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"version\":\"1.0.0\",\"riskLevel\":\"LOW\"}"))
                .andExpect(status().isCreated());
        mockMvc.perform(post("/api/scripts/" + scriptId + "/submit")
                        .with(httpBasic(DEVELOPER, DEV_PASS)))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/scripts/" + scriptId + "/approve")
                        .with(httpBasic(APPROVER, APPR_PASS))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"APPROVED\",\"comment\":\"audit test\"}"))
                .andExpect(status().isOk());
        return scriptId;
    }

    private static String readBody(HttpExchange exchange) throws IOException {
        try (InputStream in = exchange.getRequestBody()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static void respond(HttpExchange exchange, int status) throws IOException {
        byte[] body = "{\"status\":\"stub\"}".getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, body.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(body);
        }
    }
}
