package top.cywu.magicops.console.audit;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.json.JsonMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import top.cywu.magicops.audit.entity.AuditRecordEntity;
import top.cywu.magicops.audit.repository.AuditRecordRepository;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * 切片 47（C3）：审计导出。CSV、时间范围、权限码 {@code audit:export}，
 * 以及与查询口径一致的诊断审计隔离。
 */
@SpringBootTest
@AutoConfigureMockMvc
class AuditExportIntegrationTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String SELF_IP = "10.64.0.1";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private AuditRecordRepository auditRepository;

    private static RequestPostProcessor auditor() {
        return user("exporter-1").authorities(
                new SimpleGrantedAuthority("audit:read"), new SimpleGrantedAuthority("audit:export"),
                new SimpleGrantedAuthority("diagnosis:audit:read"));
    }

    private static RequestPostProcessor admin() {
        return httpBasic("admin", "magicops-admin");
    }

    private static RequestPostProcessor developer() {
        return httpBasic("developer", "dev123");
    }

    private static RequestPostProcessor reader(String... authorities) {
        return user("export-reader").authorities(Arrays.stream(authorities)
                .map(SimpleGrantedAuthority::new).toList().toArray(new SimpleGrantedAuthority[0]));
    }

    private static int sequence = 10;

    /** 写一条诊断审计，保证导出隔离测试有数据可查。每次调用用独立的目标主机。 */
    private long seedDiagnosisAudit() throws Exception {
        String host = "10.64." + (sequence / 250 + 1) + "." + (sequence++ % 250 + 1);
        MvcResult result = mockMvc.perform(post("/api/diagnosis/sessions")
                        .with(admin()).with(request -> {
                request.setRemoteAddr(SELF_IP);
                return request;
            })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"targetApp\":\"export-app\",\"targetHost\":\"" + host + "\",\"targetPort\":8080}"))
                .andReturn();
        assertEquals(201, result.getResponse().getStatus(), result.getResponse().getContentAsString());
        JsonNode session = JSON.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));

        MvcResult template = mockMvc.perform(post("/api/diagnosis/templates")
                        .with(admin()).with(request -> {
                request.setRemoteAddr(SELF_IP);
                return request;
            })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"export-thread-" + System.nanoTime()
                                + "\",\"command\":\"thread -n {count}\",\"riskLevel\":\"LOW\"}"))
                .andReturn();
        assertEquals(201, template.getResponse().getStatus());

        mockMvc.perform(post("/api/diagnosis/sessions/" + session.get("id").asLong() + "/execute")
                        .with(admin()).with(request -> {
                request.setRemoteAddr(SELF_IP);
                return request;
            })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"templateId\":" + JSON.readTree(template.getResponse()
                                .getContentAsString(StandardCharsets.UTF_8)).get("id").asLong()
                                + ",\"parameters\":{\"count\":\"1\"}}"))
                .andReturn();
        return auditRepository.findByEntityType("DiagnosisSession",
                        org.springframework.data.domain.Pageable.unpaged()).getTotalElements();
    }

    @Test
    void auditorWithExportPermission_downloadsCsvWithQuotedFields() throws Exception {
        long diagnosisBefore = seedDiagnosisAudit();

        Instant to = Instant.now().plusSeconds(1);
        Instant from = to.minusSeconds(3_600);
        MvcResult result = mockMvc.perform(get("/api/audit/export")
                        .param("from", from.toString()).param("to", to.toString())
                        .with(auditor()).with(request -> {
                request.setRemoteAddr(SELF_IP);
                return request;
            }))
                .andReturn();

        assertEquals(200, result.getResponse().getStatus());
        assertEquals("text/csv;charset=UTF-8", result.getResponse().getContentType());
        assertEquals("attachment; filename=audit-records.csv",
                result.getResponse().getHeader("Content-Disposition"));
        String csv = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertTrue(csv.startsWith("id,traceId,eventType,entityType,entityId,operator,eventTimestamp,critical,details\n"),
                "表头固定: " + csv.substring(0, 120));
        long diagnosisInExport = Arrays.stream(csv.split("\n"))
                .filter(line -> line.contains("\"DIAGNOSIS_") || line.contains(",\"DIAGNOSIS_") || line.contains(",DIAGNOSIS_"))
                .count();
        assertEquals(diagnosisBefore, diagnosisInExport, "审计员能导出诊断审计");
        long bodyLines = csv.split("\n").length - 1;
        assertEquals(auditRepository.count(), bodyLines, "时间范围覆盖了全部种子记录");
        // details 是 JSON，逗号和引号都在字段里：CSV 行的列数应固定
        for (String line : csv.split("\n")) {
            if (line.equals("id,traceId,eventType,entityType,entityId,operator,eventTimestamp,critical,details")) {
                continue;
            }
            long quotes = line.chars().filter(c -> c == '"').count();
            assertTrue(quotes % 2 == 0, "引号成对出现: " + line);
        }
    }

    @Test
    void exportRequiresTheExportPermission_notJustRead() throws Exception {
        Instant from = Instant.parse("2020-01-01T00:00:00Z");
        Instant to = Instant.parse("2100-01-01T00:00:00Z");
        String query = "/api/audit/export?from=" + from + "&to=" + to;

        mockMvc.perform(get(query).with(developer()).with(request -> {
                request.setRemoteAddr(SELF_IP);
                return request;
            }))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isForbidden());
        mockMvc.perform(get(query).with(reader("audit:read")).with(request -> {
                request.setRemoteAddr(SELF_IP);
                return request;
            }))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isForbidden());
        mockMvc.perform(get(query).with(reader("audit:export", "audit:read"))
                        .with(request -> {
                request.setRemoteAddr(SELF_IP);
                return request;
            }))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk());
    }

    @Test
    void exporterWithoutDiagnosisAuditPermission_getsNoDiagnosisRecords() throws Exception {
        long diagnosis = seedDiagnosisAudit();
        assertTrue(diagnosis >= 1);

        Instant to = Instant.now().plusSeconds(1);
        Instant from = to.minusSeconds(3_600);
        String query = "/api/audit/export?from=" + from + "&to=" + to;
        MvcResult result = mockMvc.perform(get(query).with(reader("audit:read", "audit:export"))
                        .with(request -> {
                request.setRemoteAddr(SELF_IP);
                return request;
            }))
                .andReturn();

        assertEquals(200, result.getResponse().getStatus());
        String csv = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertFalse(csv.contains("DIAGNOSIS_"), "没有诊断审计查看权限的导出不包含诊断记录");
        long bodyLines = csv.split("\n").length - 1;
        assertEquals(auditRepository.count() - diagnosis, bodyLines, "导出行数等于非诊断记录数");
    }
}
