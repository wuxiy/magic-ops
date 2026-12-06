package top.cywu.magicops.runtime;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Runtime 对外暴露的端点白名单。
 *
 * <p>“生产 Runtime 只读、不提供编辑能力”原先只是文档里的一句话，这里改成断言：
 * 端点集合一旦变化，测试即失败。新增端点必须同时改这里，并补 owner doc 与测试。
 */
@SpringBootTest
class RuntimeEndpointAllowlistTest {

    /**
     * Runtime 的全部端点：接收、查询、下线已签名的发布包，按脚本引用执行，
     * 以及共享模块 magicops-audit 带来的只读审计查询。全部是只读或受控执行，没有编辑类端点。
     */
    private static final Set<String> EXPECTED = Set.of(
            "POST /api/adapter/execute",
            "POST /api/packages",
            "GET /api/packages/active",
            "POST /api/packages/deactivate",
            "POST /api/query",
            "POST /api/repair/dry-run",
            "POST /api/repair/execute",
            "GET /api/audit",
            "GET /api/audit/critical",
            "GET /api/audit/entity/{entityType}/{entityId}",
            "GET /api/audit/event/{eventType}",
            "GET /api/audit/time",
            "GET /api/audit/export",
            "POST /api/packages/rollback");

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping handlerMapping;

    @Test
    void runtimeExposesOnlySignedPackageExecutionEndpoints() {
        Set<String> actual = new TreeSet<>();
        for (RequestMappingInfo mapping : handlerMapping.getHandlerMethods().keySet()) {
            if (mapping.getPathPatternsCondition() == null) {
                continue;
            }
            for (RequestMethod httpMethod : mapping.getMethodsCondition().getMethods()) {
                for (String path : mapping.getPathPatternsCondition().getPatternValues()) {
                    actual.add(httpMethod.name() + " " + path);
                }
            }
        }
        assertEquals(EXPECTED, actual, "Runtime 端点集合发生变化：只允许执行验签通过发布包的端点，不得出现编辑类端点");
    }
}
