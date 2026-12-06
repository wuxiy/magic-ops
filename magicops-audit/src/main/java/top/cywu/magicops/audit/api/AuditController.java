package top.cywu.magicops.audit.api;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;
import top.cywu.magicops.audit.entity.AuditRecordEntity;
import top.cywu.magicops.audit.repository.AuditRecordRepository;
import top.cywu.magicops.core.model.Permissions;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;

/**
 * 审计查询 REST API。支持分页和按实体/事件/时间过滤。
 *
 * <p>诊断审计（事件类型以 {@code DIAGNOSIS_} 开头、实体类型 {@code DiagnosisSession}）只对同时持有
 * {@code diagnosis:audit:read} 的角色开放。只有 {@code audit:read} 的角色（运维、开发、观察者等）
 * 在这里查不到诊断记录：命令行和目标主机属于诊断审计的受保护内容。
 */
@RestController
@RequestMapping("/api/audit")
public class AuditController {

    /** 单次导出的最大行数。导出是给人工复核用的，不是数据备份通道。 */
    static final int MAX_EXPORT_ROWS = 100_000;

    /** 诊断审计事件类型的前缀。 */
    static final String DIAGNOSIS_EVENT_PREFIX = "DIAGNOSIS_";
    /** 诊断审计挂载的实体类型，与诊断模块的 {@code DiagnosisAuditService.SESSION_ENTITY_TYPE} 一致。 */
    static final String DIAGNOSIS_SESSION_TYPE = "DiagnosisSession";

    private final AuditRecordRepository repository;

    public AuditController(AuditRecordRepository repository) {
        this.repository = repository;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('audit:read')")
    public ResponseEntity<Page<AuditRecordEntity>> list(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        PageRequest pageable = newestFirst(page, size);
        return ResponseEntity.ok(canReadDiagnosisAudit()
                ? repository.findAll(pageable)
                : repository.findByEventTypeNotStartingWith(DIAGNOSIS_EVENT_PREFIX, pageable));
    }

    @GetMapping("/entity/{entityType}/{entityId}")
    @PreAuthorize("hasAuthority('audit:read')")
    public ResponseEntity<Page<AuditRecordEntity>> findByEntity(
            @PathVariable String entityType,
            @PathVariable String entityId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        if (isDiagnosisSession(entityType) && !canReadDiagnosisAudit()) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }
        return ResponseEntity.ok(repository.findByEntityTypeAndEntityId(
                entityType, entityId, newestFirst(page, size)));
    }

    @GetMapping("/event/{eventType}")
    @PreAuthorize("hasAuthority('audit:read')")
    public ResponseEntity<Page<AuditRecordEntity>> findByEventType(
            @PathVariable String eventType,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        if (eventType.startsWith(DIAGNOSIS_EVENT_PREFIX) && !canReadDiagnosisAudit()) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }
        return ResponseEntity.ok(repository.findByEventType(eventType, newestFirst(page, size)));
    }

    @GetMapping("/time")
    @PreAuthorize("hasAuthority('audit:read')")
    public ResponseEntity<Page<AuditRecordEntity>> findByTimeRange(
            @RequestParam String from,
            @RequestParam String to,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        PageRequest pageable = newestFirst(page, size);
        return ResponseEntity.ok(canReadDiagnosisAudit()
                ? repository.findByEventTimestampBetween(Instant.parse(from), Instant.parse(to), pageable)
                : repository.findByEventTimestampBetweenAndEventTypeNotStartingWith(
                        Instant.parse(from), Instant.parse(to), DIAGNOSIS_EVENT_PREFIX, pageable));
    }

    @GetMapping("/critical")
    @PreAuthorize("hasAuthority('audit:read')")
    public ResponseEntity<Page<AuditRecordEntity>> findCritical(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        PageRequest pageable = newestFirst(page, size);
        return ResponseEntity.ok(canReadDiagnosisAudit()
                ? repository.findByCriticalTrue(pageable)
                : repository.findByCriticalTrueAndEventTypeNotStartingWith(DIAGNOSIS_EVENT_PREFIX, pageable));
    }

    /**
     * 导出审计记录为 UTF-8 CSV（切片 47，C3）。权限码 {@code audit:export}。
     *
     * <p>与查询入口同源：没有 {@code diagnosis:audit:read} 的导出者拿不到诊断审计，
     * 每行的 details 已按查询口径脱敏落库，这里原样输出。诊断审计的导出要求
     * {@code audit:export} 与 {@code diagnosis:audit:read} 同时持有。
     *
     * @param from 起始时间（含），ISO-8601
     * @param to   结束时间（含），ISO-8601
     */
    @GetMapping(value = "/export", produces = "text/csv;charset=UTF-8")
    @PreAuthorize("hasAuthority('" + Permissions.AUDIT_EXPORT + "')")
    public ResponseEntity<byte[]> exportCsv(
            @RequestParam String from,
            @RequestParam String to) {
        Instant fromInstant = Instant.parse(from);
        Instant toInstant = Instant.parse(to);
        List<AuditRecordEntity> records = canReadDiagnosisAudit()
                ? repository.findByEventTimestampBetweenOrderByEventTimestampAsc(fromInstant, toInstant)
                : repository.findByEventTimestampBetweenAndEventTypeNotStartingWith(
                        fromInstant, toInstant, DIAGNOSIS_EVENT_PREFIX,
                        PageRequest.of(0, MAX_EXPORT_ROWS, Sort.unsorted())).getContent();
        StringBuilder csv = new StringBuilder("id,traceId,eventType,entityType,entityId,operator,eventTimestamp,critical,details\n");
        for (AuditRecordEntity record : records) {
            csv.append(record.getId()).append(',')
                    .append(csvField(record.getTraceId())).append(',')
                    .append(csvField(record.getEventType())).append(',')
                    .append(csvField(record.getEntityType())).append(',')
                    .append(csvField(record.getEntityId())).append(',')
                    .append(csvField(record.getOperator())).append(',')
                    .append(csvField(record.getEventTimestamp() == null ? null : record.getEventTimestamp().toString()))
                    .append(',')
                    .append(record.isCritical()).append(',')
                    .append(csvField(record.getDetails())).append('\n');
        }
        byte[] body = csv.toString().getBytes(StandardCharsets.UTF_8);
        return ResponseEntity.ok()
                .header("Content-Disposition", "attachment; filename=audit-records.csv")
                .contentType(MediaType.parseMediaType("text/csv;charset=UTF-8"))
                .body(body);
    }

    /** CSV 字段转义：引号包裹，内部引号翻倍；空值输出空串。 */
    private static String csvField(String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        return "\"" + value.replace("\"", "\"\"") + "\"";
    }

    private static PageRequest newestFirst(int page, int size) {
        return PageRequest.of(page, size, Sort.by("eventTimestamp").descending());
    }

    private static boolean isDiagnosisSession(String entityType) {
        return DIAGNOSIS_SESSION_TYPE.equalsIgnoreCase(entityType);
    }

    private static boolean canReadDiagnosisAudit() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.getAuthorities().stream()
                .anyMatch(a -> Permissions.DIAGNOSIS_AUDIT_READ.equals(a.getAuthority()));
    }
}
