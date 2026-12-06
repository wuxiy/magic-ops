package top.cywu.magicops.diagnosis.service;

import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;

import java.util.Optional;

/**
 * 诊断操作人一律取登录身份（切片 42）。会话的操作人、命令审计的 operator 都来自这里，
 * 不接受请求体或消息里自报的身份。
 */
public final class DiagnosisActor {

    private DiagnosisActor() {
    }

    /**
     * 已认证用户的用户名；匿名或未认证时为空。
     */
    public static Optional<String> operator(Authentication auth) {
        if (auth == null || !auth.isAuthenticated() || auth instanceof AnonymousAuthenticationToken) {
            return Optional.empty();
        }
        String name = auth.getName();
        return name == null || name.isBlank() ? Optional.empty() : Optional.of(name);
    }

    /**
     * 是否持有指定权限码。
     */
    public static boolean hasAuthority(Authentication auth, String authority) {
        if (operator(auth).isEmpty()) {
            return false;
        }
        for (GrantedAuthority granted : auth.getAuthorities()) {
            if (authority.equals(granted.getAuthority())) {
                return true;
            }
        }
        return false;
    }
}
