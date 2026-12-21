package daoha.top.api;

import daoha.top.api.dto.SecurityBuiltinRuleDTO;
import daoha.top.api.dto.SecurityCustomRuleDTO;
import daoha.top.api.dto.SecurityFindingDTO;

import daoha.top.api.dto.SecuritySettingsDTO;
import java.util.Map;
import java.util.List;

/**
 * @author daohaha
 */
public interface ISecurityService {

    SecuritySettingsDTO settings();
    SecuritySettingsDTO saveSettings(SecuritySettingsDTO value);
    Map<String, Long> summary();

    // ==================== 内置规则 ====================

    /** 获取所有内置规则 */
    List<SecurityBuiltinRuleDTO> listBuiltinRules();

    /** 更新内置规则（启用/禁用、severity） */
    boolean updateBuiltinRule(String id, Integer enabled, String severity);

    // ==================== 自定义规则 ====================

    /** 获取所有自定义规则 */
    List<SecurityCustomRuleDTO> listCustomRules();

    /** 创建自定义规则 */
    SecurityCustomRuleDTO createCustomRule(SecurityCustomRuleDTO rule);

    /** 更新自定义规则 */
    boolean updateCustomRule(String id, SecurityCustomRuleDTO rule);

    /** 删除自定义规则 */
    boolean deleteCustomRule(String id);

    // ==================== 安全发现 ====================

    /** 获取所有安全发现（带分页） */
    List<SecurityFindingDTO> listFindings(int page, int size);

    /** 获取安全发现总数 */
    int countFindings();

    /** 获取日志的安全审计发现 */
    List<SecurityFindingDTO> getFindingsByLogId(String logId);
}
