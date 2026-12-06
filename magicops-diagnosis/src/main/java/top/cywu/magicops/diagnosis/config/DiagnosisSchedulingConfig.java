package top.cywu.magicops.diagnosis.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * 诊断会话的超时清理（切片 42）依赖定时任务。Console 此前没有启用调度；
 * 启用后只影响带 {@code @Scheduled} 的方法，目前只有会话清理。
 */
@Configuration
@EnableScheduling
public class DiagnosisSchedulingConfig {
}
