package top.cywu.magicops.console;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Console 安全配置。双模式认证：
 *
 * <ul>
 *   <li>API 链（/api/**）：HTTP Basic + Session Cookie，支持 API 客户端和浏览器共用</li>
 *   <li>SPA 链（/console/**, /diagnosis/**）：静态资源放行</li>
 *   <li>其他链：HTTP Basic</li>
 * </ul>
 */
@Configuration
@EnableMethodSecurity
public class SecurityConfig {

    /**
     * SPA 静态资源链匹配模式：Portal、Console、Diagnosis 静态文件和 magic-api 编辑器。
     * {@link top.cywu.magicops.console.pipeline.RateLimitFilter} 对命中该链的请求不限流、不计数，
     * 两处共用同一常量以免模式漂移。
     */
    public static final String[] SPA_STATIC_CHAIN_PATTERNS = {
            "/", "/favicon.ico", "/portal/**", "/console/**", "/diagnosis/**", "/magic/**"
    };

    /**
     * SPA 静态资源链：放行 Portal、Console、Diagnosis 静态文件和 magic-api 编辑器。
     * magic-api 编辑器的认证由 SsoAuthorizationInterceptor 通过 SecurityContext 处理。
     */
    @Bean
    @Order(1)
    public SecurityFilterChain spaFilterChain(HttpSecurity http) throws Exception {
        http
            .securityMatcher(SPA_STATIC_CHAIN_PATTERNS)
            .csrf(csrf -> csrf.disable())
            .authorizeHttpRequests(auth -> auth
                .anyRequest().permitAll()
            );
        return http.build();
    }

    /**
     * API 链：支持 HTTP Basic（API 客户端）+ Session（浏览器）。
     */
    @Bean
    @Order(2)
    public SecurityFilterChain apiFilterChain(HttpSecurity http) throws Exception {
        http
            .csrf(csrf -> csrf.disable())
            .authorizeHttpRequests(auth -> auth
                .requestMatchers("/actuator/health", "/actuator/info", "/actuator/prometheus").permitAll()
                .requestMatchers("/h2-console/**").permitAll()
                .requestMatchers("/api/login").permitAll()
                .anyRequest().authenticated()
            )
            .headers(headers -> headers.frameOptions(frame -> frame.sameOrigin()))
            .httpBasic(basic -> {})
            .formLogin(form -> form.disable());
        return http.build();
    }

    @Bean
    public AuthenticationManager authenticationManager(
            AuthenticationConfiguration authenticationConfiguration) throws Exception {
        return authenticationConfiguration.getAuthenticationManager();
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }
}
