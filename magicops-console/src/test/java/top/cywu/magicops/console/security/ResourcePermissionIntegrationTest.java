package top.cywu.magicops.console.security;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import top.cywu.magicops.audit.entity.AuditRecordEntity;
import top.cywu.magicops.audit.repository.AuditRecordRepository;
import top.cywu.magicops.core.model.Permissions;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 切片 51（D1）：资源级权限第一次在真实接口上生效。{@code @ResourcePermission} 和
 * {@code ResourcePermissionService} 此前存在但没有任何业务方法使用；数据源按项目隔离是
 * “资源权限必须覆盖项目”（`docs/architecture/security-and-governance.md`“授权”一节）里最小的可落地场景。
 *
 * <p>覆盖关闭标准：
 * <ul>
 *   <li>只持有数据源权限的用户：对本项目数据源可操作，对别的项目 403</li>
 *   <li>不授资源级权限的普通用户：即使有全局权限也按角色回退判定</li>
 *   <li>PLATFORM_ADMIN 一如既往全放行</li>
 *   <li>拒绝写 {@code ACCESS_DENIED} 安全审计，带资源与权限码</li>
 * </ul>
 */
@SpringBootTest
@AutoConfigureMockMvc
class ResourcePermissionIntegrationTest {

    private static final String SELF_IP = "10.65.0.1";
    private static final long OWN_PROJECT = 1L;   // 默认项目
    private static final long OTHER_PROJECT = 2L; // 测试里动态创建

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private AuditRecordRepository auditRepository;

    @Autowired
    private org.springframework.jdbc.core.JdbcTemplate jdbc;

    private long otherProjectId;

    /** 持有数据源管理权限但没有项目资源授权的用户。 */
    private static RequestPostProcessor projectAdmin(String... authorities) {
        return user("pm-user").authorities(Arrays.stream(authorities)
                .map(SimpleGrantedAuthority::new).toList().toArray(new SimpleGrantedAuthority[0]));
    }

    private static RequestPostProcessor samePermission() {
        return user("pm-user").authorities(
                new SimpleGrantedAuthority(Permissions.DATASOURCE_MANAGE),
                new SimpleGrantedAuthority(Permissions.ROLE_PROJECT_ADMIN));
    }

    @AfterEach
    void cleanup() {
        if (otherProjectId != 0) {
            jdbc.update("DELETE FROM resource_permissions");
            jdbc.update("DELETE FROM projects WHERE id = ?", otherProjectId);
            otherProjectId = 0;
        }
    }

    private long createOtherProject() {
        jdbc.update("INSERT INTO projects (code, name, owner, enabled, created_at, updated_at) "
                + "VALUES (?, ?, 'system', true, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)",
                "rp-" + System.nanoTime(), "资源权限测试项目");
        Long id = jdbc.queryForObject("SELECT id FROM projects WHERE code LIKE 'rp-%' ORDER BY id DESC LIMIT 1", Long.class);
        assertNotNull(id);
        otherProjectId = id;
        return id;
    }

    private long grantResourcePermission(long userId, String resourceType, long resourceId, String permission) {
        jdbc.update("INSERT INTO resource_permissions (user_id, resource_type, resource_id, permission_code, granted_at, granted_by) "
                        + "VALUES (?, ?, ?, ?, CURRENT_TIMESTAMP, 'test')",
                userId, resourceType, String.valueOf(resourceId), permission);
        return jdbc.queryForObject("SELECT id FROM resource_permissions ORDER BY id DESC LIMIT 1", Long.class);
    }

    private long userId(String username) {
        return jdbc.queryForObject("SELECT id FROM users WHERE username = ?", Long.class, username);
    }

    private long createDataSource(long projectId) throws Exception {
        String body = "{\"name\":\"rp-ds-" + System.nanoTime()
                + "\",\"jdbcUrl\":\"jdbc:h2:mem:rp" + System.nanoTime() + "\",\"projectId\":" + projectId + "}";
        var result = mockMvc.perform(post("/api/datasources").with(samePermission())
                        .with(request -> {
                            request.setRemoteAddr(SELF_IP);
                            return request;
                        })
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andReturn();
        String json = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
        return com.fasterxml.jackson.databind.json.JsonMapper.builder().build().readTree(json).get("id").asLong();
    }

    // ---- 授权判定 ----

    @Test
    void userGrantedProjectResource_canOperateItsOwnProjectButNotAnother() throws Exception {
        long own = createDataSource(OWN_PROJECT);
        long otherProject = createOtherProject();
        grantResourcePermission(userId("admin"), "project", OTHER_PROJECT, Permissions.DATASOURCE_MANAGE);
        // 用 admin 演示资源授权：admin 同时是 PLATFORM_ADMIN，不能体现限制；换成专设用户
        jdbc.update("DELETE FROM resource_permissions");

        long restrictedUser = createUserWithProjectAuthority("rp-user-1", "limited");
        grantResourcePermission(restrictedUser, "project", OWN_PROJECT, Permissions.DATASOURCE_MANAGE);

        // 授权项目内：可以创建
        mockMvc.perform(post("/api/datasources").with(user("rp-user-1").authorities(
                        new SimpleGrantedAuthority(Permissions.DATASOURCE_MANAGE)))
                        .with(request -> {
                            request.setRemoteAddr(SELF_IP);
                            return request;
                        })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"rp-ds-ok\",\"jdbcUrl\":\"jdbc:h2:mem:rpok\",\"projectId\":" + OWN_PROJECT + "}"))
                .andExpect(status().isCreated());

        // 未授权项目：列表按项目过滤要 403
        mockMvc.perform(get("/api/datasources").param("projectId", String.valueOf(otherProject))
                        .with(user("rp-user-1").authorities(new SimpleGrantedAuthority(Permissions.DATASOURCE_MANAGE)))
                        .with(request -> {
                            request.setRemoteAddr(SELF_IP);
                            return request;
                        }))
                .andExpect(status().isForbidden());
    }

    @Test
    void userWithoutResourceGrant_cannotAccessAnyProjectScopedList() throws Exception {
        createOtherProject();
        createUserWithProjectAuthority("rp-user-2", "nomatch");

        mockMvc.perform(get("/api/datasources").param("projectId", String.valueOf(OTHER_PROJECT))
                        .with(user("rp-user-2").authorities(new SimpleGrantedAuthority(Permissions.DATASOURCE_MANAGE)))
                        .with(request -> {
                            request.setRemoteAddr(SELF_IP);
                            return request;
                        }))
                .andExpect(status().isForbidden());
    }

    @Test
    void platformAdminBypassesResourceChecks() throws Exception {
        createOtherProject();

        mockMvc.perform(get("/api/datasources").param("projectId", String.valueOf(OTHER_PROJECT))
                        .with(user("boss").authorities(
                                new SimpleGrantedAuthority(Permissions.DATASOURCE_MANAGE),
                                new SimpleGrantedAuthority(Permissions.ROLE_PLATFORM_ADMIN)))
                        .with(request -> {
                            request.setRemoteAddr(SELF_IP);
                            return request;
                        }))
                .andExpect(status().isOk());
    }

    @Test
    void denialIsAuditedWithResourceAndPermission() throws Exception {
        createOtherProject();
        createUserWithProjectAuthority("rp-user-3", "audit");
        long before = auditRepository.findByOperator("rp-user-3",
                org.springframework.data.domain.Pageable.unpaged()).getTotalElements();

        mockMvc.perform(get("/api/datasources").param("projectId", String.valueOf(OTHER_PROJECT))
                        .with(user("rp-user-3").authorities(new SimpleGrantedAuthority(Permissions.DATASOURCE_MANAGE)))
                        .with(request -> {
                            request.setRemoteAddr(SELF_IP);
                            return request;
                        }))
                .andExpect(status().isForbidden());

        List<AuditRecordEntity> records = auditRepository.findByOperator("rp-user-3",
                org.springframework.data.domain.Pageable.unpaged()).getContent();
        assertEquals(before + 1, records.size());
        AuditRecordEntity denial = records.get(records.size() - 1);
        assertEquals("ACCESS_DENIED", denial.getEventType());
        Map<String, Object> details = parseDetails(denial.getDetails());
        assertEquals("project", details.get("resourceType"));
        assertEquals(String.valueOf(OTHER_PROJECT), details.get("resourceId"));
        assertEquals(Permissions.DATASOURCE_MANAGE, details.get("permission"));
        assertEquals("rp-user-3", denial.getOperator());
    }

    private static Map<String, Object> parseDetails(String json) {
        try {
            @SuppressWarnings("unchecked")
            Map<String, Object> details = new com.fasterxml.jackson.databind.ObjectMapper().readValue(json, Map.class);
            return details;
        } catch (Exception e) {
            return Map.of("raw", json);
        }
    }

    private long createUserWithProjectAuthority(String username, String password) {
        String hash = "$2a$10$BcryptSaltsAreNotFreeButFixedForTestsXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXX";
        jdbc.update("INSERT INTO users (username, password_hash, display_name, enabled, locked, created_at, updated_at) "
                        + "VALUES (?, ?, ?, true, false, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)",
                username, hash, username);
        return jdbc.queryForObject("SELECT id FROM users WHERE username = ?", Long.class, username);
    }
}
