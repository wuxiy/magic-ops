package top.cywu.magicops.diagnosis.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** 切片 45（B4）：诊断输出里类名、包名的可配置遮蔽。 */
class OutputMaskingServiceTest {

    private static final String STACK = "at com.hospital.cancer.registry.InnerService.handle(InnerService.java:42)\n"
            + "at com.hospital.billing.FeeService.calc(FeeService.java:10)\n"
            + "ID  NAME   GROUP\n1   main   main\n";

    @Test
    void withoutConfiguration_classNamesAreKept() {
        assertEquals(STACK, new OutputMaskingService().mask(STACK));
        assertEquals(STACK, new OutputMaskingService(" ").mask(STACK));
    }

    @Test
    void configuredPatterns_areReplacedInStackTraces() {
        OutputMaskingService service = new OutputMaskingService("com\\.hospital\\.cancer\\.[A-Za-z0-9_.$]*");

        String masked = service.mask(STACK);

        assertFalse(masked.contains("cancer"), "配置的敏感包被遮蔽: " + masked);
        assertTrue(masked.contains("at ***(InnerService.java:42)"), "匹配到的类名片段被替换: " + masked);
        assertTrue(masked.contains("at com.hospital.billing.FeeService.calc"), "未配置的包保持原样");
        assertTrue(masked.contains("1   main   main"), "表格输出不受影响");
    }

    @Test
    void multiplePatternsApplyInOrder_andBlankEntriesAreIgnored() {
        OutputMaskingService service = new OutputMaskingService(
                "com\\.hospital\\.cancer\\.[A-Za-z0-9_.$]*", " ", ".*Patient.*");

        String masked = service.mask("watch com.hospital.cancer.registry.PatientService get");

        assertFalse(masked.contains("PatientService"));
        assertFalse(masked.contains("cancer"));
    }

    @Test
    void invalidRegex_failsAtStartup() {
        assertThrows(IllegalStateException.class, () -> new OutputMaskingService("com.hospital.["));
    }

    @Test
    void secretsAndNumbersAreStillMasked_alongsideClassPatterns() {
        OutputMaskingService service = new OutputMaskingService("com\\.secret\\..*");

        String masked = service.mask("Connection: password=secret123 phone=13812345678 class=com.secret.A");

        assertEquals("Connection: password=*** phone=138****5678 class=***", masked);
    }

    @Test
    void nullAndBlank_passThrough() {
        assertNull(new OutputMaskingService("x").mask(null));
        assertEquals("", new OutputMaskingService("x").mask(""));
    }
}
