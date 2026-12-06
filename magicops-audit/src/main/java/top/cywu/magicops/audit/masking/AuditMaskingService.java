package top.cywu.magicops.audit.masking;

import org.springframework.stereotype.Service;
import top.cywu.magicops.core.masking.SensitiveDataMasker;

import java.util.Map;

/**
 * 审计脱敏服务。对敏感数据进行遮蔽后再写入审计存储。
 *
 * <p>规则只有一份，在 {@link SensitiveDataMasker}：按字段名整值遮蔽（凭据、患者姓名、地址、医保卡号、
 * 就诊卡号），按文本模式遮蔽身份证号、手机号、连接串里的密码和 {@code token=...} 一类凭据。
 * details 里的嵌套 Map 和 List 逐层处理。
 */
@Service
public class AuditMaskingService {

    /**
     * 对文本进行脱敏。
     */
    public String mask(String text) {
        return SensitiveDataMasker.maskText(text);
    }

    /**
     * 对 details 做脱敏，返回新的 Map，不修改入参。
     */
    public Map<String, Object> maskDetails(Map<String, Object> details) {
        return SensitiveDataMasker.maskDetails(details);
    }
}
