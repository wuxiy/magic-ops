package top.cywu.magicops.console.api;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import top.cywu.magicops.audit.service.AuditService;
import top.cywu.magicops.audit.service.AuditWriteException;
import top.cywu.magicops.console.publish.PackageBuildService;
import top.cywu.magicops.console.publish.PushService;
import top.cywu.magicops.console.repository.ScriptRepository;
import top.cywu.magicops.console.service.ScriptLifecycleService;
import top.cywu.magicops.sign.model.PackageManifest;
import top.cywu.magicops.sign.model.PublishPackage;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * 切片 39：发布接口的审计阻断与错误码单元测试。
 *
 * <ul>
 *   <li>签名后的关键审计写入失败：发布被阻断，不向 Runtime 推送</li>
 *   <li>脚本不存在：返回 404，不写审计、不推送</li>
 * </ul>
 */
class ScriptControllerPublishTest {

    private final PackageBuildService packageBuildService = mock(PackageBuildService.class);
    private final PushService pushService = mock(PushService.class);
    private final AuditService auditService = mock(AuditService.class);

    private final ScriptController controller = new ScriptController(
            mock(ScriptLifecycleService.class), mock(ScriptRepository.class),
            packageBuildService, pushService, auditService);

    private PublishPackage signedPackage() {
        PackageManifest manifest = new PackageManifest(
                "default", "development", "1.0.0", "0.1.0", "admin",
                Instant.now(), "key-1", List.of(), "metadataHash", "policyHash",
                "SHA256withRSA", "signature");
        return new PublishPackage(manifest, Map.of(), Map.of(), Map.of(), new byte[0]);
    }

    @Test
    void signedAuditWriteFailure_blocksPush() {
        when(packageBuildService.buildAndSign(anyList(), anyString(), anyString())).thenReturn(signedPackage());
        doThrow(new AuditWriteException("关键审计写入失败，执行已阻断", null))
                .when(auditService).write(any());

        ResponseEntity<Map<String, Object>> response = controller.publish(
                Map.of("scriptIds", List.of(1L), "environment", "development"));

        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, response.getStatusCode());
        assertEquals("error", response.getBody().get("status"));
        assertEquals("关键审计写入失败，执行已阻断", response.getBody().get("message"));
        verify(packageBuildService).buildAndSign(List.of(1L), "development", "system");
        verify(pushService, never()).push(anyString(), anyString());
    }

    @Test
    void missingScript_returns404WithoutAuditOrPush() {
        when(packageBuildService.buildAndSign(anyList(), anyString(), anyString()))
                .thenThrow(new IllegalArgumentException("脚本不存在: 999999"));

        ResponseEntity<Map<String, Object>> response = controller.publish(
                Map.of("scriptIds", List.of(999999L), "environment", "development"));

        assertEquals(HttpStatus.NOT_FOUND, response.getStatusCode());
        assertEquals("error", response.getBody().get("status"));
        assertEquals("脚本不存在: 999999", response.getBody().get("message"));
        verifyNoInteractions(auditService);
        verify(pushService, never()).push(anyString(), anyString());
    }

    @Test
    void otherBuildFailure_keepsInternalServerError() {
        when(packageBuildService.buildAndSign(anyList(), anyString(), anyString()))
                .thenThrow(new IllegalStateException("脚本状态不允许发布: DRAFT"));

        ResponseEntity<Map<String, Object>> response = controller.publish(
                Map.of("scriptIds", List.of(1L), "environment", "development"));

        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, response.getStatusCode());
        verifyNoInteractions(auditService);
        verify(pushService, never()).push(anyString(), anyString());
    }
}
