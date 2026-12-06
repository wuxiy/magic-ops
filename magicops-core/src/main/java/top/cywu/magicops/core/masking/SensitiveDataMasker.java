package top.cywu.magicops.core.masking;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 敏感数据脱敏。{@code security-and-governance.md}“敏感数据脱敏”列出的类别在这里落实，
 * 审计落库、Runtime 响应、脚本脱敏函数和诊断输出共用这一份规则，不再各写一套。
 *
 * <p>两类规则：
 * <ul>
 *   <li>按字段名整值遮蔽（{@link #isSensitiveKey(String)}）：凭据类，以及患者身份类——患者姓名、地址、
 *       医保卡号、就诊卡号。后四类没有可靠的号码格式（各地卡号长短不一），只能按字段名识别；
 *       字段名匹配忽略大小写、下划线和连字符。</li>
 *   <li>按文本模式部分遮蔽（{@link #maskText(String)}）：身份证号、手机号、连接串里的密码、
 *       文本里的 {@code token=...} 一类凭据。</li>
 * </ul>
 *
 * <p>不带字段名的姓名和地址（夹在自由文本里）无法可靠识别，不在遮蔽范围内；调用方不要把这类原文写进审计或日志。
 */
public final class SensitiveDataMasker {

    /** 整值遮蔽后的替换文本。 */
    public static final String MASK = "***";

    // ---- 文本模式 ----
    private static final Pattern ID_CARD = Pattern.compile("(?<!\\d)(\\d{6})\\d{8}(\\d{4})(?!\\d)");
    private static final Pattern PHONE = Pattern.compile("(?<!\\d)(\\d{3})\\d{4}(\\d{4})(?!\\d)");
    private static final Pattern URL_PASSWORD = Pattern.compile("password=[^&;\\s]*", Pattern.CASE_INSENSITIVE);
    // 凭据的 key=value 写法；值终止于空白、逗号、分号或右括号。& 不在终止符里：
    // URL 查询串的 password=xxx 后面跟的是 &next=...，遮蔽到 & 为止会吞掉下一个参数
    private static final Pattern KEY_VALUE_SECRET = Pattern.compile(
            "(?i)(password|passwd|pwd|token|secret|apikey|api_key|private_key|credential|authorization)\\s*[=:]\\s*[^\\s,;\\]&]*");

    // ---- 字段名 ----
    /** 凭据类字段名的片段。 */
    private static final List<String> CREDENTIAL_PARTS = List.of(
            "password", "passwd", "token", "secret", "privatekey", "apikey", "credential", "authorization");
    /** 患者姓名类字段：主体词加“名字”，或列表里的完整字段名（归一化之后）。 */
    private static final List<String> PERSON_SUBJECTS = List.of(
            "patient", "insurant", "insured", "person", "customer", "患者", "参保人", "被保险人", "业主", "住户");
    private static final List<String> PERSON_NAMES = List.of("name", "姓名");
    private static final List<String> PATIENT_NAME_KEYS = List.of("患者姓名", "病人姓名", "参保人姓名");
    /** 医保卡号、就诊卡号类字段名（归一化之后，按包含判断）。 */
    private static final List<String> MEDICAL_INSURANCE_KEYS = List.of(
            "medicalinsurance", "insurancecard", "insuranceno", "医保", "医疗保险号");
    private static final List<String> MEDICAL_CARD_KEYS = List.of(
            "medicalcard", "visitcard", "patientcard", "cliniccard", "healthcard", "就诊卡", "就诊号", "病历号");
    /** 地址字段；按词判断，避免 recipient 里的 ip、api 之类的子串造成误判。 */
    private static final List<String> ADDRESS_TOKENS = List.of("address", "addr");
    private static final List<String> NOT_POSTAL_TOKENS = List.of(
            "ip", "mac", "url", "uri", "api", "endpoint", "server", "host", "service");
    private static final Pattern CAMEL_BOUNDARY = Pattern.compile("(?<=[a-z0-9])(?=[A-Z])|([A-Z]+)(?=[A-Z][a-z])");

    private SensitiveDataMasker() {
    }

    /**
     * 字段名是否需要整值遮蔽。
     */
    public static boolean isSensitiveKey(String key) {
        if (key == null || key.isBlank()) {
            return false;
        }
        String normalized = normalize(key);
        for (String part : CREDENTIAL_PARTS) {
            if (normalized.contains(part)) {
                return true;
            }
        }
        if (containsAny(normalized, PATIENT_NAME_KEYS)) {
            return true;
        }
        if (containsAny(normalized, MEDICAL_INSURANCE_KEYS) || containsAny(normalized, MEDICAL_CARD_KEYS)) {
            return true;
        }
        // 患者姓名：主体词加 name/姓名，如 inpatientName、患者姓名；单独的 name 不算
        for (String subject : PERSON_SUBJECTS) {
            for (String name : PERSON_NAMES) {
                if (normalized.contains(subject) && normalized.endsWith(name)) {
                    return true;
                }
            }
        }
        if (normalized.contains("地址") || normalized.contains("住址")) {
            return !(normalized.contains("请求") || normalized.contains("接口") || normalized.contains("服务"));
        }
        List<String> tokens = tokens(key);
        return containsAny(tokens, ADDRESS_TOKENS) && !containsAny(tokens, NOT_POSTAL_TOKENS);
    }

    /**
     * 按文本模式遮蔽：身份证号、手机号、连接串里的密码、{@code token=...} 一类凭据。空值原样返回。
     */
    public static String maskText(String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        String result = ID_CARD.matcher(text).replaceAll("$1********$2");
        result = PHONE.matcher(result).replaceAll("$1****$2");
        result = URL_PASSWORD.matcher(result).replaceAll("password=" + MASK);
        result = KEY_VALUE_SECRET.matcher(result).replaceAll("$1=" + MASK);
        return result;
    }

    /**
     * 递归遮蔽 JSON 结构：命中字段名的值整值遮蔽，字符串值按文本模式遮蔽，Map 和 List 逐层处理，
     * 其他类型的值原样返回。不修改入参。
     */
    public static Object maskValue(Object value) {
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> masked = new LinkedHashMap<>();
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                String key = String.valueOf(entry.getKey());
                masked.put(key, isSensitiveKey(key) ? MASK : maskValue(entry.getValue()));
            }
            return masked;
        }
        if (value instanceof List<?> list) {
            List<Object> masked = new ArrayList<>(list.size());
            for (Object item : list) {
                masked.add(maskValue(item));
            }
            return masked;
        }
        if (value instanceof String text) {
            return maskText(text);
        }
        return value;
    }

    /**
     * 审计 details 的遮蔽入口；入参为空时返回空。
     */
    public static Map<String, Object> maskDetails(Map<String, Object> details) {
        if (details == null) {
            return null;
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> masked = (Map<String, Object>) maskValue(details);
        return masked;
    }

    /** 去掉下划线、连字符和空白后转小写。 */
    private static String normalize(String key) {
        return key.replaceAll("[_\\-\\s]", "").toLowerCase(Locale.ROOT);
    }

    private static boolean containsAny(String normalized, List<String> parts) {
        for (String part : parts) {
            if (normalized.contains(part)) {
                return true;
            }
        }
        return false;
    }

    /** 词级匹配：任一词等于列表里的一个词条。 */
    private static boolean containsAny(List<String> tokens, List<String> words) {
        for (String token : tokens) {
            for (String word : words) {
                if (token.equals(word)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** 按驼峰边界和非字母数字切成小写的词：ipAddress、ip_address、IP-Address 都得到 [ip, address]。 */
    private static List<String> tokens(String key) {
        List<String> tokens = new ArrayList<>();
        for (String token : CAMEL_BOUNDARY.matcher(key).replaceAll("$1 ").split("[^\\p{L}\\p{N}]+")) {
            if (!token.isBlank()) {
                tokens.add(token.toLowerCase(Locale.ROOT));
            }
        }
        return tokens;
    }
}
