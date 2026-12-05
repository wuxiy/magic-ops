package top.cywu.magicops.runtime;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.boot.Banner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 切片 40：prod 必填凭据的启动检查。
 *
 * <p>覆盖关闭标准：prod 下缺少 DB_PASSWORD 或 RUNTIME_PASSWORD 时在连接数据库之前启动失败，
 * 错误信息指明变量名；两者齐全时放行；非 prod 不检查。
 */
class ProdRequiredSecretsTest {

    /** application-prod.yml 中的写法 */
    private static final String AS_IN_YML_DATASOURCE = "${DB_PASSWORD}";
    private static final String AS_IN_YML_BASIC = "${RUNTIME_PASSWORD}";

    private final ProdRequiredSecrets postProcessor = new ProdRequiredSecrets();

    /** 只含测试传入的属性：去掉系统属性和环境变量，结果不依赖运行机器。 */
    private static StandardEnvironment environment(Map<String, Object> properties) {
        StandardEnvironment env = new StandardEnvironment();
        env.getPropertySources().remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
        env.getPropertySources().remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
        env.getPropertySources().addFirst(new MapPropertySource("test", properties));
        return env;
    }

    private static Map<String, Object> prodWithBothPasswords() {
        return new HashMap<>(Map.of(
                "spring.profiles.active", "prod",
                ProdRequiredSecrets.DATASOURCE_PASSWORD, AS_IN_YML_DATASOURCE,
                ProdRequiredSecrets.BASIC_PASSWORD, AS_IN_YML_BASIC,
                "DB_PASSWORD", "provided-db",
                "RUNTIME_PASSWORD", "provided-basic"));
    }

    /** 加载真实的 application-prod.yml，再叠加测试传入的属性。 */
    private static StandardEnvironment prodYmlEnvironment(Map<String, Object> overrides) throws IOException {
        StandardEnvironment env = environment(overrides);
        List<PropertySource<?>> yml = new YamlPropertySourceLoader()
                .load("application-prod", new ClassPathResource("application-prod.yml"));
        yml.forEach(source -> env.getPropertySources().addLast(source));
        return env;
    }

    /** 沿异常链查找消息：启动失败时异常可能被包装。 */
    private static boolean mentions(Throwable error, String text) {
        for (Throwable t = error; t != null; t = t.getCause()) {
            if (t.getMessage() != null && t.getMessage().contains(text)) {
                return true;
            }
        }
        return false;
    }

    @Test
    void prod_withoutDbPassword_failsFast() {
        Map<String, Object> properties = prodWithBothPasswords();
        properties.remove("DB_PASSWORD");
        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> postProcessor.postProcessEnvironment(environment(properties), null));
        assertTrue(ex.getMessage().contains("DB_PASSWORD"), "错误信息应指明变量名: " + ex.getMessage());
    }

    @Test
    void prod_withoutRuntimePassword_failsFast() {
        Map<String, Object> properties = prodWithBothPasswords();
        properties.remove("RUNTIME_PASSWORD");
        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> postProcessor.postProcessEnvironment(environment(properties), null));
        assertTrue(ex.getMessage().contains("RUNTIME_PASSWORD"), "错误信息应指明变量名: " + ex.getMessage());
    }

    @Test
    void prod_withBothPasswords_passes() {
        assertDoesNotThrow(() -> postProcessor.postProcessEnvironment(environment(prodWithBothPasswords()), null));
    }

    @Test
    void prod_withBlankRuntimePassword_failsFast() {
        Map<String, Object> properties = prodWithBothPasswords();
        properties.put("RUNTIME_PASSWORD", "");
        assertThrows(IllegalStateException.class,
                () -> postProcessor.postProcessEnvironment(environment(properties), null));
    }

    @Test
    void nonProd_doesNotCheck() {
        Map<String, Object> dev = new HashMap<>(prodWithBothPasswords());
        dev.put("spring.profiles.active", "dev");
        dev.remove("DB_PASSWORD");
        dev.remove("RUNTIME_PASSWORD");
        assertDoesNotThrow(() -> postProcessor.postProcessEnvironment(environment(dev), null));
    }

    @Test
    void prodYml_withoutDbPassword_failsFast() throws IOException {
        // yml 里如果被加回默认值，这里就不会再失败
        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> postProcessor.postProcessEnvironment(prodYmlEnvironment(Map.of(
                        "spring.profiles.active", "prod",
                        "RUNTIME_PASSWORD", "provided-basic")), null));
        assertTrue(ex.getMessage().contains("DB_PASSWORD"), "错误信息应指明变量名: " + ex.getMessage());
    }

    @Test
    void prodYml_withoutRuntimePassword_failsFast() throws IOException {
        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> postProcessor.postProcessEnvironment(prodYmlEnvironment(Map.of(
                        "spring.profiles.active", "prod",
                        "DB_PASSWORD", "provided-db")), null));
        assertTrue(ex.getMessage().contains("RUNTIME_PASSWORD"), "错误信息应指明变量名: " + ex.getMessage());
    }

    @Test
    void prodYml_withBothPasswords_passes() throws IOException {
        assertDoesNotThrow(() -> postProcessor.postProcessEnvironment(prodYmlEnvironment(Map.of(
                "spring.profiles.active", "prod",
                "DB_PASSWORD", "provided-db",
                "RUNTIME_PASSWORD", "provided-basic")), null));
    }

    @Test
    void prod_withUnresolvablePlaceholderInLenientEnvironment_failsFast() {
        // Environment 可以被配置为保留无法解析的占位符；此时 "${RUNTIME_PASSWORD}" 不是密码，仍按未提供处理
        Map<String, Object> properties = prodWithBothPasswords();
        properties.remove("RUNTIME_PASSWORD");
        StandardEnvironment lenient = environment(properties);
        lenient.setIgnoreUnresolvableNestedPlaceholders(true);
        assertThrows(IllegalStateException.class,
                () -> postProcessor.postProcessEnvironment(lenient, null));
    }

    @Test
    void applicationStartup_prodWithoutDbPassword_failsBeforeConnectingToDatabase() {
        // 两个用例同时证明 spring.factories 的注册生效：没有注册时不会在连接数据库之前失败
        assertStartupFailsBeforeDatabase("--DB_PASSWORD=", "--RUNTIME_PASSWORD=provided-by-override",
                "生产环境必须提供 DB_PASSWORD");
    }

    @Test
    void applicationStartup_prodWithoutRuntimePassword_failsBeforeConnectingToDatabase() {
        assertStartupFailsBeforeDatabase("--DB_PASSWORD=provided-by-override", "--RUNTIME_PASSWORD=",
                "生产环境必须提供 RUNTIME_PASSWORD");
    }

    private static void assertStartupFailsBeforeDatabase(String dbPasswordArg, String runtimePasswordArg,
                                                         String expectedMessage) {
        Logger startupLogger = (Logger) LoggerFactory.getLogger(SpringApplication.class);
        Level previous = startupLogger.getLevel();
        startupLogger.setLevel(Level.OFF); // 启动失败会以 ERROR 打印整段堆栈，测试输出里不需要
        try {
            SpringApplication app = new SpringApplication(RuntimeApplication.class);
            app.setLogStartupInfo(false);
            app.setBannerMode(Banner.Mode.OFF);
            IllegalStateException ex = assertThrows(IllegalStateException.class, () -> app.run(
                    // 用命令行参数提供或置空，结果不依赖运行机器的环境变量；数据源指向一个不可达端口
                    "--spring.profiles.active=prod",
                    "--spring.datasource.url=jdbc:postgresql://127.0.0.1:1/magicops",
                    dbPasswordArg, runtimePasswordArg));
            assertTrue(mentions(ex, expectedMessage), "应在连接数据库之前失败: " + ex.getMessage());
        } finally {
            startupLogger.setLevel(previous);
        }
    }
}
