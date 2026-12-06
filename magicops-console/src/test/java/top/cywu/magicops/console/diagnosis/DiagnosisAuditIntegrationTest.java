package top.cywu.magicops.console.diagnosis;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.json.JsonMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import top.cywu.magicops.audit.entity.AuditRecordEntity;
import top.cywu.magicops.audit.repository.AuditRecordRepository;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 切片 42：诊断命令审计与审计查询的集成测试（真实 H2 落库、方法级权限）。
 *
 * <p>覆盖关闭标准：
 * <ul>
 *   <li>执行命令后审计表里有 {@code DIAGNOSIS_COMMAND_EXECUTED}，操作人是登录用户</li>
 *   <li>需要审批的命令被拒绝，留下 {@code DIAGNOSIS_COMMAND_REJECTED}，没有下发</li>
 *   <li>会话的操作人取登录身份，请求体自报的 operatorId 不生效</li>
 *   <li>{@code diagnosis:audit:read} 只授予安全审计员和平台管理员；持有它的角色能查诊断审计</li>
 *   <li>只有 {@code audit:read} 的角色在通用审计接口的各个入口都查不到诊断记录</li>
 * </ul>
 *
 * <p>Spring 上下文在多个测试类之间共享，会话管理器、命令模板和审计表都是共用的单例。
 * 每个用例用自己的目标主机（每实例只允许一个活跃会话）和源 IP（限流按 IP 计数），
 * 只断言自己创建的会话和记录。
 */
@SpringBootTest
@AutoConfigureMockMvc
class DiagnosisAuditIntegrationTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String ADMIN = "admin";
    private static final String ADMIN_PASS = "magicops-admin";
    private static final String DEVELOPER = "developer";
    private static final String DEV_PASS = "dev123";
    private static final String SESSION_TYPE = "DiagnosisSession";
    private static final MediaType JSON_TYPE = MediaType.APPLICATION_JSON;

    private static int sequence = 0;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private AuditRecordRepository auditRepository;

    @Autowired
    private DataSource dataSource;

    /** 一个用例独占的目标主机；它同时决定该用例的源 IP（10.60.x.y 对应 10.61.x.y）。 */
    private record Target(String host) {
        RequestPostProcessor ip() {
            return request -> {
                request.setRemoteAddr(host.replace("10.60.", "10.61."));
                return request;
            };
        }
    }

    private static synchronized Target nextTarget() {
        int n = sequence++;
        return new Target("10.60." + (n / 250 + 1) + "." + (n % 250 + 1));
    }

    private static RequestPostProcessor asAdmin() {
        return httpBasic(ADMIN, ADMIN_PASS);
    }

    private static RequestPostProcessor asDeveloper() {
        return httpBasic(DEVELOPER, DEV_PASS);
    }

    private static RequestPostProcessor asAuditor() {
        return user("auditor-1").authorities(
                new SimpleGrantedAuthority("audit:read"), new SimpleGrantedAuthority("diagnosis:audit:read"));
    }

    private static RequestPostProcessor asReaderWithoutDiagnosisAudit() {
        return user("reader-1").authorities(new SimpleGrantedAuthority("audit:read"));
    }

    private JsonNode call(RequestBuilder request, int expectedStatus) throws Exception {
        MvcResult result = mockMvc.perform(request).andReturn();
        // JSON 响应是 UTF-8 字节；MockMvc 默认按 ISO-8859-1 解码，中文长度会算错
        String body = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertEquals(expectedStatus, result.getResponse().getStatus(), "响应体: " + body);
        return JSON.readTree(body);
    }

    private long createSession(Target target) throws Exception {
        JsonNode body = call(post("/api/diagnosis/sessions").with(asAdmin()).with(target.ip())
                .contentType(JSON_TYPE)
                .content("{\"targetApp\":\"audit-app\",\"targetHost\":\"" + target.host()
                        + "\",\"targetPort\":8080,\"operatorId\":999}"), 201);
        assertEquals(ADMIN, body.get("operator").asText(), "会话操作人是登录用户，请求体自报的 operatorId 不生效");
        return body.get("id").asLong();
    }

    private long registerTemplate(Target target, String name, String command, String riskLevel,
                                  boolean requiresApproval) throws Exception {
        JsonNode body = call(post("/api/diagnosis/templates").with(asAdmin()).with(target.ip())
                .contentType(JSON_TYPE)
                .content("{\"name\":\"" + name + "\",\"command\":\"" + command + "\",\"riskLevel\":\"" + riskLevel
                        + "\",\"requiresApproval\":" + requiresApproval + "}"), 201);
        return body.get("id").asLong();
    }

    private JsonNode execute(Target target, long sessionId, long templateId, String parameters) throws Exception {
        return call(post("/api/diagnosis/sessions/" + sessionId + "/execute").with(asAdmin()).with(target.ip())
                .contentType(JSON_TYPE)
                .content("{\"templateId\":" + templateId + ",\"parameters\":" + parameters + "}"), 200);
    }

    private List<AuditRecordEntity> sessionAudits(long sessionId) {
        return auditRepository.findByEntityTypeAndEntityId(SESSION_TYPE, String.valueOf(sessionId));
    }

    private static JsonNode details(AuditRecordEntity entity) throws Exception {
        return JSON.readTree(entity.getDetails());
    }

    private long totalElements(Target target, String path, RequestPostProcessor auth) throws Exception {
        return call(get(path).with(auth).with(target.ip()), 200).get("totalElements").asLong();
    }

    // ---- B1：命令执行写审计 ----

    @Test
    void executedCommand_isAuditedWithLoggedInOperatorCommandParamsAndOutputDigest() throws Exception {
        Target target = nextTarget();
        long sessionId = createSession(target);
        long templateId = registerTemplate(target, "it-thread", "thread -n {count}", "LOW", false);

        JsonNode response = execute(target, sessionId, templateId, "{\"count\":\"5\"}");

        assertTrue(response.get("simulated").asBoolean(), "未配置 Tunnel 时走模拟态");
        String output = response.get("output").asText();
        assertFalse(output.isBlank());

        List<AuditRecordEntity> audits = sessionAudits(sessionId);
        assertEquals(1, audits.size());
        AuditRecordEntity audit = audits.get(0);
        assertEquals("DIAGNOSIS_COMMAND_EXECUTED", audit.getEventType());
        assertEquals(ADMIN, audit.getOperator(), "审计操作人是登录用户");
        assertTrue(audit.isCritical(), "执行审计是关键审计");
        JsonNode details = details(audit);
        assertEquals("thread -n 5", details.get("resolvedCommand").asText());
        assertEquals("5", details.get("param.count").asText());
        assertEquals(target.host(), details.get("targetHost").asText());
        assertEquals("SUCCESS", details.get("status").asText());
        assertEquals(output.length(), details.get("outputChars").asInt(), "摘要长度等于返回给用户的脱敏输出");
        assertEquals(64, details.get("outputSha256").asText().length());
        assertFalse(audit.getDetails().contains(output), "审计不落输出原文");
    }

    @Test
    void commandNeedingApproval_isRejectedAndAudited() throws Exception {
        Target target = nextTarget();
        long sessionId = createSession(target);
        long templateId = registerTemplate(target, "it-retransform", "retransform {path}", "CRITICAL", true);

        mockMvc.perform(post("/api/diagnosis/sessions/" + sessionId + "/execute").with(asAdmin()).with(target.ip())
                        .contentType(JSON_TYPE)
                        .content("{\"templateId\":" + templateId + ",\"parameters\":{\"path\":\"/tmp/A.class\"}}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.riskLevel").value("CRITICAL"));

        List<AuditRecordEntity> audits = sessionAudits(sessionId);
        assertEquals(1, audits.size());
        AuditRecordEntity audit = audits.get(0);
        assertEquals("DIAGNOSIS_COMMAND_REJECTED", audit.getEventType());
        assertEquals(ADMIN, audit.getOperator());
        assertFalse(audit.isCritical());
        assertEquals("retransform /tmp/A.class", details(audit).get("resolvedCommand").asText(),
                "拒绝审计记下本要下发的命令");
    }

    @Test
    void developer_cannotCreateSessionsOrExecuteCommands() throws Exception {
        Target target = nextTarget();

        mockMvc.perform(post("/api/diagnosis/sessions").with(asDeveloper()).with(target.ip())
                        .contentType(JSON_TYPE)
                        .content("{\"targetApp\":\"audit-app\",\"targetHost\":\"" + target.host()
                                + "\",\"targetPort\":8080}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/diagnosis/sessions/1/execute").with(asDeveloper()).with(target.ip())
                        .contentType(JSON_TYPE).content("{\"templateId\":1}"))
                .andExpect(status().isForbidden());
    }

    // ---- B2：审计查询与权限 ----

    @Test
    void permissionIsGrantedOnlyToAuditorAndPlatformAdmin() {
        List<String> roles = new JdbcTemplate(dataSource).queryForList(
                "SELECT r.name FROM role_permissions rp"
                        + " JOIN roles r ON r.id = rp.role_id"
                        + " JOIN permissions p ON p.id = rp.permission_id"
                        + " WHERE p.code = 'diagnosis:audit:read' ORDER BY r.name",
                String.class);

        assertEquals(List.of("AUDITOR", "PLATFORM_ADMIN"), roles, "诊断审计只对安全审计员和平台管理员开放");
    }

    @Test
    void admin_readsDiagnosisAuditThroughDedicatedEndpoint_aloneAndScopedToASession() throws Exception {
        Target target = nextTarget();
        long sessionId = createSession(target);
        long templateId = registerTemplate(target, "it-thread-scoped", "thread -n {count}", "LOW", false);
        execute(target, sessionId, templateId, "{\"count\":\"3\"}");

        JsonNode page = call(get("/api/diagnosis/audit").with(asAdmin()).with(target.ip()), 200);
        assertTrue(page.get("totalElements").asLong() >= 1);
        for (JsonNode record : page.get("content")) {
            assertTrue(record.get("eventType").asText().startsWith("DIAGNOSIS_"), "诊断审计接口只返回诊断事件");
            assertEquals(SESSION_TYPE, record.get("entityType").asText());
        }

        JsonNode scoped = call(get("/api/diagnosis/audit").param("sessionId", String.valueOf(sessionId))
                .with(asAdmin()).with(target.ip()), 200);
        assertEquals(1, scoped.get("totalElements").asLong());
        assertEquals("thread -n 3",
                JSON.readTree(scoped.at("/content/0/details").asText()).get("resolvedCommand").asText());
    }

    @Test
    void auditorRole_readsDiagnosisAudit_butCannotCreateSessions() throws Exception {
        Target target = nextTarget();
        long sessionId = createSession(target);
        long templateId = registerTemplate(target, "it-thread-auditor", "thread -n {count}", "LOW", false);
        execute(target, sessionId, templateId, "{\"count\":\"4\"}");

        JsonNode scoped = call(get("/api/diagnosis/audit").param("sessionId", String.valueOf(sessionId))
                .with(asAuditor()).with(target.ip()), 200);
        assertEquals(1, scoped.get("totalElements").asLong(), "安全审计员能查诊断审计");
        assertEquals("DIAGNOSIS_COMMAND_EXECUTED", scoped.at("/content/0/eventType").asText());

        mockMvc.perform(post("/api/diagnosis/sessions").with(asAuditor()).with(target.ip())
                        .contentType(JSON_TYPE)
                        .content("{\"targetApp\":\"audit-app\",\"targetHost\":\"" + target.host()
                                + "\",\"targetPort\":8080}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void roleWithOnlyAuditRead_cannotReachDiagnosisAudit() throws Exception {
        Target target = nextTarget();
        long sessionId = createSession(target);
        long templateId = registerTemplate(target, "it-thread-hidden", "thread -n {count}", "LOW", false);
        execute(target, sessionId, templateId, "{\"count\":\"7\"}");
        assertEquals(1, sessionAudits(sessionId).size());

        // 专用接口：403
        mockMvc.perform(get("/api/diagnosis/audit").with(asReaderWithoutDiagnosisAudit()).with(target.ip()))
                .andExpect(status().isForbidden());

        // 通用审计接口的各个入口：能访问，但查不到诊断记录
        long diagnosisRecords = auditRepository.findByEntityType(SESSION_TYPE, Pageable.unpaged()).getTotalElements();
        long diagnosisCritical = auditRepository.findByEntityType(SESSION_TYPE, Pageable.unpaged()).stream()
                .filter(AuditRecordEntity::isCritical).count();
        assertTrue(diagnosisCritical >= 1);

        for (RequestPostProcessor reader : List.of(asReaderWithoutDiagnosisAudit(), asDeveloper())) {
            assertEquals(auditRepository.count() - diagnosisRecords,
                    totalElements(target, "/api/audit?size=1", reader), "列表入口排除诊断记录");
            assertEquals(auditRepository.count() - diagnosisRecords,
                    totalElements(target, "/api/audit/time?from=2000-01-01T00:00:00Z&to=2100-01-01T00:00:00Z&size=1",
                            reader), "时间范围入口排除诊断记录");
            assertEquals(auditRepository.findByCriticalTrue(Pageable.unpaged()).getTotalElements() - diagnosisCritical,
                    totalElements(target, "/api/audit/critical?size=1", reader), "关键审计入口排除诊断记录");
        }

        RequestPostProcessor reader = asReaderWithoutDiagnosisAudit();
        mockMvc.perform(get("/api/audit/event/DIAGNOSIS_COMMAND_EXECUTED").with(reader).with(target.ip()))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/audit/entity/DiagnosisSession/" + sessionId).with(reader).with(target.ip()))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/audit/entity/diagnosissession/" + sessionId).with(reader).with(target.ip()))
                .andExpect(status().isForbidden());
    }

    @Test
    void admin_seesDiagnosisRecordsThroughGeneralAuditEndpoints() throws Exception {
        Target target = nextTarget();
        long sessionId = createSession(target);
        long templateId = registerTemplate(target, "it-thread-visible", "thread -n {count}", "LOW", false);
        execute(target, sessionId, templateId, "{\"count\":\"9\"}");

        assertEquals(auditRepository.count(), totalElements(target, "/api/audit?size=1", asAdmin()));
        assertEquals(auditRepository.findByCriticalTrue(Pageable.unpaged()).getTotalElements(),
                totalElements(target, "/api/audit/critical?size=1", asAdmin()));
        assertEquals(1, totalElements(target,
                "/api/audit/entity/DiagnosisSession/" + sessionId + "?size=1", asAdmin()));
        assertTrue(totalElements(target, "/api/audit/event/DIAGNOSIS_COMMAND_EXECUTED?size=1", asAdmin()) >= 1);
    }
}
