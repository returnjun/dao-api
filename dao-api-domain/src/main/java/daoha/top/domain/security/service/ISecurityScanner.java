package daoha.top.domain.security.service;

import daoha.top.domain.security.model.entity.SecurityBuiltinRuleEntity;
import daoha.top.domain.security.model.entity.SecurityCustomRuleEntity;
import daoha.top.domain.security.model.entity.SecurityScanResultEntity;
import daoha.top.domain.security.model.valobj.SecuritySettings;

import java.util.List;

/**
 * @author daohaha
 */
public interface ISecurityScanner {
    SecurityScanResultEntity scan(String body, String phase, SecuritySettings settings);

    SecurityScanResultEntity scan(String body, String phase, SecuritySettings settings,
                                  List<SecurityBuiltinRuleEntity> builtin, List<SecurityCustomRuleEntity> custom);

    List<SecurityBuiltinRuleEntity> builtinRules();

    /** 单独用于已开启内容记录的日志。与转发策略和内置规则开关无关。 */
    String sanitizeForLog(String body, List<SecurityCustomRuleEntity> custom);
}
