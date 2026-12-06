package top.cywu.magicops.diagnosis.service;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import top.cywu.magicops.core.masking.SensitiveDataMasker;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * 诊断输出脱敏服务。对 Arthas 诊断输出中的敏感信息进行遮蔽。
 *
 * <p>号码和凭据的规则与审计、Runtime 响应共用 {@link SensitiveDataMasker}：密码、token、
 * 连接串里的密码、手机号、身份证号。
 *
 * <p>类名、包名的遮蔽可配置（{@code magicops.diagnosis.masking.class-patterns}，逗号分隔的正则）：
 * 堆栈和 {@code watch}、{@code trace} 的输出里会带业务类名，医院可以按需要把敏感的包或类遮住。
 * 没有配置时不遮蔽类名。配置的正则不合法时启动失败，避免悄悄不生效。
 */
@Service
public class OutputMaskingService {

    private final List<Pattern> classPatterns;

    public OutputMaskingService() {
        this(new String[0]);
    }

    @Autowired
    public OutputMaskingService(@Value(
            "${magicops.diagnosis.masking.class-patterns:}") String... classPatterns) {
        this.classPatterns = compile(classPatterns);
    }

    private static List<Pattern> compile(String[] classPatterns) {
        List<Pattern> compiled = new ArrayList<>();
        if (classPatterns == null) {
            return compiled;
        }
        for (String regex : classPatterns) {
            if (regex == null || regex.isBlank()) {
                continue;
            }
            try {
                compiled.add(Pattern.compile(regex.trim()));
            } catch (PatternSyntaxException e) {
                throw new IllegalStateException("magicops.diagnosis.masking.class-patterns 里的正则不合法: " + regex, e);
            }
        }
        return compiled;
    }

    /**
     * 对诊断输出文本进行脱敏。
     */
    public String mask(String output) {
        if (output == null || output.isBlank()) return output;

        String result = SensitiveDataMasker.maskText(output);
        for (Pattern pattern : classPatterns) {
            result = pattern.matcher(result).replaceAll(SensitiveDataMasker.MASK);
        }
        return result;
    }
}
