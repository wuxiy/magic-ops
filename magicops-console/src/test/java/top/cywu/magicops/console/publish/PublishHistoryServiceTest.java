package top.cywu.magicops.console.publish;

import org.junit.jupiter.api.Test;
import top.cywu.magicops.console.entity.config.PublishPackageEntity;
import top.cywu.magicops.console.repository.config.PublishPackageRepository;
import top.cywu.magicops.sign.model.PackageManifest;
import top.cywu.magicops.sign.model.PublishPackage;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** 切片 41：发布历史落库的失败语义。成功记录落库失败要抛出，失败记录落库失败只记日志。 */
class PublishHistoryServiceTest {

    private final PublishPackageRepository repository = mock(PublishPackageRepository.class);
    private final PublishHistoryService service = new PublishHistoryService(repository);

    private static PublishPackage pkg() {
        PackageManifest manifest = new PackageManifest(
                "hospital-a", "production", "3.2.1", "1.0.0", "operator", Instant.parse("2026-12-06T00:00:00Z"),
                "key-2026", List.of(), "meta-hash", "policy-hash", "SHA256withRSA", "sig");
        return new PublishPackage(manifest, Map.of(), Map.of(), Map.of(), new byte[0]);
    }

    @Test
    void recordSuccess_copiesEveryManifestField() {
        when(repository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        PublishPackageEntity saved = service.recordSuccess(pkg());

        assertEquals(PublishHistoryService.STATUS_SUCCESS, saved.getStatus());
        assertEquals("hospital-a", saved.getProjectCode());
        assertEquals("production", saved.getEnvironment());
        assertEquals("3.2.1", saved.getPackageVersion());
        assertEquals("1.0.0", saved.getRuntimeVersion());
        assertEquals("operator", saved.getPublishedBy());
        assertEquals(Instant.parse("2026-12-06T00:00:00Z"), saved.getPublishedAt());
        assertEquals("key-2026", saved.getKeyId());
        assertEquals("SHA256withRSA", saved.getSignAlg());
        assertEquals("sig", saved.getSignature());
        assertEquals("meta-hash", saved.getMetadataHash());
        assertEquals("policy-hash", saved.getPolicyHash());
        assertNotNull(saved.getCreatedAt());
    }

    @Test
    void recordSuccess_propagatesRepositoryFailure() {
        when(repository.save(any())).thenThrow(new IllegalStateException("db down"));

        assertThrows(IllegalStateException.class, () -> service.recordSuccess(pkg()));
    }

    @Test
    void recordFailure_swallowsRepositoryFailure() {
        when(repository.save(any())).thenThrow(new IllegalStateException("db down"));

        assertDoesNotThrow(() -> service.recordFailure(pkg()));
        verify(repository).save(any());
    }

    @Test
    void recordFailure_storesFailedRow() {
        when(repository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        service.recordFailure(pkg());

        verify(repository).save(argThat((PublishPackageEntity e) -> PublishHistoryService.STATUS_FAILED.equals(e.getStatus())));
    }
}
