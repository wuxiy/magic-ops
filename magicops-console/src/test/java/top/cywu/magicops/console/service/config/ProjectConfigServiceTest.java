package top.cywu.magicops.console.service.config;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import top.cywu.magicops.console.dto.EnvironmentRequest;
import top.cywu.magicops.console.dto.ProjectRequest;
import top.cywu.magicops.console.entity.config.EnvironmentEntity;
import top.cywu.magicops.console.entity.config.ProjectEntity;
import top.cywu.magicops.console.repository.config.EnvironmentRepository;
import top.cywu.magicops.console.repository.config.ProjectRepository;
import top.cywu.magicops.console.service.config.ProjectConfigService.ConflictException;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 切片 43（D2）：项目与环境配置的校验规则。仓库换成内存桩，只测规则本身。 */
class ProjectConfigServiceTest {

    private final MapRepositories store = new MapRepositories();
    private final ProjectConfigService service = new ProjectConfigService(store.projects, store.environments);

    /** 内存仓库桩：按主键存放，模拟唯一约束查询。 */
    private static final class MapRepositories {
        final ProjectRepository projects = mock(ProjectRepository.class);
        final EnvironmentRepository environments = mock(EnvironmentRepository.class);
        final Map<Long, ProjectEntity> projectRows = new HashMap<>();
        final Map<Long, EnvironmentEntity> environmentRows = new HashMap<>();
        final AtomicLong projectIds = new AtomicLong(100);
        final AtomicLong environmentIds = new AtomicLong(500);

        void stub() {
            when(projects.save(any())).thenAnswer(inv -> {
                ProjectEntity entity = inv.getArgument(0);
                if (entity.getId() == null) {
                    entity.setId(projectIds.getAndIncrement());
                }
                projectRows.put(entity.getId(), entity);
                return entity;
            });
            when(projects.findById(any()))
                    .thenAnswer(inv -> Optional.ofNullable(projectRows.get(inv.getArgument(0))));
            when(projects.existsByCode(any()))
                    .thenAnswer(inv -> projectRows.values().stream()
                            .anyMatch(p -> p.getCode().equals(inv.getArgument(0))));

            when(environments.save(any())).thenAnswer(inv -> {
                EnvironmentEntity entity = inv.getArgument(0);
                if (entity.getId() == null) {
                    entity.setId(environmentIds.getAndIncrement());
                }
                environmentRows.put(entity.getId(), entity);
                return entity;
            });
            when(environments.findById(any()))
                    .thenAnswer(inv -> Optional.ofNullable(environmentRows.get(inv.getArgument(0))));
            when(environments.existsByProjectIdAndName(any(),
                    any())).thenAnswer(inv -> environmentRows.values().stream()
                            .anyMatch(e -> e.getProjectId().equals(inv.getArgument(0))
                                    && e.getName().equals(inv.getArgument(1))));
        }
    }

    @BeforeEach
    void setUp() {
        store.stub();
    }

    private static ProjectRequest project(String code, String name) {
        return new ProjectRequest(code, name, null, null, null);
    }

    private static EnvironmentRequest environment(String name, String type, String runtimeUrl) {
        return new EnvironmentRequest(name, null, type, runtimeUrl, null);
    }

    // ---- 项目 ----

    @Test
    void createProject_storesTrimmedFields_andIsEnabledByDefault() {
        ProjectEntity created = service.createProject(
                new ProjectRequest("hospital-a", "  某医院集成  ", "描述", "zhang", null));

        assertEquals("hospital-a", created.getCode());
        assertEquals("某医院集成", created.getName(), "名称去首尾空白");
        assertEquals("zhang", created.getOwner());
        assertTrue(created.isEnabled());
        assertNotNull(created.getCreatedAt());
    }

    @Test
    void createProject_rejectsBadCodesAndNames() {
        assertThrows(IllegalArgumentException.class, () -> service.createProject(project(null, "名称")), "编码必填");
        assertThrows(IllegalArgumentException.class, () -> service.createProject(project("A", "名称")), "至少两个字符");
        assertThrows(IllegalArgumentException.class, () -> service.createProject(project("Hospital", "名称")), "不允许大写");
        assertThrows(IllegalArgumentException.class, () -> service.createProject(project("hospital_a", "名称")), "不允许下划线");
        assertThrows(IllegalArgumentException.class, () -> service.createProject(project("1hospital", "名称")), "数字开头");
        assertThrows(IllegalArgumentException.class, () -> service.createProject(project("hospital-a", "  ")), "名称必填");
        assertThrows(IllegalArgumentException.class,
                () -> service.createProject(project("hospital-a", "x".repeat(101))), "名称超长");
        assertThrows(IllegalArgumentException.class,
                () -> service.createProject(new ProjectRequest("hospital-a", "名称", "d".repeat(501), null, null)),
                "描述超长");
        assertTrue(store.projectRows.isEmpty(), "校验失败时不落库");
    }

    @Test
    void createProject_duplicateCode_isConflict() {
        service.createProject(project("hospital-a", "名称"));

        assertThrows(ConflictException.class, () -> service.createProject(project("hospital-a", "另一个")));
        assertEquals(1, store.projectRows.size());
    }

    @Test
    void createProject_canBeCreatedDisabled() {
        ProjectEntity created = service.createProject(new ProjectRequest("hospital-a", "名称", null, null, false));

        assertFalse(created.isEnabled());
    }

    @Test
    void updateProject_changesMutableFieldsButNeverTheCode() {
        ProjectEntity created = service.createProject(project("hospital-a", "旧名称"));

        ProjectEntity updated = service.updateProject(created.getId(),
                new ProjectRequest("hospital-a", "新名称", "新描述", "li", false));

        assertEquals("hospital-a", updated.getCode(), "传入相同的编码是允许的");
        assertEquals("新名称", updated.getName());
        assertEquals("新描述", updated.getDescription());
        assertEquals("li", updated.getOwner());
        assertFalse(updated.isEnabled());
        assertThrows(IllegalArgumentException.class,
                () -> service.updateProject(created.getId(), project("hospital-b", "新名称")),
                "编码不可修改");
        assertEquals("hospital-a", store.projectRows.get(created.getId()).getCode());
    }

    @Test
    void updateProject_nullFieldsLeaveTheProjectUntouched() {
        ProjectEntity created = service.createProject(new ProjectRequest("hospital-a", "名称", "描述", "zhang", true));

        ProjectEntity updated = service.updateProject(created.getId(), new ProjectRequest(null, null, null, null, null));

        assertEquals("名称", updated.getName());
        assertEquals("描述", updated.getDescription());
        assertEquals("zhang", updated.getOwner());
        assertTrue(updated.isEnabled());
    }

    @Test
    void updateProject_unknownProject_returnsNull() {
        assertNull(service.updateProject(999L, project("hospital-a", "名称")));
    }

    // ---- 环境 ----

    @Test
    void createEnvironment_storesNormalizedFields() {
        Long projectId = service.createProject(project("hospital-a", "名称")).getId();

        EnvironmentEntity created = service.createEnvironment(projectId,
                new EnvironmentRequest("production", "生产环境", "Production", "https://runtime-a:8443/", null));

        assertEquals(projectId, created.getProjectId());
        assertEquals("production", created.getName());
        assertEquals("生产环境", created.getDisplayName());
        assertEquals("production", created.getEnvironmentType(), "环境类型归一为小写");
        assertEquals("https://runtime-a:8443", created.getRuntimeUrl(), "结尾斜杠去掉");
        assertTrue(created.isEnabled());
        assertNotNull(created.getCreatedAt());
    }

    @Test
    void createEnvironment_unknownProject_returnsNull() {
        assertNull(service.createEnvironment(999L, environment("production", "production", null)));
        assertTrue(store.environmentRows.isEmpty());
    }

    @Test
    void createEnvironment_rejectsBadNameTypeAndRuntimeUrl() {
        Long projectId = service.createProject(project("hospital-a", "名称")).getId();

        assertThrows(IllegalArgumentException.class,
                () -> service.createEnvironment(projectId, environment("Prod", "production", null)), "大写名称");
        assertThrows(IllegalArgumentException.class,
                () -> service.createEnvironment(projectId, environment(null, "production", null)), "名称必填");
        assertThrows(IllegalArgumentException.class,
                () -> service.createEnvironment(projectId, environment("prod", "test", null)), "类型不在枚举内");
        assertThrows(IllegalArgumentException.class,
                () -> service.createEnvironment(projectId, environment("prod", null, null)), "类型必填");
        for (String url : new String[]{"ftp://runtime-a", "http://user:pass@runtime-a", "http://runtime-a/api",
                "http://runtime-a?x=1", "http://runtime-a#frag", "runtime-a", "http://", "http://a b"}) {
            assertThrows(IllegalArgumentException.class,
                    () -> service.createEnvironment(projectId, environment("prod", "production", url)),
                    "应拒绝的 Runtime 地址: " + url);
        }
        assertTrue(store.environmentRows.isEmpty(), "校验失败时不落库");
    }

    @Test
    void createEnvironment_runtimeUrlIsOptional() {
        Long projectId = service.createProject(project("hospital-a", "名称")).getId();

        assertNull(service.createEnvironment(projectId, environment("development", "development", "  ")).getRuntimeUrl());
    }

    @Test
    void createEnvironment_sameNameAllowedAcrossProjects_notWithinOne() {
        Long first = service.createProject(project("hospital-a", "名称")).getId();
        Long second = service.createProject(project("hospital-b", "名称")).getId();
        service.createEnvironment(first, environment("production", "production", null));
        service.createEnvironment(second, environment("production", "production", null));

        assertThrows(ConflictException.class,
                () -> service.createEnvironment(first, environment("production", "production", null)));
    }

    @Test
    void updateEnvironment_changesMutableFieldsButNeverTheNameOrProject() {
        Long projectId = service.createProject(project("hospital-a", "名称")).getId();
        EnvironmentEntity created = service.createEnvironment(projectId, environment("staging", "staging", null));

        EnvironmentEntity updated = service.updateEnvironment(projectId, created.getId(),
                new EnvironmentRequest("staging", "预发", "production", "http://runtime-b:8081", false));

        assertEquals("staging", updated.getName());
        assertEquals(projectId, updated.getProjectId());
        assertEquals("预发", updated.getDisplayName());
        assertEquals("production", updated.getEnvironmentType());
        assertEquals("http://runtime-b:8081", updated.getRuntimeUrl());
        assertFalse(updated.isEnabled());
        assertThrows(IllegalArgumentException.class, () -> service.updateEnvironment(projectId, created.getId(),
                environment("prod", "production", null)), "名称不可修改");
    }

    @Test
    void updateEnvironment_environmentOfAnotherProject_returnsNull() {
        Long first = service.createProject(project("hospital-a", "名称")).getId();
        Long second = service.createProject(project("hospital-b", "名称")).getId();
        EnvironmentEntity created = service.createEnvironment(first, environment("staging", "staging", null));

        assertNull(service.updateEnvironment(second, created.getId(), environment("staging", "staging", null)),
                "不能用别的项目的 ID 改到这个环境");
        assertNull(service.updateEnvironment(999L, created.getId(), environment("staging", "staging", null)));
    }

    @Test
    void runtimeUrl_acceptsPlainHostsAndLocalhost() {
        assertEquals("http://localhost:8081", ProjectConfigService.normalizeRuntimeUrl("http://localhost:8081"));
        assertEquals("http://10.0.0.8:8081", ProjectConfigService.normalizeRuntimeUrl("http://10.0.0.8:8081"));
        assertEquals("HTTP://runtime-a:8081", ProjectConfigService.normalizeRuntimeUrl("HTTP://runtime-a:8081/"),
                "地址原样保留大小写，只做校验和去尾斜杠");
        assertNull(ProjectConfigService.normalizeRuntimeUrl(null));
    }
}
