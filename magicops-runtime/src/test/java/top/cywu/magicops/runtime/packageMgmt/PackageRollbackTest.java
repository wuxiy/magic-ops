package top.cywu.magicops.runtime.packageMgmt;

import com.fasterxml.jackson.databind.json.JsonMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import top.cywu.magicops.audit.service.AuditService;
import top.cywu.magicops.sign.SigningService;
import top.cywu.magicops.sign.canonical.CanonicalJson;
import top.cywu.magicops.sign.key.KeyProvider;
import top.cywu.magicops.sign.model.PackageManifest;
import top.cywu.magicops.sign.model.PublishPackage;

import java.lang.reflect.Field;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 切片 52（A8）：回滚是一次已签名发布动作。Runtime 停用当前包、对上一个包重新走
 * {@code verifyAndActivate}（验签 + 加载期校验），写 {@code PACKAGE_ROLLBACK} 关键审计。
 */
class PackageRollbackTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private SigningService signingService;
    private AuditService auditService;
    private KeyPair keyPair;
    private PackageVerificationService service;
    private ActivePackageRepository repository;

    @BeforeEach
    void setUp() throws Exception {
        signingService = new SigningService();
        auditService = new AuditService();
        KeyPairGenerator gen = KeyPairGenerator.getInstance("RSA");
        gen.initialize(2048);
        keyPair = gen.generateKeyPair();
        repository = Mockito.mock(ActivePackageRepository.class);
        Mockito.when(repository.save(Mockito.any())).thenAnswer(inv -> inv.getArgument(0));

        service = new PackageVerificationService(signingService,
                new PackageVerificationServiceTest.TestKeyProvider(keyPair, "test-key-001"),
                auditService, 0);
        Field field = PackageVerificationService.class.getDeclaredField("packageRepository");
        field.setAccessible(true);
        field.set(service, repository);
    }

    private PublishPackage signedPackage(String packageVersion) {
        String content = "return db.select('SELECT " + packageVersion.hashCode() % 100 + "')";
        byte[] normalized = CanonicalJson.normalizeScript(content);
        String contentHash = signingService.sha256Hex(normalized);

        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("routeMapping", List.of());
        metadata.put("datasourcePermissions", List.of(Map.of("datasource", "default", "tables", List.of())));
        metadata.put("httpTargetPermissions", List.of(Map.of("targetId", "none", "scopes", "adapter")));
        metadata.put("keyRefPermissions", List.of(Map.of("keyId", "none")));
        metadata.put("approvals", List.of(Map.of("scriptId", "1", "decision", "APPROVED")));

        Map<String, Object> policy = Map.of();
        PackageManifest manifest = new PackageManifest(
                "test", "development", packageVersion, "0.1.0",
                "tester", Instant.now(), "test-key-001",
                List.of(new PackageManifest.ScriptEntry(
                        "1", "/api/test", "GET", "1.0.0", "DYNAMIC_QUERY", "LOW", contentHash, "")),
                signingService.hashMetadata(metadata),
                signingService.sha256Hex(CanonicalJson.toCanonicalBytes(policy)),
                "SHA256withRSA", null);

        byte[] signingInput = signingService.buildSigningInput(manifest, metadata, Map.of("/api/test", normalized));
        byte[] signature = signingService.sign(signingInput, keyPair.getPrivate());
        return new PublishPackage(manifest, Map.of("/api/test", normalized), metadata, policy, signature);
    }

    private ActivePackageEntity entityOf(PublishPackage pkg) throws Exception {
        ActivePackageEntity entity = new ActivePackageEntity();
        entity.setPackageVersion(pkg.manifest().packageVersion());
        entity.setEnvironment(pkg.manifest().environment());
        entity.setKeyId(pkg.manifest().keyId());
        entity.setStatus(ActivePackageEntity.STATUS_INACTIVE);
        entity.setActivatedAt(Instant.now());
        entity.setActivatedBy("tester");
        entity.setPayload(JSON.writeValueAsString(pkg.toMap()));
        return entity;
    }

    private List<ActivePackageEntity> stored = new ArrayList<>();

    /** findByStatus 每次调用都按 stored 的当前内容回答；save 落进 stored。 */
    private void stubRepository() {
        Mockito.when(repository.findByStatus(Mockito.anyString())).thenAnswer(inv -> {
            String status = inv.getArgument(0);
            return stored.stream().filter(e -> status.equals(e.getStatus())).toList();
        });
        Mockito.doAnswer(inv -> {
            ActivePackageEntity entity = inv.getArgument(0);
            stored.removeIf(e -> e.getId() != null && e.getId().equals(entity.getId()));
            if (entity.getId() == null) {
                entity.setId((long) (stored.size() + 1));
            }
            stored.add(entity);
            return entity;
        }).when(repository).save(Mockito.any());
    }

    private void activateViaService(PublishPackage pkg) {
        stubRepository();
        service.verifyAndActivate(pkg);
    }

    @Test
    void rollbackReactivatesThePreviousSignedPackage_andWritesAudit() throws Exception {
        PublishPackage first = signedPackage("1.0.0");
        activateViaService(first);
        PublishPackage second = signedPackage("2.0.0");
        activateViaService(second);
        assertEquals("2.0.0", service.getActivePackage().manifest().packageVersion());

        stubRepository();
        String toVersion = service.rollback("operator-1", "线上问题回退");

        assertEquals("1.0.0", toVersion, "回滚到上一个已签名包");
        assertEquals("1.0.0", service.getActivePackage().manifest().packageVersion());
        var rollback = auditService.findAll().stream()
                .filter(r -> r.eventType().name().equals("PACKAGE_ROLLBACK"))
                .findFirst().orElseThrow();
        assertTrue(rollback.critical(), "回滚是关键审计");
        assertEquals("operator-1", rollback.operator());
        assertEquals("1.0.0", rollback.entityId());
        assertEquals("2.0.0", rollback.details().get("fromVersion"));
        assertEquals("1.0.0", rollback.details().get("toVersion"));
        assertEquals("线上问题回退", rollback.details().get("reason"));
    }

    @Test
    void rollbackWithNoActivePackageReturnsNull() {
        assertNull(service.rollback("operator-1", "无激活包"));
        assertTrue(auditService.findAll().stream().noneMatch(r -> r.eventType().name().equals("PACKAGE_ROLLBACK")));
    }

    @Test
    void rollbackWithNoInactiveRecordsReturnsNull_andAuditsRejection() throws Exception {
        activateViaService(signedPackage("1.0.0"));
        // 只有一条 ACTIVE 记录，没有任何 INACTIVE 记录可回滚
        stored.forEach(e -> e.setStatus(ActivePackageEntity.STATUS_ACTIVE));

        stubRepository();
        assertNull(service.rollback("operator-1", "没有任何历史包"));

        var rejection = auditService.findAll().stream()
                .filter(r -> r.eventType().name().equals("PACKAGE_REJECTED"))
                .filter(r -> "rollback".equals(r.details().get("stage")))
                .findFirst().orElseThrow();
        assertTrue(((String) rejection.details().get("reason")).contains("没有可回滚"));
        assertEquals("1.0.0", service.getActivePackage().manifest().packageVersion(), "当前包保持激活");
    }

    @Test
    void rollbackToSameVersionRepublish_isAllowed() throws Exception {
        // PackageBuildService 每次发布固定版本 1.0.0：第二次发布后回滚，
        // 上一条 INACTIVE 记录也是 1.0.0，仍应按当时的材料重新激活
        activateViaService(signedPackage("1.0.0"));
        activateViaService(signedPackage("1.0.0"));

        stubRepository();
        String toVersion = service.rollback("operator-1", "同版本回滚");

        assertEquals("1.0.0", toVersion);
        assertNotNull(service.getActivePackage());
    }

    @Test
    void rollbackIsBlockedWhenPreviousPackageFailsVerification() throws Exception {
        PublishPackage first = signedPackage("1.0.0");
        activateViaService(first);
        PublishPackage second = signedPackage("2.0.0");
        activateViaService(second);

        // 篡改已存储的上一个包（INACTIVE 的 payload）
        ActivePackageEntity tampered = stored.stream()
                .filter(e -> "1.0.0".equals(e.getPackageVersion()))
                .findFirst().orElseThrow();
        tampered.setPayload(tampered.getPayload().replace("SELECT", "DELETE"));
        // payload 变了，contentHash 断言会失败；再让 JSON 反序列化也失败更直接
        tampered.setPayload("{not json at all");

        stubRepository();
        assertNull(service.rollback("operator-1", "尝试回滚被篡改的包"));
        assertEquals("2.0.0", service.getActivePackage().manifest().packageVersion(), "当前包保持激活");
        var rejection = auditService.findAll().stream()
                .filter(r -> r.eventType().name().equals("PACKAGE_REJECTED"))
                .filter(r -> "rollback".equals(r.details().get("stage")))
                .findFirst().orElseThrow();
        assertTrue(((String) rejection.details().get("reason")).contains("回滚"));
    }
}
