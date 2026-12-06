package top.cywu.magicops.console.service.config;

import org.springframework.stereotype.Service;
import top.cywu.magicops.console.dto.EnvironmentRequest;
import top.cywu.magicops.console.dto.ProjectRequest;
import top.cywu.magicops.console.entity.config.EnvironmentEntity;
import top.cywu.magicops.console.entity.config.ProjectEntity;
import top.cywu.magicops.console.repository.config.EnvironmentRepository;
import top.cywu.magicops.console.repository.config.ProjectRepository;

import java.net.URI;
import java.net.URISyntaxException;
import java.time.Instant;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 项目与环境配置（切片 43，D2）。项目管理员“项目配置、环境配置”职责对应的写入口，
 * 权限校验在 Controller 上（{@code project:manage}）。
 *
 * <p>规则：
 * <ul>
 *   <li>项目编码、环境名称创建后不可修改：发布包 manifest、数据源和 HTTP 目标都按编码或 ID 引用；</li>
 *   <li>编码和名称只接受小写字母、数字和连字符，避免大小写或空白造成的同名歧义；</li>
 *   <li>环境类型固定为 development、staging、production；</li>
 *   <li>Runtime 地址只接受不含凭据、路径、查询串的 http/https 主机根地址；</li>
 *   <li>不提供删除：项目和环境下挂着数据源、HTTP 目标与发布历史，用停用代替。</li>
 * </ul>
 *
 * <p>参数不合法抛 {@link IllegalArgumentException}，与现有数据冲突抛 {@link ConflictException}，
 * 目标不存在时返回 {@code null}，由 Controller 映射为 400、409、404。
 */
@Service
public class ProjectConfigService {

    static final Pattern CODE_PATTERN = Pattern.compile("[a-z][a-z0-9-]{1,49}");
    static final Pattern ENVIRONMENT_NAME_PATTERN = Pattern.compile("[a-z][a-z0-9-]{0,49}");
    static final Set<String> ENVIRONMENT_TYPES = Set.of("development", "staging", "production");

    private static final int NAME_MAX = 100;
    private static final int DISPLAY_NAME_MAX = 100;
    private static final int OWNER_MAX = 50;
    private static final int DESCRIPTION_MAX = 500;
    private static final int RUNTIME_URL_MAX = 500;

    /** 请求本身合法，但与现有数据冲突。 */
    public static class ConflictException extends RuntimeException {
        public ConflictException(String message) {
            super(message);
        }
    }

    private final ProjectRepository projectRepository;
    private final EnvironmentRepository environmentRepository;

    public ProjectConfigService(ProjectRepository projectRepository, EnvironmentRepository environmentRepository) {
        this.projectRepository = projectRepository;
        this.environmentRepository = environmentRepository;
    }

    // ---- 项目 ----

    public ProjectEntity createProject(ProjectRequest request) {
        String code = requirePattern(CODE_PATTERN, request.code(), "项目编码");
        String name = requireText(request.name(), "项目名称", NAME_MAX);
        if (projectRepository.existsByCode(code)) {
            throw new ConflictException("项目编码已存在: " + code);
        }
        ProjectEntity project = new ProjectEntity(code, name, optional(request.owner(), "负责人", OWNER_MAX));
        project.setDescription(optional(request.description(), "项目描述", DESCRIPTION_MAX));
        project.setEnabled(request.enabled() == null || request.enabled());
        return projectRepository.save(project);
    }

    /** 返回 {@code null} 表示项目不存在。 */
    public ProjectEntity updateProject(Long projectId, ProjectRequest request) {
        ProjectEntity project = projectRepository.findById(projectId).orElse(null);
        if (project == null) {
            return null;
        }
        if (request.code() != null && !request.code().isBlank() && !project.getCode().equals(request.code())) {
            throw new IllegalArgumentException("项目编码创建后不可修改");
        }
        if (request.name() != null) {
            project.setName(requireText(request.name(), "项目名称", NAME_MAX));
        }
        if (request.description() != null) {
            project.setDescription(optional(request.description(), "项目描述", DESCRIPTION_MAX));
        }
        if (request.owner() != null) {
            project.setOwner(optional(request.owner(), "负责人", OWNER_MAX));
        }
        if (request.enabled() != null) {
            project.setEnabled(request.enabled());
        }
        project.setUpdatedAt(Instant.now());
        return projectRepository.save(project);
    }

    // ---- 环境 ----

    /** 返回 {@code null} 表示项目不存在。 */
    public EnvironmentEntity createEnvironment(Long projectId, EnvironmentRequest request) {
        if (projectRepository.findById(projectId).isEmpty()) {
            return null;
        }
        String name = requirePattern(ENVIRONMENT_NAME_PATTERN, request.name(), "环境名称");
        String type = requireEnvironmentType(request.environmentType());
        String runtimeUrl = normalizeRuntimeUrl(request.runtimeUrl());
        if (environmentRepository.existsByProjectIdAndName(projectId, name)) {
            throw new ConflictException("项目下环境名已存在: " + name);
        }
        Instant now = Instant.now();
        EnvironmentEntity environment = new EnvironmentEntity();
        environment.setProjectId(projectId);
        environment.setName(name);
        environment.setDisplayName(optional(request.displayName(), "环境显示名", DISPLAY_NAME_MAX));
        environment.setEnvironmentType(type);
        environment.setRuntimeUrl(runtimeUrl);
        environment.setEnabled(request.enabled() == null || request.enabled());
        environment.setCreatedAt(now);
        environment.setUpdatedAt(now);
        return environmentRepository.save(environment);
    }

    /** 返回 {@code null} 表示项目不存在，或环境不属于该项目。 */
    public EnvironmentEntity updateEnvironment(Long projectId, Long environmentId, EnvironmentRequest request) {
        if (projectRepository.findById(projectId).isEmpty()) {
            return null;
        }
        EnvironmentEntity environment = environmentRepository.findById(environmentId)
                .filter(e -> projectId.equals(e.getProjectId()))
                .orElse(null);
        if (environment == null) {
            return null;
        }
        if (request.name() != null && !request.name().isBlank() && !environment.getName().equals(request.name())) {
            throw new IllegalArgumentException("环境名称创建后不可修改");
        }
        if (request.displayName() != null) {
            environment.setDisplayName(optional(request.displayName(), "环境显示名", DISPLAY_NAME_MAX));
        }
        if (request.environmentType() != null) {
            environment.setEnvironmentType(requireEnvironmentType(request.environmentType()));
        }
        if (request.runtimeUrl() != null) {
            environment.setRuntimeUrl(normalizeRuntimeUrl(request.runtimeUrl()));
        }
        if (request.enabled() != null) {
            environment.setEnabled(request.enabled());
        }
        environment.setUpdatedAt(Instant.now());
        return environmentRepository.save(environment);
    }

    // ---- 校验 ----

    private static String requirePattern(Pattern pattern, String value, String field) {
        String text = requireText(value, field, 50);
        if (!pattern.matcher(text).matches()) {
            throw new IllegalArgumentException(field + " 只能是小写字母开头的字母、数字和连字符: " + text);
        }
        return text;
    }

    private static String requireEnvironmentType(String value) {
        String type = requireText(value, "环境类型", 20).toLowerCase(Locale.ROOT);
        if (!ENVIRONMENT_TYPES.contains(type)) {
            throw new IllegalArgumentException("环境类型只能是 development、staging、production: " + value);
        }
        return type;
    }

    /** Runtime 主机根地址：http/https、有主机名、不含凭据、路径、查询串和片段；结尾的斜杠去掉。 */
    static String normalizeRuntimeUrl(String value) {
        String raw = optional(value, "Runtime 地址", RUNTIME_URL_MAX);
        if (raw == null) {
            return null;
        }
        URI uri;
        try {
            uri = new URI(raw);
        } catch (URISyntaxException e) {
            throw new IllegalArgumentException("Runtime 地址不是合法 URL: " + raw);
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if (!"http".equals(scheme) && !"https".equals(scheme)) {
            throw new IllegalArgumentException("Runtime 地址只支持 http 和 https: " + raw);
        }
        if (uri.getHost() == null || uri.getHost().isBlank()) {
            throw new IllegalArgumentException("Runtime 地址缺少主机名: " + raw);
        }
        if (uri.getUserInfo() != null) {
            throw new IllegalArgumentException("Runtime 地址不得包含用户名或密码");
        }
        if (uri.getRawQuery() != null || uri.getRawFragment() != null) {
            throw new IllegalArgumentException("Runtime 地址不得包含查询串或片段: " + raw);
        }
        // 不带路径的地址 getRawPath() 返回空串，带根斜杠返回 "/"
        if (!uri.getRawPath().isEmpty() && !uri.getRawPath().equals("/")) {
            throw new IllegalArgumentException("Runtime 地址只能是主机根地址，不含路径: " + raw);
        }
        return raw.endsWith("/") ? raw.substring(0, raw.length() - 1) : raw;
    }

    private static String requireText(String value, String field, int max) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " 不能为空");
        }
        String text = value.trim();
        if (text.length() > max) {
            throw new IllegalArgumentException(field + " 不能超过 " + max + " 个字符");
        }
        return text;
    }

    /** 可选字段：空白视为未填，返回 {@code null}。 */
    private static String optional(String value, String field, int max) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return requireText(value, field, max);
    }
}
