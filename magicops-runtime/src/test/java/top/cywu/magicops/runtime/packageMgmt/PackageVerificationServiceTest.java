package top.cywu.magicops.runtime.packageMgmt;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import top.cywu.magicops.audit.model.AuditRecord;
import top.cywu.magicops.audit.service.AuditService;
import top.cywu.magicops.sign.SigningService;
import top.cywu.magicops.sign.canonical.CanonicalJson;
import top.cywu.magicops.sign.key.KeyProvider;
import top.cywu.magicops.sign.model.PackageManifest;
import top.cywu.magicops.sign.model.PublishPackage;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.time.Instant;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Runtime 验签测试。覆盖所有关闭标准：
 * <ul>
 *   <li>Runtime 接受合法签名包</li>
 *   <li>Runtime 拒绝 hash 不匹配包</li>
 *   <li>Runtime 拒绝环境不匹配包</li>
 *   <li>Runtime 拒绝未知 key ID 包</li>
 *   <li>Runtime 加载审计成功写入</li>
 * </ul>
 */
class PackageVerificationServiceTest {

    private PackageVerificationService verificationService;
    private SigningService signingService;
    private AuditService auditService;
    private KeyPair keyPair;
    private static final String KEY_ID = "test-key-001";
    private static final String ENVIRONMENT = "development";

    @BeforeEach
    void setUp() throws Exception {
        signingService = new SigningService();
        auditService = new AuditService();

        KeyPairGenerator gen = KeyPairGenerator.getInstance("RSA");
        gen.initialize(2048);
        keyPair = gen.generateKeyPair();

        // 使用反射或直接构造一个自定义 KeyProvider
        KeyProvider keyProvider = new TestKeyProvider(keyPair, KEY_ID);
        verificationService = new PackageVerificationService(signingService, keyProvider, auditService);
    }

    @Test
    void acceptsValidSignedPackage() {
        PublishPackage pkg = buildValidPackage();
        assertDoesNotThrow(() -> verificationService.verifyAndActivate(pkg));
        assertNotNull(verificationService.getActivePackage());
    }

    @Test
    void rejectsHashMismatch() {
        // 构建一个脚本内容被篡改的包
        String originalContent = "SELECT 1";
        byte[] normalized = CanonicalJson.normalizeScript(originalContent);
        String wrongHash = signingService.sha256Hex("wrong content".getBytes());

        Map<String, Object> metadata = validMetadata();
        String metadataHash = signingService.hashMetadata(metadata);

        PackageManifest manifest = new PackageManifest(
                "test", ENVIRONMENT, "1.0.0", "0.1.0",
                "tester", Instant.now(), KEY_ID,
                List.of(new PackageManifest.ScriptEntry(
                        "1", "/api/test", "GET", "1.0.0",
                        "DYNAMIC_QUERY", "LOW", wrongHash, ""
                )),
                metadataHash,
                signingService.sha256Hex(CanonicalJson.toCanonicalBytes(Map.of())),
                "SHA256withRSA", null
        );

        Map<String, byte[]> scripts = Map.of("/api/test", normalized);
        byte[] signingInput = signingService.buildSigningInput(manifest, metadata, scripts);
        byte[] signature = signingService.sign(signingInput, keyPair.getPrivate());

        PublishPackage pkg = new PublishPackage(manifest, scripts, metadata, Map.of(), signature);

        assertThrows(PackageRejectedException.class,
                () -> verificationService.verifyAndActivate(pkg));
    }

    @Test
    void rejectsEnvironmentMismatch() {
        // 使用不匹配的环境
        PublishPackage pkg = buildPackageWithEnvironment("production");
        assertThrows(PackageRejectedException.class,
                () -> verificationService.verifyAndActivate(pkg));
    }

    @Test
    void rejectsUnknownKeyId() {
        // 使用未知的 key ID
        PublishPackage pkg = buildPackageWithKeyId("unknown-key-999");
        assertThrows(PackageRejectedException.class,
                () -> verificationService.verifyAndActivate(pkg));
    }

    // ---- 切片 46：A4/A5/A6 的加载期拒绝规则 ----

    @Test
    void rejectsRuntimeVersionIncompatible() {
        PublishPackage pkg = buildPackageWith(ENVIRONMENT, KEY_ID, "2.0.0");
        PackageRejectedException ex = assertThrows(PackageRejectedException.class,
                () -> verificationService.verifyAndActivate(pkg));
        assertTrue(ex.getMessage().contains("版本不兼容"), ex.getMessage());
    }

    @Test
    void rejectsMissingApprovalProof() {
        // metadata 里的审批凭据不是 APPROVED
        PublishPackage pkg = mutatePackage(m -> {
            List<Map<String, Object>> approvals = new ArrayList<>();
            approvals.add(Map.of("scriptId", "1", "decision", "REJECTED"));
            m.put("approvals", approvals);
        });
        PackageRejectedException ex = assertThrows(PackageRejectedException.class,
                () -> verificationService.verifyAndActivate(pkg));
        assertTrue(ex.getMessage().contains("状态不允许发布"), ex.getMessage());
    }

    @Test
    void rejectsMissingResourcePermissionMetadata() {
        PublishPackage pkg = mutatePackage(m -> m.remove("httpTargetPermissions"));
        PackageRejectedException ex = assertThrows(PackageRejectedException.class,
                () -> verificationService.verifyAndActivate(pkg));
        assertTrue(ex.getMessage().contains("httpTargetPermissions"), ex.getMessage());
    }

    @Test
    void rejectsIllegalRiskLevel() {
        PublishPackage pkg = rebuildPackageWithRiskLevel("EXTREME");
        PackageRejectedException ex = assertThrows(PackageRejectedException.class,
                () -> verificationService.verifyAndActivate(pkg));
        assertTrue(ex.getMessage().contains("风险等级"), ex.getMessage());
    }

    @Test
    void loadAuditWritten() {
        PublishPackage pkg = buildValidPackage();
        verificationService.verifyAndActivate(pkg);

        List<AuditRecord> records = auditService.findAll();
        assertFalse(records.isEmpty(), "加载后应有审计记录");

        boolean hasLoadAudit = records.stream()
                .anyMatch(r -> r.eventType().name().equals("PACKAGE_LOADED"));
        assertTrue(hasLoadAudit, "应有 PACKAGE_LOADED 审计事件");

        boolean hasCriticalAudit = records.stream()
                .anyMatch(r -> r.eventType().name().equals("PACKAGE_LOADED") && r.critical());
        assertTrue(hasCriticalAudit, "加载审计应为关键审计");
    }

    /** 切片 46：满足 A5/A6 校验的最小元数据。 */
    private static Map<String, Object> validMetadata() {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("routeMapping", List.of());
        metadata.put("datasourcePermissions", List.of(Map.of("datasource", "default", "tables", List.of())));
        metadata.put("httpTargetPermissions", List.of(Map.of("targetId", "none", "scopes", "adapter")));
        metadata.put("keyRefPermissions", List.of(Map.of("keyId", "none")));
        metadata.put("approvals", List.of(Map.of("scriptId", "1", "decision", "APPROVED")));
        return metadata;
    }

    private PublishPackage buildValidPackage() {
        return buildPackageWithEnvironment(ENVIRONMENT);
    }

    private PublishPackage buildPackageWithEnvironment(String environment) {
        return buildPackageWith(environment, KEY_ID);
    }

    private PublishPackage buildPackageWithKeyId(String keyId) {
        return buildPackageWith(ENVIRONMENT, keyId);
    }

    private PublishPackage buildPackageWith(String environment, String keyId) {
        return buildPackageWith(environment, keyId, "0.1.0");
    }

    private PublishPackage buildPackageWith(String environment, String keyId, String runtimeVersion) {
        String content = "return db.select('SELECT 1')";
        byte[] normalized = CanonicalJson.normalizeScript(content);
        String contentHash = signingService.sha256Hex(normalized);

        Map<String, Object> metadata = validMetadata();
        String metadataHash = signingService.hashMetadata(metadata);
        Map<String, Object> policy = Map.of();

        PackageManifest manifest = new PackageManifest(
                "test", environment, "1.0.0", runtimeVersion,
                "tester", Instant.now(), keyId,
                List.of(new PackageManifest.ScriptEntry(
                        "1", "/api/test", "GET", "1.0.0",
                        "DYNAMIC_QUERY", "LOW", contentHash, ""
                )),
                metadataHash,
                signingService.sha256Hex(CanonicalJson.toCanonicalBytes(policy)),
                "SHA256withRSA", null
        );

        Map<String, byte[]> scripts = Map.of("/api/test", normalized);
        byte[] signingInput = signingService.buildSigningInput(manifest, metadata, scripts);
        byte[] signature = signingService.sign(signingInput, keyPair.getPrivate());

        return new PublishPackage(manifest, scripts, metadata, policy, signature);
    }

    /** 在合法包的 metadata 上做修改后重新签名。 */
    private PublishPackage mutatePackage(java.util.function.Consumer<Map<String, Object>> mutator) {
        PublishPackage base = buildValidPackage();
        Map<String, Object> metadata = new LinkedHashMap<>(base.metadata());
        mutator.accept(metadata);
        PackageManifest m = base.manifest();
        PackageManifest manifest = new PackageManifest(m.projectCode(), m.environment(), m.packageVersion(),
                m.runtimeVersion(), m.publishedBy(), m.publishedAt(), m.keyId(), m.scripts(),
                signingService.hashMetadata(metadata), m.policyHash(), m.signAlg(), m.signature());
        byte[] signingInput = signingService.buildSigningInput(manifest, metadata, base.scripts());
        byte[] signature = signingService.sign(signingInput, keyPair.getPrivate());
        return new PublishPackage(manifest, base.scripts(), metadata, base.policy(), signature);
    }

    /** 改脚本条目的风险等级后重新签名。 */
    private PublishPackage rebuildPackageWithRiskLevel(String riskLevel) {
        PublishPackage base = buildValidPackage();
        PackageManifest m = base.manifest();
        List<PackageManifest.ScriptEntry> entries = m.scripts().stream()
                .map(e -> new PackageManifest.ScriptEntry(e.scriptId(), e.path(), e.method(), e.version(),
                        e.scenario(), riskLevel, e.contentHash(), e.metadataHash()))
                .toList();
        PackageManifest manifest = new PackageManifest(m.projectCode(), m.environment(), m.packageVersion(),
                m.runtimeVersion(), m.publishedBy(), m.publishedAt(), m.keyId(), entries,
                m.metadataHash(), m.policyHash(), m.signAlg(), m.signature());
        byte[] signingInput = signingService.buildSigningInput(manifest, base.metadata(), base.scripts());
        byte[] signature = signingService.sign(signingInput, keyPair.getPrivate());
        return new PublishPackage(manifest, base.scripts(), base.metadata(), base.policy(), signature);
    }

    /**
     * 测试用 KeyProvider，使用指定的密钥对和 key ID。
     */
    static class TestKeyProvider extends KeyProvider {
        private final KeyPair testKeyPair;
        private final String testKeyId;

        TestKeyProvider(KeyPair keyPair, String keyId) {
            // 调用父类构造函数（会生成临时密钥对，但我们不用它）
            super();
            this.testKeyPair = keyPair;
            this.testKeyId = keyId;
        }

        @Override
        public KeyPair getKeyPair() { return testKeyPair; }

        @Override
        public java.security.PrivateKey getPrivateKey() { return testKeyPair.getPrivate(); }

        @Override
        public java.security.PublicKey getPublicKey() { return testKeyPair.getPublic(); }

        @Override
        public String getKeyId() { return testKeyId; }

        @Override
        public boolean isTrustedKeyId(String keyId) { return testKeyId.equals(keyId); }
    }
}
