package top.cywu.magicops.core.masking;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 切片 45（C1）：敏感数据脱敏的唯一一份规则。覆盖 security-and-governance.md“至少脱敏”的全部类别，
 * 以及容易误伤的字段名。
 */
class SensitiveDataMaskerTest {

    private static void sensitive(String... keys) {
        for (String key : keys) {
            assertTrue(SensitiveDataMasker.isSensitiveKey(key), "应整值遮蔽: " + key);
        }
    }

    private static void ordinary(String... keys) {
        for (String key : keys) {
            assertFalse(SensitiveDataMasker.isSensitiveKey(key), "不应遮蔽: " + key);
        }
    }

    // ---- 字段名：凭据 ----

    @Test
    void credentialKeys_areMasked() {
        sensitive("password", "PASSWORD", "user_password", "userPassword", "dbPassword", "token", "accessToken",
                "refresh_token", "secret", "clientSecret", "apiKey", "api_key", "privateKey", "private_key",
                "Authorization", "credential", "credentials");
        ordinary(null, "", "   ");
    }

    @Test
    void platformFieldNames_areNotTouched() {
        ordinary("scriptId", "keyId", "signAlg", "name", "displayName", "appName", "tableName", "status", "operator",
                "runtimeUrl", "username", "userName", "fullName");
    }

    // ---- 字段名：患者身份 ----

    @Test
    void patientNameKeys_areMasked_butPlainNameIsNot() {
        sensitive("patientName", "patient_name", "PatientName", "inpatientName", "outpatient_name",
                "insurantName", "personName", "customerName", "患者姓名", "病人姓名", "参保人姓名");
        ordinary("name", "Name", "doctorName", "appName", "医院名称", "projectName");
    }

    @Test
    void medicalInsuranceCardKeys_areMasked() {
        sensitive("medicalInsuranceNo", "medical_insurance_card_no", "medicalInsurance", "insuranceCardNo",
                "insuranceCard", "insuranceNo", "医保卡号", "医疗保险号");
    }

    @Test
    void medicalCardKeys_areMasked() {
        sensitive("medicalCardNo", "medical_card_no", "visitCardNo", "visitCard", "patientCardNo", "patientCard",
                "clinicCard", "healthCardNo", "就诊卡号", "就诊卡", "就诊号", "病历号");
    }

    @Test
    void postalAddressKeys_areMasked() {
        sensitive("address", "Address", "homeAddress", "home_address", "HOME-ADDRESS", "patientAddress",
                "recipientAddress", "emailAddress", "addressLine1", "地址", "家庭住址");
    }

    @Test
    void networkAndEndpointAddresses_areNotMasked() {
        ordinary("ipAddress", "IPAddress", "ip_address", "macAddress", "MACAddress", "apiAddress", "serverAddress",
                "serviceAddress", "service_address", "urlAddress", "endpointAddress", "hostAddress", "请求地址",
                "接口地址", "服务地址", "runtimeUrl");
    }

    // ---- 文本模式 ----

    @Test
    void textPatterns_maskIdCardPhoneUrlPasswordAndKeyValueSecrets() {
        assertEquals("138****1234", SensitiveDataMasker.maskText("13812341234"));
        assertEquals("110101********1234", SensitiveDataMasker.maskText("110101199001011234"));
        String url = "jdbc:postgresql://localhost/db?user=admin&password={{SECRET_zj5qqsfy}}&ssl=true";
        assertEquals("jdbc:postgresql://localhost/db?user=admin&password=***&ssl=true", SensitiveDataMasker.maskText(url));
        assertEquals("password=***", SensitiveDataMasker.maskText("password=hunter2"));
        assertEquals("token=***", SensitiveDataMasker.maskText("token: abc.def.ghi"), "凭据的 key=value 写法统一成 key=***");
        assertEquals("Authorization=*** abc123", SensitiveDataMasker.maskText("Authorization: Bearer abc123"),
                "值的终止符里没有空格，遮蔽到值本身为止");
        assertEquals("PWD=***", SensitiveDataMasker.maskText("PWD= x1"), "原 key 的大小写保留");
    }

    @Test
    void textPatterns_leaveOrdinaryTextAlone() {
        assertEquals("SELECT 1", SensitiveDataMasker.maskText("SELECT 1"));
        assertEquals("thread -n 5", SensitiveDataMasker.maskText("thread -n 5"));
        assertEquals("2026-12-06T00:00:00Z", SensitiveDataMasker.maskText("2026-12-06T00:00:00Z"));
        assertEquals("", SensitiveDataMasker.maskText(""));
        assertNull(SensitiveDataMasker.maskText(null));
    }

    // ---- 递归结构 ----

    @Test
    void maskValue_walksNestedMapsAndLists_withoutMutatingInput() {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", 7);
        row.put("patientName", "张三");
        row.put("address", new HashMap<>(Map.of("city", "北京", "postcode", "100000")));
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("rows", new ArrayList<>(List.of(row)));
        root.put("token", "t-1");
        root.put("note", "联系方式 13812341234");
        root.put("count", 2);
        root.put("ok", true);

        @SuppressWarnings("unchecked")
        Map<String, Object> masked = (Map<String, Object>) SensitiveDataMasker.maskValue(root);

        assertEquals(2, masked.get("count"));
        assertEquals(true, masked.get("ok"));
        assertEquals("***", masked.get("token"));
        assertEquals("联系方式 138****1234", masked.get("note"));
        @SuppressWarnings("unchecked")
        Map<String, Object> maskedRow = (Map<String, Object>) ((List<?>) masked.get("rows")).get(0);
        assertEquals(7, maskedRow.get("id"));
        assertEquals("***", maskedRow.get("patientName"));
        assertEquals("***", maskedRow.get("address"), "命中字段名时整值遮蔽，即使值是嵌套对象");

        assertEquals("张三", row.get("patientName"), "入参不被修改");
        assertEquals("t-1", root.get("token"));
    }

    @Test
    void nestedStringValues_areMaskedByFieldNameAndPattern() {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("patient", Map.of("patientName", "李四", "medicalCardNo", "MZ20260001", "age", 33));
        details.put("sql", "select * from t where phone = '13812341234'");

        @SuppressWarnings("unchecked")
        Map<String, Object> masked = SensitiveDataMasker.maskDetails(details);
        @SuppressWarnings("unchecked")
        Map<String, Object> patient = (Map<String, Object>) masked.get("patient");

        assertEquals("***", patient.get("patientName"));
        assertEquals("***", patient.get("medicalCardNo"));
        assertEquals(33, patient.get("age"));
        assertEquals("select * from t where phone = '138****1234'", masked.get("sql"));
    }

    @Test
    void maskDetails_nullReturnsNull() {
        assertNull(SensitiveDataMasker.maskDetails(null));
    }
}
