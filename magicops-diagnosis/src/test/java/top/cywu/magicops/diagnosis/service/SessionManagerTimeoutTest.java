package top.cywu.magicops.diagnosis.service;

import org.junit.jupiter.api.Test;
import top.cywu.magicops.diagnosis.model.DiagnosisSession;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;

/** 切片 42（B5）：诊断会话超时自动关闭。默认 30 分钟，定时清理与就地判定口径一致。 */
class SessionManagerTimeoutTest {

    private final MutableClock clock = new MutableClock();
    private final SessionManager sessionManager = new SessionManager(clock);

    @Test
    void newSession_isNotExpired_withDefaultTimeoutOf30Minutes() {
        DiagnosisSession session = sessionManager.createSession("app", "10.0.0.1", 8080, null, "alice");

        assertEquals(30, session.timeoutMinutes());
        assertFalse(sessionManager.isExpired(session));
        clock.advance(Duration.ofMinutes(29).plusSeconds(59));
        assertFalse(sessionManager.isExpired(session));
    }

    @Test
    void zeroTimeout_expiresImmediately_soShortLivedSessionsCanBeRequested() {
        DiagnosisSession session = sessionManager.createSession("app", "10.0.0.9", 8080, null, "alice", 0);

        assertTrue(sessionManager.isExpired(session));
        assertEquals(1, sessionManager.cleanupExpiredSessions());
    }

    @Test
    void sessionAtTimeout_isExpired() {
        DiagnosisSession session = sessionManager.createSession("app", "10.0.0.1", 8080, null, "alice");

        clock.advance(Duration.ofMinutes(30));

        assertTrue(sessionManager.isExpired(session));
    }

    @Test
    void cleanup_closesExpiredSessionsAsTimeout() {
        DiagnosisSession expired = sessionManager.createSession("app-1", "10.0.0.1", 8080, null, "alice");
        clock.advance(Duration.ofMinutes(31));
        DiagnosisSession fresh = sessionManager.createSession("app-2", "10.0.0.2", 8080, null, "bob");

        assertEquals(1, sessionManager.cleanupExpiredSessions());

        DiagnosisSession timedOut = sessionManager.getSession(expired.id()).orElseThrow();
        assertEquals(DiagnosisSession.SessionStatus.TIMEOUT, timedOut.status());
        assertNotNull(timedOut.closedAt(), "超时会话记录关闭时间");
        assertEquals("alice", timedOut.operator(), "超时不改变操作人");
        assertEquals(DiagnosisSession.SessionStatus.ACTIVE, sessionManager.getSession(fresh.id()).orElseThrow().status());
    }

    @Test
    void scheduledSweep_closesExpiredSessions_andFreesTheTarget() {
        DiagnosisSession session = sessionManager.createSession("app", "10.0.0.1", 8080, null, "alice");
        clock.advance(Duration.ofMinutes(30));

        sessionManager.sweepExpiredSessions();

        assertEquals(DiagnosisSession.SessionStatus.TIMEOUT, sessionManager.getSession(session.id()).orElseThrow().status());
        // 同一目标在旧会话超时后可以重新建会话
        assertDoesNotThrow(() -> sessionManager.createSession("app", "10.0.0.1", 8080, null, "bob"));
    }

    @Test
    void manuallyClosedSession_isNeverTreatedAsExpiredOrSwept() {
        DiagnosisSession session = sessionManager.createSession("app", "10.0.0.1", 8080, null, "alice");
        sessionManager.closeSession(session.id());
        clock.advance(Duration.ofHours(2));

        assertFalse(sessionManager.isExpired(sessionManager.getSession(session.id()).orElseThrow()));
        assertEquals(0, sessionManager.cleanupExpiredSessions());
        assertEquals(DiagnosisSession.SessionStatus.CLOSED, sessionManager.getSession(session.id()).orElseThrow().status());
    }
}
