package top.cywu.magicops.runtime.packageMgmt;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import top.cywu.magicops.audit.model.AuditEventType;
import top.cywu.magicops.audit.model.AuditRecord;
import top.cywu.magicops.audit.service.AuditService;
import top.cywu.magicops.sign.SigningService;
import top.cywu.magicops.sign.key.KeyProvider;
import top.cywu.magicops.sign.model.PackageManifest;
import top.cywu.magicops.sign.model.PublishPackage;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 发布包验证与激活服务。
 *
 * <p>Runtime 加载流程：
 * <pre>
 * receive -> verify environment -> verify keyId -> verify signature -> verify hashes -> persist -> activate -> audit
 * </pre>
 *
 * <p>切片 46 起，加载时按 manifest 校验 Runtime 版本兼容性、脚本状态与风险等级、资源权限元数据；
 * 已激活的包不会因新增校验静默失效——重载验签失败走既有的 {@code PACKAGE_REJECTED} 关键审计。

 * <p>切片 33 起，激活包落库（{@link ActivePackageRepository}），重启后由 {@link #reloadActivePackage()}
 * 重新验签并加载，消除内存态重启即丢的风险。仓储为可选依赖：不可用时回退到纯内存缓存（单元测试场景）。
 *
 * <p>Runtime 拒绝规则（`docs/architecture/release-and-runtime.md`）：
 * <ul>
 *   <li>未签名发布包</li>
 *   <li>使用未知 key ID 签名的发布包</li>
 *   <li>属于其他环境的发布包</li>
 *   <li>Runtime 版本不兼容的发布包（切片 46，A4）</li>
 *   <li>content、metadata 或 policy hash 不匹配的发布包</li>
 *   <li>脚本状态或风险等级不在允许发布范围内的发布包（切片 46，A5）</li>
 *   <li>缺少资源权限元数据的发布包（切片 46，A6）</li>
 * </ul>
 */
@Service
public class PackageVerificationService {

    private static final Logger log = LoggerFactory.getLogger(PackageVerificationService.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();
    /** 允许发布的风险等级（`RiskLevel` 枚举）。 */
    private static final Set<String> RISK_LEVELS = Set.of("LOW", "MEDIUM", "HIGH", "CRITICAL");
    /** 签名 metadata 里必须带齐的资源权限声明（A6）。 */
    private static final List<String> RESOURCE_PERMISSION_KEYS =
            List.of("datasourcePermissions", "httpTargetPermissions", "keyRefPermissions");

    private final SigningService signingService;
    private final KeyProvider keyProvider;
    private final AuditService auditService;

    /** 本 Runtime 的兼容版本（major），默认 0。MAGICOPS_RUNTIME_VERSION 取 major 段。 */
    private final int runtimeMajorVersion;

    /** 当前激活的发布包（内存缓存，真正的激活事实源是 active_packages 表）。 */
    private final AtomicReference<PublishPackage> activePackage = new AtomicReference<>();

    /** 可选：激活包持久化仓储。单元测试无 Spring 时不注入，走内存缓存。 */
    @Autowired(required = false)
    private ActivePackageRepository packageRepository;

    @org.springframework.beans.factory.annotation.Autowired
    public PackageVerificationService(SigningService signingService,
                                      KeyProvider keyProvider,
                                      AuditService auditService) {
        this(signingService, keyProvider, auditService, resolveRuntimeMajorVersion());
    }

    /**
     * @param runtimeMajorVersion 本 Runtime 的兼容大版本；manifest 的 {@code runtimeVersion} major 与之不同即拒绝
     */
    public PackageVerificationService(SigningService signingService,
                                      KeyProvider keyProvider,
                                      AuditService auditService, int runtimeMajorVersion) {
        this.signingService = signingService;
        this.keyProvider = keyProvider;
        this.auditService = auditService;
        this.runtimeMajorVersion = runtimeMajorVersion;
    }

    /** 环境变量 {@code MAGICOPS_RUNTIME_VERSION}（如 0.1.0）的 major 段；缺失或格式不对时为 0。 */
    static int resolveRuntimeMajorVersion() {
        String version = System.getenv("MAGICOPS_RUNTIME_VERSION");
        if (version == null || version.isBlank()) {
            return 0;
        }
        try {
            return Integer.parseInt(version.strip().split("\\.")[0]);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /**
     * 启动时从数据库重载激活包并重新验签。
     *
     * <p>重载失败（payload 损坏、验签不通过、环境不匹配）时将该行置为 INACTIVE 并落审计，
     * 不激活，保证重启后不会加载被篡改的发布包。
     */
    @PostConstruct
    public void reloadActivePackage() {
        if (packageRepository == null) {
            return;
        }
        activePackage.set(null);
        var row = packageRepository.findFirstByStatusOrderByActivatedAtDesc(ActivePackageEntity.STATUS_ACTIVE);
        if (row.isEmpty()) {
            log.info("package_reload none active on startup");
            return;
        }
        ActivePackageEntity entity = row.get();
        try {
            @SuppressWarnings("unchecked")
            Map<String, Object> payload = MAPPER.readValue(entity.getPayload(), Map.class);
            PublishPackage pkg = PublishPackage.fromMap(payload);
            verify(pkg);
            activePackage.set(pkg);
            log.info("package_reloaded version={} env={}",
                    pkg.manifest().packageVersion(), pkg.manifest().environment());
        } catch (PackageRejectedException e) {
            deactivateAndAudit(entity, "重载验签拒绝: " + e.getMessage());
        } catch (Exception e) {
            deactivateAndAudit(entity, "重载反序列化失败: " + e.getMessage());
        }
    }

    /**
     * 验证并激活发布包。验证失败时抛出 {@link PackageRejectedException}。
     */
    public void verifyAndActivate(PublishPackage pkg) {
        verify(pkg);
        persistActive(pkg);
        activePackage.set(pkg);
        writeLoadAudit(pkg.manifest(), AuditEventType.PACKAGE_LOADED);
        log.info("package_activated version={} env={} scripts={}",
                pkg.manifest().packageVersion(), pkg.manifest().environment(),
                pkg.manifest().scripts().size());
    }

    /**
     * 获取当前激活的发布包。
     */
    public PublishPackage getActivePackage() {
        return activePackage.get();
    }

    /**
     * 下线当前激活的发布包（切片 33-d）。
     *
     * <p>下线是一次受控的停用动作：将 active_packages 表中的 ACTIVE 行置 INACTIVE，
     * 清空内存缓存，并写入关键审计。下线后 {@link #getActivePackage()} 返回 null，
     * 查询/修复/适配端点据此拒绝执行（"没有已激活的发布包"）。
     *
     * <p>回滚不走此路径：回滚是重新推送上一个已签名发布包，经 {@link #verifyAndActivate(PublishPackage)}
     * 验签后激活，表现为一次已签名发布动作。
     *
     * @param operator 操作人（Console 登录用户）
     * @param reason   下线原因
     * @return 被下线的包版本；无激活包时返回 null
     */
    public String deactivate(String operator, String reason) {
        PublishPackage current = activePackage.get();
        String version = current != null ? current.manifest().packageVersion() : null;

        if (packageRepository != null) {
            for (var e : packageRepository.findByStatus(ActivePackageEntity.STATUS_ACTIVE)) {
                e.setStatus(ActivePackageEntity.STATUS_INACTIVE);
                packageRepository.save(e);
            }
        }
        activePackage.set(null);

        auditService.write(AuditRecord.critical(
                AuditEventType.PACKAGE_DEACTIVATED, "PublishPackage",
                version != null ? version : "none", operator,
                Map.of("reason", reason != null ? reason : "未提供",
                        "stage", "deactivate")));
        log.info("package_deactivated version={} operator={} reason={}", version, operator, reason);
        return version;
    }

    /**
     * 回滚：停用当前激活包，重新验签并激活上一个已签名发布包（切片 52，A8）。
     *
     * <p>回滚是一次已签名发布动作，不是从磁盘捡回旧文件：上一个包走与在线推送完全相同的
     * {@link #verifyAndActivate(PublishPackage)}（验签、版本兼容、审批凭据、资源权限元数据）。
     * 没有可回滚的包时返回 {@code null}。
     *
     * @param operator 操作人（Console 登录用户，随推送协议传来）
     * @param reason   回滚原因，写入审计
     * @return 回滚到的包版本；没有激活包或没有上一个包时返回 null
     */
    public String rollback(String operator, String reason) {
        PublishPackage current = activePackage.get();
        if (current == null) {
            log.warn("package_rollback_no_active operator={}", operator);
            return null;
        }
        if (packageRepository == null) {
            log.warn("package_rollback_unavailable reason=no_repository");
            return null;
        }
        // 上一个包：INACTIVE 里激活时间最近的一条。版本号相同的重新发布也是一条独立激活记录，
        // 回滚到它的效果是“按当时的签名材料重新激活”，仍然走完整验签
        var previous = packageRepository.findByStatus(ActivePackageEntity.STATUS_INACTIVE).stream()
                .max(java.util.Comparator.comparing(ActivePackageEntity::getActivatedAt));
        if (previous.isEmpty()) {
            auditService.write(AuditRecord.critical(
                    AuditEventType.PACKAGE_REJECTED, "PublishPackage",
                    current.manifest().packageVersion(), operator,
                    Map.of("reason", "回滚失败：没有可回滚的已签名包", "stage", "rollback")));
            return null;
        }
        String fromVersion = current.manifest().packageVersion();
        String toVersion = previous.get().getPackageVersion();
        try {
            @SuppressWarnings("unchecked")
            Map<String, Object> payload = MAPPER.readValue(previous.get().getPayload(), Map.class);
            PublishPackage pkg = PublishPackage.fromMap(payload);
            verifyAndActivate(pkg);
        } catch (PackageRejectedException e) {
            auditService.write(AuditRecord.critical(
                    AuditEventType.PACKAGE_REJECTED, "PublishPackage",
                    toVersion, operator,
                    Map.of("reason", "回滚验签拒绝: " + e.getMessage(), "stage", "rollback")));
            return null;
        } catch (Exception e) {
            auditService.write(AuditRecord.critical(
                    AuditEventType.PACKAGE_REJECTED, "PublishPackage",
                    toVersion, operator,
                    Map.of("reason", "回滚反序列化失败: " + e.getMessage(), "stage", "rollback")));
            return null;
        }
        auditService.write(AuditRecord.critical(
                AuditEventType.PACKAGE_ROLLBACK, "PublishPackage",
                toVersion, operator,
                Map.of("fromVersion", fromVersion, "toVersion", toVersion,
                        "reason", reason != null ? reason : "未提供", "stage", "rollback")));
        log.info("package_rollback from={} to={} operator={} reason={}", fromVersion, toVersion, operator, reason);
        return toVersion;
    }

    /**
     * 校验签名、keyId、环境与 hash。验证失败抛 {@link PackageRejectedException}。
     */
    private void verify(PublishPackage pkg) {
        PackageManifest manifest = pkg.manifest();

        if (pkg.signature() == null || pkg.signature().length == 0) {
            reject("未签名发布包", manifest);
        }
        if (!keyProvider.isTrustedKeyId(manifest.keyId())) {
            reject("未知 key ID: " + manifest.keyId(), manifest);
        }
        String expectedEnv = resolveExpectedEnvironment();
        if (!expectedEnv.equals(manifest.environment())) {
            reject("环境不匹配: expected=" + expectedEnv + " actual=" + manifest.environment(), manifest);
        }
        if (signingService.verifyPackage(pkg, keyProvider.getPublicKey())) {
            // 切片 46：签名与 hash 通过后，再校验包内容层面的拒绝规则。
            // 放在验签之后：这些规则约束的是“签名者声明了什么”，而不是防篡改
            verifyRuntimeCompatibility(manifest);
            verifyScriptsPublishable(pkg);
            verifyResourcePermissionMetadata(pkg);
        } else {
            reject("签名或 hash 验证失败", manifest);
        }
    }

    /** A4：manifest 的 runtimeVersion 与本 Runtime 的 major 版本不同即拒绝。 */
    private void verifyRuntimeCompatibility(PackageManifest manifest) {
        String declared = manifest.runtimeVersion();
        if (declared == null || declared.isBlank()) {
            reject("发布包缺少 runtimeVersion", manifest);
        }
        int declaredMajor;
        try {
            declaredMajor = Integer.parseInt(declared.strip().split("\\.")[0]);
        } catch (NumberFormatException e) {
            reject("发布包 runtimeVersion 不是合法版本号: " + declared, manifest);
            return;
        }
        if (declaredMajor != runtimeMajorVersion) {
            reject("Runtime 版本不兼容: runtime=" + runtimeMajorVersion + " package=" + declared, manifest);
        }
    }

    /**
     * A5：脚本状态与风险等级在允许发布的范围内。
     *
     * <p>manifest 的脚本条目不带状态（状态是 Console 侧的生命周期字段）；已签名 manifest 里
     * {@code metadata.approvals} 是每个脚本 APPROVED 决定的凭据，随包签名、不可伪造。
     * 这里 fail-closed：每个脚本都要有 APPROVED 凭据。风险等级必须是四个枚举值之一。
     */
    private void verifyScriptsPublishable(PublishPackage pkg) {
        PackageManifest manifest = pkg.manifest();
        for (PackageManifest.ScriptEntry entry : manifest.scripts()) {
            if (!RISK_LEVELS.contains(entry.riskLevel())) {
                reject("脚本 " + entry.scriptId() + " 风险等级不合法: " + entry.riskLevel(), manifest);
            }
        }
        Object approvals = pkg.metadata() == null ? null : pkg.metadata().get("approvals");
        Map<String, Object> approvalsByScript = new java.util.HashMap<>();
        if (approvals instanceof List<?> list) {
            for (Object item : list) {
                if (item instanceof Map<?, ?> proof) {
                    Object scriptId = proof.get("scriptId");
                    if (scriptId != null) {
                        approvalsByScript.put(String.valueOf(scriptId), proof);
                    }
                }
            }
        }
        for (PackageManifest.ScriptEntry entry : manifest.scripts()) {
            Object proof = approvalsByScript.get(entry.scriptId());
            boolean approved = proof instanceof Map<?, ?> map
                    && "APPROVED".equals(String.valueOf(map.get("decision")));
            if (!approved) {
                reject("脚本 " + entry.scriptId() + " 状态不允许发布（缺少 APPROVED 审批凭据）", manifest);
            }
        }
    }

    /** A6：签名 metadata 必须带齐三类资源权限声明；数据源权限缺失即拒绝（fail-closed，与切片 38 一致）。 */
    private void verifyResourcePermissionMetadata(PublishPackage pkg) {
        PackageManifest manifest = pkg.manifest();
        Map<String, Object> metadata = pkg.metadata();
        if (metadata == null) {
            reject("发布包缺少资源权限元数据", manifest);
        }
        for (String key : RESOURCE_PERMISSION_KEYS) {
            if (!(metadata.get(key) instanceof List<?> list) || list.isEmpty()) {
                reject("发布包缺少资源权限元数据: " + key, manifest);
            }
        }
    }

    /**
     * 落库激活包：将既有 ACTIVE 行置 INACTIVE，插入新 ACTIVE 行。
     */
    private void persistActive(PublishPackage pkg) {
        if (packageRepository == null) {
            return;
        }
        PackageManifest manifest = pkg.manifest();
        List<ActivePackageEntity> current = packageRepository.findByStatus(ActivePackageEntity.STATUS_ACTIVE);
        for (var e : current) {
            e.setStatus(ActivePackageEntity.STATUS_INACTIVE);
            packageRepository.save(e);
        }

        ActivePackageEntity entity = new ActivePackageEntity();
        entity.setPackageVersion(manifest.packageVersion());
        entity.setEnvironment(manifest.environment());
        entity.setKeyId(manifest.keyId());
        entity.setStatus(ActivePackageEntity.STATUS_ACTIVE);
        entity.setActivatedAt(Instant.now());
        entity.setActivatedBy(manifest.publishedBy());
        try {
            entity.setPayload(MAPPER.writeValueAsString(pkg.toMap()));
        } catch (JsonProcessingException e) {
            throw new PackageRejectedException("激活包序列化失败: " + e.getMessage());
        }
        packageRepository.save(entity);
    }

    private void deactivateAndAudit(ActivePackageEntity entity, String reason) {
        entity.setStatus(ActivePackageEntity.STATUS_INACTIVE);
        packageRepository.save(entity);
        auditService.write(AuditRecord.critical(
                AuditEventType.PACKAGE_REJECTED, "ActivePackage",
                entity.getPackageVersion(), "system",
                Map.of("reason", reason, "stage", "reload")));
        log.warn("package_reload_deactivated version={} reason={}", entity.getPackageVersion(), reason);
    }

    private void writeLoadAudit(PackageManifest manifest, AuditEventType event) {
        auditService.write(AuditRecord.critical(
                event, "PublishPackage",
                manifest.packageVersion(),
                manifest.publishedBy(),
                Map.of(
                        "environment", manifest.environment(),
                        "keyId", manifest.keyId(),
                        "scriptCount", manifest.scripts().size(),
                        "packageVersion", manifest.packageVersion()
                )
        ));
    }

    private String resolveExpectedEnvironment() {
        String env = System.getenv("MAGICOPS_ENVIRONMENT");
        return env != null ? env : "development";
    }

    private void reject(String reason, PackageManifest manifest) {
        log.warn("package_rejected reason={} version={}", reason, manifest.packageVersion());
        throw new PackageRejectedException(reason);
    }
}
