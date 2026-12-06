package top.cywu.magicops.console.api.config;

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
import top.cywu.magicops.core.model.Permissions;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * 切片 43（D2）：项目与环境管理 API 的集成测试（真实 H2 落库、方法级权限、HTTP 状态语义）。
 *
 * <p>覆盖关闭标准：
 * <ul>
 *   <li>持有 {@code project:manage} 的角色能创建、查询、修改项目和环境</li>
 *   <li>编码或环境名重复返回 409，参数不合法返回 400，目标不存在返回 404</li>
 *   <li>项目编码和环境名称创建后不可修改</li>
 *   <li>没有 {@code project:manage} 的角色在所有入口上都是 403</li>
 * </ul>
 */
@SpringBootTest
@AutoConfigureMockMvc
class ProjectApiIntegrationTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String SELF_IP = "10.63.0.1";

    @Autowired
    private MockMvc mockMvc;

    private static String uniqueCode() {
        return "it-proj-" + Long.toString(System.nanoTime(), 36);
    }

    private static RequestPostProcessor admin() {
        return request -> {
            request.setRemoteAddr(SELF_IP);
            return httpBasic("admin", "magicops-admin").postProcessRequest(request);
        };
    }

    private static RequestPostProcessor as(String username, String password) {
        return request -> {
            request.setRemoteAddr(SELF_IP);
            return httpBasic(username, password).postProcessRequest(request);
        };
    }

    private static RequestPostProcessor withAuthority(String... authorities) {
        return request -> {
            request.setRemoteAddr(SELF_IP);
            return user("pm-1").authorities(java.util.Arrays.stream(authorities)
                    .map(SimpleGrantedAuthority::new).toList().toArray(new SimpleGrantedAuthority[0]))
                    .postProcessRequest(request);
        };
    }

    private JsonNode perform(RequestBuilder request, int expectedStatus) throws Exception {
        MvcResult result = mockMvc.perform(request).andReturn();
        String body = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertEquals(expectedStatus, result.getResponse().getStatus(), "响应体: " + body);
        return body.isBlank() ? JSON.createObjectNode() : JSON.readTree(body);
    }

    private JsonNode createProject(RequestPostProcessor auth, String code, String name, int expectedStatus)
            throws Exception {
        return perform(post("/api/projects").with(auth).contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\":\"" + code + "\",\"name\":\"" + name + "\"}"), expectedStatus);
    }

    private JsonNode createEnvironment(RequestPostProcessor auth, long projectId, String name, int expectedStatus)
            throws Exception {
        return perform(post("/api/projects/" + projectId + "/environments").with(auth)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"" + name + "\",\"environmentType\":\"production\","
                        + "\"runtimeUrl\":\"http://runtime-a:8081\"}"), expectedStatus);
    }

    @Test
    void admin_createsListsAndUpdatesProjects_conflictsAre409_badInputIs400() throws Exception {
        String code = uniqueCode();
        JsonNode created = createProject(admin(), code, "集成测试项目", 201);
        long projectId = created.get("id").asLong();
        assertEquals(code, created.get("code").asText());
        assertTrue(created.get("enabled").asBoolean());

        JsonNode duplicate = createProject(admin(), code, "重名项目", 409);
        assertEquals("Conflict", duplicate.get("error").asText());

        JsonNode bad = createProject(admin(), "Bad Code", "非法编码", 400);
        assertEquals("Bad Request", bad.get("error").asText());

        JsonNode list = perform(get("/api/projects").with(admin()), 200);
        boolean listed = false;
        for (JsonNode project : list) {
            listed |= code.equals(project.get("code").asText());
        }
        assertTrue(listed, "项目列表包含新建项目");
        assertEquals(code, perform(get("/api/projects/" + projectId).with(admin()), 200).get("code").asText());
        perform(get("/api/projects/99999999").with(admin()), 404);

        JsonNode updated = perform(put("/api/projects/" + projectId).with(admin())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\":\"" + code + "\",\"name\":\"改名后的项目\",\"enabled\":false}"), 200);
        assertEquals("改名后的项目", updated.get("name").asText());
        assertFalse(updated.get("enabled").asBoolean(), "停用代替删除");

        JsonNode renameCode = perform(put("/api/projects/" + projectId).with(admin())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\":\"" + uniqueCode() + "\",\"name\":\"x\"}"), 400);
        assertTrue(renameCode.get("message").asText().contains("项目编码创建后不可修改"));
    }

    @Test
    void admin_managesEnvironmentsWithinAProject() throws Exception {
        long projectId = createProject(admin(), uniqueCode(), "环境测试项目", 201).get("id").asLong();
        long otherProjectId = createProject(admin(), uniqueCode(), "另一个项目", 201).get("id").asLong();

        JsonNode created = createEnvironment(admin(), projectId, "production", 201);
        long environmentId = created.get("id").asLong();
        assertEquals("production", created.get("environmentType").asText());
        assertEquals("http://runtime-a:8081", created.get("runtimeUrl").asText());

        assertEquals("Conflict", createEnvironment(admin(), projectId, "production", 409).get("error").asText());
        createEnvironment(admin(), otherProjectId, "production", 201); // 不同项目可以有同名环境
        perform(post("/api/projects/" + projectId + "/environments").with(admin())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Prod\",\"environmentType\":\"production\"}"), 400);
        perform(post("/api/projects/" + projectId + "/environments").with(admin())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"staging\",\"environmentType\":\"test\"}"), 400);
        perform(post("/api/projects/" + projectId + "/environments").with(admin())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"staging\",\"environmentType\":\"staging\","
                        + "\"runtimeUrl\":\"http://user:pass@runtime-a\"}"), 400);
        createEnvironment(admin(), 99999999L, "production", 404);

        JsonNode environments = perform(get("/api/projects/" + projectId + "/environments").with(admin()), 200);
        assertEquals(1, environments.size());
        perform(get("/api/projects/99999999/environments").with(admin()), 404);

        JsonNode updated = perform(put("/api/projects/" + projectId + "/environments/" + environmentId)
                .with(admin()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"production\",\"displayName\":\"生产\",\"runtimeUrl\":\"https://runtime-b:8443\","
                        + "\"enabled\":false}"), 200);
        assertEquals("生产", updated.get("displayName").asText());
        assertEquals("https://runtime-b:8443", updated.get("runtimeUrl").asText());
        assertEquals("production", updated.get("environmentType").asText(), "未传的字段保持原值");
        assertFalse(updated.get("enabled").asBoolean());

        perform(put("/api/projects/" + projectId + "/environments/" + environmentId).with(admin())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"prod\",\"environmentType\":\"staging\"}"), 400);
        perform(put("/api/projects/" + otherProjectId + "/environments/" + environmentId).with(admin())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"production\"}"), 404);
    }

    @Test
    void rolesWithoutProjectManage_areForbiddenOnEveryEntryPoint() throws Exception {
        for (RequestPostProcessor auth : new RequestPostProcessor[]{
                as("developer", "dev123"), as("approver", "appr123")}) {
            perform(get("/api/projects").with(auth), 403);
            perform(get("/api/projects/1").with(auth), 403);
            perform(get("/api/projects/1/environments").with(auth), 403);
            perform(post("/api/projects").with(auth).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"code\":\"x1\",\"name\":\"x\"}"), 403);
            perform(put("/api/projects/1").with(auth).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"name\":\"x\"}"), 403);
            perform(post("/api/projects/1/environments").with(auth).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"name\":\"prod\",\"environmentType\":\"production\"}"), 403);
            perform(put("/api/projects/1/environments/1").with(auth).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"name\":\"prod\"}"), 403);
        }
    }

    @Test
    void projectManageAlone_isSufficient_likeProjectAdmin() throws Exception {
        RequestPostProcessor projectAdmin = withAuthority(Permissions.PROJECT_MANAGE, Permissions.ROLE_PROJECT_ADMIN);

        long projectId = createProject(projectAdmin, uniqueCode(), "项目管理员建的项目", 201).get("id").asLong();
        createEnvironment(projectAdmin, projectId, "staging", 201);
        assertTrue(perform(get("/api/projects").with(projectAdmin), 200).isArray());
    }
}
