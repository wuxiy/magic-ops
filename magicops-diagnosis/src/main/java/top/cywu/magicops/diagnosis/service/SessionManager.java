package top.cywu.magicops.diagnosis.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import top.cywu.magicops.diagnosis.model.DiagnosisSession;
import top.cywu.magicops.diagnosis.model.DiagnosisSession.SessionStatus;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 诊断会话管理器。管理会话生命周期、超时和并发限制。
 *
 * <p>规则：
 * <ul>
 *   <li>每个目标实例最多 1 个活跃会话</li>
 *   <li>会话超时后自动关闭（默认 30 分钟）：定时任务把超时会话置为 TIMEOUT，
 *       定时任务尚未跑到时，执行命令前也按同一口径判定超时</li>
 *   <li>会话结束后输出归档</li>
 * </ul>
 */
@Service
public class SessionManager {

    private static final Logger log = LoggerFactory.getLogger(SessionManager.class);
    /** 默认超时时间（分钟），与 Arthas 诊断中心需求“会话超时自动关闭（默认 30 分钟）”一致。 */
    public static final int DEFAULT_TIMEOUT_MINUTES = 30;
    /** 超时时间的取值范围（分钟）。0 表示创建后立即视为超时，用于需要一次性连接的场景。 */
    public static final int MAX_TIMEOUT_MINUTES = 1440;

    private final Map<Long, DiagnosisSession> sessions = new ConcurrentHashMap<>();
    private final Clock clock;

    public SessionManager() {
        this(Clock.systemUTC());
    }

    SessionManager(Clock clock) {
        this.clock = clock;
    }
    private final AtomicLong idGenerator = new AtomicLong(1);

    /**
     * 创建诊断会话。
     *
     * @param agentId 目标 Arthas Agent 在 Tunnel Server 的标识；为空时按 targetApp 推导
     * @param operator 创建会话的登录用户名，由调用方从登录身份取得
     * @throws IllegalStateException 如果目标实例已有活跃会话
     */
    public DiagnosisSession createSession(String targetApp, String targetHost, int targetPort,
                                          String agentId, String operator) {
        return createSession(targetApp, targetHost, targetPort, agentId, operator, DEFAULT_TIMEOUT_MINUTES);
    }

    /**
     * 创建诊断会话，并指定超时时间。
     *
     * @param timeoutMinutes 超时时间（分钟），0 到 {@link #MAX_TIMEOUT_MINUTES}
     * @throws IllegalArgumentException 超时时间超出范围
     */
    public DiagnosisSession createSession(String targetApp, String targetHost, int targetPort,
                                          String agentId, String operator, int timeoutMinutes) {
        if (timeoutMinutes < 0 || timeoutMinutes > MAX_TIMEOUT_MINUTES) {
            throw new IllegalArgumentException(
                    "超时时间必须是 0 到 " + MAX_TIMEOUT_MINUTES + " 分钟: " + timeoutMinutes);
        }
        // 检查并发限制
        String targetKey = targetHost + ":" + targetPort;
        boolean hasActive = sessions.values().stream()
                .anyMatch(s -> (s.targetHost() + ":" + s.targetPort()).equals(targetKey)
                        && s.status() == SessionStatus.ACTIVE);
        if (hasActive) {
            throw new IllegalStateException("目标实例已有活跃诊断会话: " + targetKey);
        }

        String resolvedAgentId = (agentId != null && !agentId.isBlank())
                ? agentId
                : (targetApp != null && !targetApp.isBlank() ? targetApp : targetHost);

        long id = idGenerator.getAndIncrement();
        DiagnosisSession session = new DiagnosisSession(
                id, targetApp, targetHost, targetPort, resolvedAgentId, operator,
                SessionStatus.ACTIVE, clock.instant(), null, timeoutMinutes);
        sessions.put(id, session);

        log.info("session_created id={} target={}:{} agentId={} operator={}",
                id, targetHost, targetPort, resolvedAgentId, operator);
        return session;
    }

    /**
     * 关闭会话。
     */
    public DiagnosisSession closeSession(Long sessionId) {
        DiagnosisSession session = sessions.get(sessionId);
        if (session == null) {
            throw new IllegalArgumentException("会话不存在: " + sessionId);
        }
        if (session.status() != SessionStatus.ACTIVE) {
            throw new IllegalStateException("会话已关闭: " + sessionId);
        }

        DiagnosisSession closed = new DiagnosisSession(
                session.id(), session.targetApp(), session.targetHost(), session.targetPort(),
                session.agentId(), session.operator(), SessionStatus.CLOSED, session.createdAt(),
                clock.instant(), session.timeoutMinutes());
        sessions.put(sessionId, closed);

        log.info("session_closed id={} durationMs={}", sessionId,
                Duration.between(session.createdAt(), clock.instant()).toMillis());
        return closed;
    }

    /**
     * 获取会话。
     */
    public Optional<DiagnosisSession> getSession(Long sessionId) {
        return Optional.ofNullable(sessions.get(sessionId));
    }

    /**
     * 获取所有会话。
     */
    public List<DiagnosisSession> getAllSessions() {
        return new ArrayList<>(sessions.values());
    }

    /**
     * 定时清理超时会话。间隔远小于默认超时（30 分钟），保证超时后很快被关闭。
     */
    @Scheduled(fixedDelayString = "${magicops.diagnosis.session-cleanup-ms:60000}",
            initialDelayString = "${magicops.diagnosis.session-cleanup-ms:60000}")
    public void sweepExpiredSessions() {
        cleanupExpiredSessions();
    }

    /**
     * 会话是否已超过自己的超时时间。判定口径与 {@link #cleanupExpiredSessions()} 相同。
     */
    public boolean isExpired(DiagnosisSession session) {
        return session.status() == SessionStatus.ACTIVE && expired(session);
    }

    /**
     * 把已超时的活跃会话置为 TIMEOUT，返回处理数量。
     */
    public int cleanupExpiredSessions() {
        int count = 0;
        for (DiagnosisSession session : sessions.values()) {
            if (expired(session)) {
                DiagnosisSession timedOut = new DiagnosisSession(
                        session.id(), session.targetApp(), session.targetHost(), session.targetPort(),
                        session.agentId(), session.operator(), SessionStatus.TIMEOUT, session.createdAt(),
                        clock.instant(), session.timeoutMinutes());
                sessions.put(session.id(), timedOut);
                count++;
                log.info("session_timeout id={}", session.id());
            }
        }
        return count;
    }

    /** 活跃会话是否已超过超时时间。 */
    private boolean expired(DiagnosisSession session) {
        return session.status() == SessionStatus.ACTIVE
                && Duration.between(session.createdAt(), clock.instant()).toMinutes()
                >= session.timeoutMinutes();
    }
}
