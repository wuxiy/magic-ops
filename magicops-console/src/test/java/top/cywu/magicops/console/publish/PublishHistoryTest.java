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

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 切片 41：发布历史落库集成测试。
 *
 * <p>用 JDK 内置 HttpServer 充当 Runtime 桩、真实 H2 落库，覆盖关闭标准：
 * <ul>
 *   <li>发布成功：{@code GET /api/publish} 新增一条 {@code SUCCESS} 记录，
 *       各字段与桩 Runtime 实际收到的发布包 manifest 一致</li>
 *   <li>推送被 Runtime 拒绝（非 2xx）：新增一条 {@code FAILED} 记录，不新增 {@code SUCCESS}</li>
 * </ul>
 *
 * <p>非 2xx 与连不上在 {@link PushService} 内部都表现为 {@code push()} 返回 false，
 * 本类用非 2xx 代表两种推送失败；连不上路径由单元测试覆盖。
 */
@SpringBootTest
@AutoConfigureMockMvc
class PublishHistoryTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String ADMIN = "admin";
    private static final String ADMIN_PASS = "magicops-admin";
    private static final String DEVELOPER = "developer";
    private static final String DEV_PASS = "dev123";
    private static final String APPROVER = "approver";
    private static final String APPR_PASS = "appr123";

    private static final AtomicInteger packageStatus = new AtomicInteger(200);
    private static final List<String> receivedPackages = new CopyOnWriteArrayList<>();
    private static HttpServer runtime;

    // 在类加载时启动桩，保证 Spring 解析 magicops.runtime.url 时端口已就绪
    static {
        try {
            runtime = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        } catch (IOException e) {
            throw new IllegalStateException("无法启动 Runtime 桩", e);
        }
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

    @BeforeEach
    void resetStub() {
        packageStatus.set(200);
    }

    @Test
    void publishAcceptedByRuntime_writesSuccessHistoryMatchingManifest() throws Exception {
        long scriptId = createApprovedScript("publish-history-success");
        Set<Long> idsBefore = historyIds();

        mockMvc.perform(publishAsAdmin(scriptId))
                .andExpect(status().isOk());

        JsonNode manifest = lastReceivedManifest();
        List<JsonNode> newRecords = newRecords(idsBefore);
        assertEquals(1, newRecords.size(), "发布成功后应恰好新增一条历史: " + newRecords);
        JsonNode record = newRecords.get(0);

        assertEquals("SUCCESS", record.get("status").asText());
        assertFieldMatchesManifest(record, manifest);
    }

    @Test
    void publishRejectedByRuntime_writesFailedHistoryAndNoNewSuccess() throws Exception {
        long scriptId = createApprovedScript("publish-history-failed");
        Set<Long> idsBefore = historyIds();
        int successBefore = countByStatus("SUCCESS");
        packageStatus.set(422);

        mockMvc.perform(publishAsAdmin(scriptId))
                .andExpect(status().isBadGateway());

        JsonNode manifest = lastReceivedManifest();
        List<JsonNode> newRecords = newRecords(idsBefore);
        assertEquals(1, newRecords.size(), "推送失败也应恰好新增一条历史: " + newRecords);
        JsonNode record = newRecords.get(0);

        assertEquals("FAILED", record.get("status").asText());
        assertFieldMatchesManifest(record, manifest);
        assertEquals(successBefore, countByStatus("SUCCESS"), "推送失败不得新增 SUCCESS 记录");
    }

    // ---------- helpers ----------

    /**
     * 逐字段断言历史记录与实际发布包一致。publishedAt 因数据库时间戳为微秒精度、
     * manifest 为纳秒精度，按毫秒截断比较。
     */
    private void assertFieldMatchesManifest(JsonNode record, JsonNode manifest) {
        assertEquals(manifest.get("projectCode").asText(), record.get("projectCode").asText());
        assertEquals(manifest.get("environment").asText(), record.get("environment").asText());
        assertEquals(manifest.get("packageVersion").asText(), record.get("packageVersion").asText());
        assertEquals("admin", record.get("publishedBy").asText(), "发布人应为登录用户");
        assertEquals(manifest.get("publishedBy").asText(), record.get("publishedBy").asText());
        assertEquals(manifest.get("keyId").asText(), record.get("keyId").asText());
        assertEquals(manifest.get("signAlg").asText(), record.get("signAlg").asText());
        assertEquals(manifest.get("metadataHash").asText(), record.get("metadataHash").asText());
        assertEquals(manifest.get("policyHash").asText(), record.get("policyHash").asText());
        assertFalse(record.get("keyId").asText().isEmpty(), "keyId 不应为空");
        assertFalse(record.get("signAlg").asText().isEmpty(), "signAlg 不应为空");
        assertFalse(record.get("metadataHash").asText().isEmpty(), "metadataHash 不应为空");
        assertFalse(record.get("policyHash").asText().isEmpty(), "policyHash 不应为空");
        Instant recordAt = Instant.parse(record.get("publishedAt").asText())
                .truncatedTo(ChronoUnit.MILLIS);
        Instant manifestAt = Instant.parse(manifest.get("publishedAt").asText())
                .truncatedTo(ChronoUnit.MILLIS);
        assertEquals(manifestAt, recordAt, "publishedAt 应与实际发布包一致");
    }

    /** 桩 Runtime 最近一次收到的发布包 manifest（推送被拒时包也已送达桩）。 */
    private JsonNode lastReceivedManifest() throws IOException {
        String body = receivedPackages.get(receivedPackages.size() - 1);
        return JSON.readTree(body).get("manifest");
    }

    /** 经 REST API（而非直查 Repository）读取历史第一页，按 id 前后差分定位本次新增。 */
    private List<JsonNode> history() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/publish")
                        .param("page", "0")
                        .param("size", "500")
                        .with(httpBasic(ADMIN, ADMIN_PASS)))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode content = JSON.readTree(
                result.getResponse().getContentAsString(StandardCharsets.UTF_8)).get("content");
        List<JsonNode> records = new ArrayList<>();
        content.forEach(records::add);
        return records;
    }

    private Set<Long> historyIds() throws Exception {
        Set<Long> ids = new HashSet<>();
        for (JsonNode record : history()) {
            ids.add(record.get("id").asLong());
        }
        return ids;
    }

    private int countByStatus(String status) throws Exception {
        int count = 0;
        for (JsonNode record : history()) {
            if (status.equals(record.get("status").asText())) {
                count++;
            }
        }
        return count;
    }

    private List<JsonNode> newRecords(Set<Long> idsBefore) throws Exception {
        List<JsonNode> records = new ArrayList<>();
        for (JsonNode record : history()) {
            if (!idsBefore.contains(record.get("id").asLong())) {
                records.add(record);
            }
        }
        return records;
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder publishAsAdmin(long scriptId) {
        return post("/api/scripts/publish")
                .with(httpBasic(ADMIN, ADMIN_PASS))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"scriptIds\":[" + scriptId + "],\"environment\":\"development\"}");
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
        long scriptId = JSON.readTree(create.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .get("id").asLong();

        mockMvc.perform(put("/api/scripts/" + scriptId + "/draft")
                        .with(httpBasic(DEVELOPER, DEV_PASS))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"SELECT 1\",\"routePath\":\"/api/history-" + scriptId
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
                        .content("{\"decision\":\"APPROVED\",\"comment\":\"history test\"}"))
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
