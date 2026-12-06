package top.cywu.magicops.audit.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import top.cywu.magicops.audit.entity.AuditRecordEntity;

import java.time.Instant;
import java.util.List;

public interface AuditRecordRepository extends JpaRepository<AuditRecordEntity, Long> {

    Page<AuditRecordEntity> findByEntityTypeAndEntityId(String entityType, String entityId, Pageable pageable);

    Page<AuditRecordEntity> findByEventType(String eventType, Pageable pageable);

    Page<AuditRecordEntity> findByEntityType(String entityType, Pageable pageable);

    Page<AuditRecordEntity> findByEventTimestampBetween(Instant from, Instant to, Pageable pageable);

    Page<AuditRecordEntity> findByOperator(String operator, Pageable pageable);

    List<AuditRecordEntity> findByEntityTypeAndEntityId(String entityType, String entityId);

    List<AuditRecordEntity> findByEventTimestampBetweenOrderByEventTimestampAsc(Instant from, Instant to);

    Page<AuditRecordEntity> findByCriticalTrue(Pageable pageable);

    // 以下三个查询把诊断审计（事件类型以 DIAGNOSIS_ 开头）排除在外，供只有 audit:read 的角色使用。
    // Spring Data 没有按前缀排除的派生查询关键字，这里写成 JPQL。LIKE 里的下划线是单字符通配，
    // 对这个前缀没有影响：没有别的事件类型以 DIAGNOSIS 加一个字符开头。

    @Query("select a from AuditRecordEntity a where a.eventType not like concat(:prefix, '%')")
    Page<AuditRecordEntity> findByEventTypeNotStartingWith(@Param("prefix") String eventTypePrefix,
                                                            Pageable pageable);

    @Query("select a from AuditRecordEntity a where a.eventTimestamp between :from and :to"
            + " and a.eventType not like concat(:prefix, '%')")
    Page<AuditRecordEntity> findByEventTimestampBetweenAndEventTypeNotStartingWith(
            @Param("from") Instant from, @Param("to") Instant to,
            @Param("prefix") String eventTypePrefix, Pageable pageable);

    @Query("select a from AuditRecordEntity a where a.critical = true"
            + " and a.eventType not like concat(:prefix, '%')")
    Page<AuditRecordEntity> findByCriticalTrueAndEventTypeNotStartingWith(
            @Param("prefix") String eventTypePrefix, Pageable pageable);
}
