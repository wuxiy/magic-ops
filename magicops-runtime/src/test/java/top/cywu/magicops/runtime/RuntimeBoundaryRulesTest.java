package top.cywu.magicops.runtime;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import top.cywu.magicops.sign.SigningService;
import top.cywu.magicops.sign.key.KeyProvider;

import java.security.PrivateKey;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

/**
 * Runtime 信任边界的架构规则。
 *
 * <p>这些规则原先分散在多份文档里（“Runtime 只持有公钥验签材料”“不提供编辑能力”
 * “诊断不混入 Runtime 执行路径”），这里改成对字节码的断言。
 */
@AnalyzeClasses(packages = "top.cywu.magicops", importOptions = ImportOption.DoNotIncludeTests.class)
class RuntimeBoundaryRulesTest {

    @ArchTest
    static final ArchRule runtime_never_uses_a_private_key = noClasses()
            .that().resideInAPackage("top.cywu.magicops.runtime..")
            .should().callMethod(KeyProvider.class, "getPrivateKey")
            .orShould().callMethod(KeyProvider.class, "getKeyPair")
            .orShould().callMethod(SigningService.class, "sign", byte[].class, PrivateKey.class)
            .because("Runtime 只持有公钥验签材料，签名私钥只属于 Console");

    @ArchTest
    static final ArchRule runtime_does_not_depend_on_editing_governance_or_diagnosis = noClasses()
            .that().resideInAPackage("top.cywu.magicops.runtime..")
            .should().dependOnClassesThat().resideInAnyPackage(
                    "top.cywu.magicops.console..",
                    "top.cywu.magicops.governance..",
                    "top.cywu.magicops.diagnosis..",
                    "org.ssssssss..")
            .because("Runtime 只执行验签通过的发布包，不提供编辑、审批或诊断能力");
}
