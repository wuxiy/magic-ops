package top.cywu.magicops.runtime;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.Profiles;
import org.springframework.util.PropertyPlaceholderHelper;

/**
 * 生产环境必填凭据的启动检查（切片 40）。
 *
 * <p>prod profile 下数据库密码和 Basic 认证密码必须显式提供，否则启动失败。
 *
 * <p>不用 {@code ${VAR:?提示}} 这种必填写法：Spring Framework 6.1 把冒号后的内容一律当作默认值，
 * 变量缺失时不会报错。切片 32 为 {@code RUNTIME_PASSWORD} 写的这种占位符不生效，
 * 变量缺失时 Basic 认证密码会变成仓库里公开的字符串。{@code application-prod.yml} 里因此不带默认值，
 * 由本类检查属性实际生效的值。
 *
 * <p>检查发生在 Environment 准备完成后、容器创建之前，先于任何数据库连接。
 * 非 prod profile 不做检查。
 */
public class ProdRequiredSecrets implements EnvironmentPostProcessor, Ordered {

    static final String PROD_PROFILE = "prod";
    static final String DATASOURCE_PASSWORD = "spring.datasource.password";
    static final String BASIC_PASSWORD = "spring.security.user.password";

    /** 无法解析的占位符视为未提供，因此不忽略。 */
    private static final PropertyPlaceholderHelper STRICT_PLACEHOLDERS =
            new PropertyPlaceholderHelper("${", "}", ":", false);

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        if (!environment.acceptsProfiles(Profiles.of(PROD_PROFILE))) {
            return;
        }
        requireNonBlank(environment, DATASOURCE_PASSWORD, "DB_PASSWORD");
        requireNonBlank(environment, BASIC_PASSWORD, "RUNTIME_PASSWORD");
    }

    @Override
    public int getOrder() {
        return Ordered.LOWEST_PRECEDENCE;
    }

    static void requireNonBlank(ConfigurableEnvironment environment, String property, String variable) {
        String value = null;
        try {
            String raw = environment.getProperty(property);
            // 不依赖 Environment 是否严格解析嵌套占位符：这里按“不忽略”再解析一次
            if (raw != null) {
                value = STRICT_PLACEHOLDERS.replacePlaceholders(raw, key -> environment.getProperty(key));
            }
        } catch (IllegalArgumentException e) {
            // 占位符无法解析，按未提供处理
        }
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("生产环境必须提供 " + variable);
        }
    }
}
