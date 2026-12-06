package top.cywu.magicops.console.api.config;

import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import top.cywu.magicops.console.dto.EnvironmentRequest;
import top.cywu.magicops.console.dto.ProjectRequest;
import top.cywu.magicops.console.entity.config.EnvironmentEntity;
import top.cywu.magicops.console.entity.config.ProjectEntity;
import top.cywu.magicops.console.repository.config.EnvironmentRepository;
import top.cywu.magicops.console.repository.config.ProjectRepository;
import top.cywu.magicops.console.service.config.ProjectConfigService;
import top.cywu.magicops.core.model.Permissions;

import java.util.List;
import java.util.Map;

/**
 * 项目与环境管理 REST API（切片 43，D2）。
 *
 * <p>整个接口都要求 {@code project:manage}（平台管理员、项目管理员）。环境地址属于内网拓扑信息，
 * 所以读取与写入用同一个权限，不向其他角色开放。校验与冲突的语义见 {@link ProjectConfigService}：
 * 参数不合法返回 400，编码或环境名重复返回 409，目标不存在返回 404。
 */
@RestController
@RequestMapping("/api/projects")
@PreAuthorize("hasAuthority('" + Permissions.PROJECT_MANAGE + "')")
public class ProjectController {

    private final ProjectRepository projectRepository;
    private final EnvironmentRepository environmentRepository;
    private final ProjectConfigService configService;

    public ProjectController(ProjectRepository projectRepository,
                             EnvironmentRepository environmentRepository,
                             ProjectConfigService configService) {
        this.projectRepository = projectRepository;
        this.environmentRepository = environmentRepository;
        this.configService = configService;
    }

    // ---- 项目 ----

    @GetMapping
    public ResponseEntity<List<ProjectEntity>> listProjects() {
        return ResponseEntity.ok(projectRepository.findAll(Sort.by("code")));
    }

    @GetMapping("/{id}")
    public ResponseEntity<ProjectEntity> getProject(@PathVariable Long id) {
        return ResponseEntity.of(projectRepository.findById(id));
    }

    @PostMapping
    public ResponseEntity<ProjectEntity> createProject(@RequestBody ProjectRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(configService.createProject(request));
    }

    @PutMapping("/{id}")
    public ResponseEntity<ProjectEntity> updateProject(@PathVariable Long id, @RequestBody ProjectRequest request) {
        ProjectEntity updated = configService.updateProject(id, request);
        return updated == null ? ResponseEntity.notFound().build() : ResponseEntity.ok(updated);
    }

    // ---- 环境 ----

    @GetMapping("/{projectId}/environments")
    public ResponseEntity<List<EnvironmentEntity>> listEnvironments(@PathVariable Long projectId) {
        if (projectRepository.findById(projectId).isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(environmentRepository.findByProjectId(projectId));
    }

    @PostMapping("/{projectId}/environments")
    public ResponseEntity<EnvironmentEntity> createEnvironment(@PathVariable Long projectId,
                                                               @RequestBody EnvironmentRequest request) {
        EnvironmentEntity created = configService.createEnvironment(projectId, request);
        return created == null ? ResponseEntity.notFound().build()
                : ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @PutMapping("/{projectId}/environments/{environmentId}")
    public ResponseEntity<EnvironmentEntity> updateEnvironment(@PathVariable Long projectId,
                                                               @PathVariable Long environmentId,
                                                               @RequestBody EnvironmentRequest request) {
        EnvironmentEntity updated = configService.updateEnvironment(projectId, environmentId, request);
        return updated == null ? ResponseEntity.notFound().build() : ResponseEntity.ok(updated);
    }

    // ---- 本控制器的错误语义 ----

    /** 参数不合法是 400，而不是全局处理器的 404。 */
    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, Object>> badRequest(IllegalArgumentException ex) {
        return ResponseEntity.badRequest().body(Map.of("error", "Bad Request", "message", ex.getMessage()));
    }

    @ExceptionHandler(ProjectConfigService.ConflictException.class)
    public ResponseEntity<Map<String, Object>> conflict(ProjectConfigService.ConflictException ex) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(Map.of("error", "Conflict", "message", ex.getMessage()));
    }
}
