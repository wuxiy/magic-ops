package top.cywu.magicops.console.publish;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import top.cywu.magicops.console.entity.config.PublishPackageEntity;
import top.cywu.magicops.console.repository.config.PublishPackageRepository;
import top.cywu.magicops.sign.model.PackageManifest;
import top.cywu.magicops.sign.model.PublishPackage;

import java.time.Instant;

/**
 * 发布历史落库（切片 41）。发布流程在推送结果确定后写 {@code publish_packages} 表，
 * 驱动 {@code GET /api/publish} 与控制台“发布历史”页。
 *
 * <p>状态值沿用前端既有的两个词：推送成功 {@code SUCCESS}，推送失败（Runtime 非 2xx 或连不上）
 * {@code FAILED}。字段一律取自实际签名包的 manifest，不另行取值，保证历史与发布包一致。
 *
 * <p>历史记录是展示数据，不是控制点：签名、审计与 Runtime 验签不受本服务影响。
 */
@Service
public class PublishHistoryService {

    /** 推送成功（Runtime 返回 2xx）。 */
    public static final String STATUS_SUCCESS = "SUCCESS";
    /** 推送失败（Runtime 返回非 2xx 或连不上）。 */
    public static final String STATUS_FAILED = "FAILED";

    private static final Logger log = LoggerFactory.getLogger(PublishHistoryService.class);

    private final PublishPackageRepository repository;

    public PublishHistoryService(PublishPackageRepository repository) {
        this.repository = repository;
    }

    /**
     * 记录一次推送成功的发布，在 {@code PACKAGE_PUSHED} 关键审计之后调用。
     * 落库失败时异常向上抛出：包已经在 Runtime 生效，静默丢掉成功记录会让历史页与实际不符。
     */
    public PublishPackageEntity recordSuccess(PublishPackage pkg) {
        return save(pkg, STATUS_SUCCESS);
    }

    /**
     * 记录一次推送失败的发布。失败记录只用于排查，落库异常只记日志，
     * 发布接口仍然返回原有的 502 {@code push_failed}。
     */
    public void recordFailure(PublishPackage pkg) {
        try {
            save(pkg, STATUS_FAILED);
        } catch (RuntimeException e) {
            log.error("发布历史落库失败（FAILED 记录丢失） packageVersion={}", pkg.manifest().packageVersion(), e);
        }
    }

    private PublishPackageEntity save(PublishPackage pkg, String status) {
        PackageManifest manifest = pkg.manifest();
        PublishPackageEntity entity = new PublishPackageEntity();
        entity.setProjectCode(manifest.projectCode());
        entity.setEnvironment(manifest.environment());
        entity.setPackageVersion(manifest.packageVersion());
        entity.setRuntimeVersion(manifest.runtimeVersion());
        entity.setPublishedBy(manifest.publishedBy());
        entity.setPublishedAt(manifest.publishedAt());
        entity.setKeyId(manifest.keyId());
        entity.setSignAlg(manifest.signAlg());
        entity.setSignature(manifest.signature());
        entity.setMetadataHash(manifest.metadataHash());
        entity.setPolicyHash(manifest.policyHash());
        entity.setStatus(status);
        entity.setCreatedAt(Instant.now());
        return repository.save(entity);
    }
}
