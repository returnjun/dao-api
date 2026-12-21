package daoha.top.infrastructure.dao;

import daoha.top.domain.security.model.valobj.SecuritySettings;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import daoha.top.infrastructure.dao.po.SecurityFindingPO;
import daoha.top.infrastructure.dao.po.SecurityBuiltinRulePO;
import daoha.top.infrastructure.dao.po.SecurityCustomRulePO;

import java.util.List;
import java.util.Map;
/**
 * @author daohaha
 */

@Mapper
public interface ISecurityDao {
    void initializePolicy(SecuritySettings defaults);
    SecuritySettings readPolicy();
    int savePolicy(SecuritySettings settings);
    List<Map<String, Object>> findingSummary();
    int expireContent();

    // Findings
    int insertFindings(@Param("findings") List<SecurityFindingPO> findings);

    List<SecurityFindingPO> getFindingsByLogId(@Param("logId") String logId);

    List<SecurityFindingPO> getAllFindings(@Param("offset") int offset, @Param("limit") int limit);

    int countFindings();

    // Builtin rules
    List<SecurityBuiltinRulePO> getAllBuiltinRules();

    List<SecurityBuiltinRulePO> getEnabledBuiltinRules();

    int insertBuiltinRule(SecurityBuiltinRulePO rule);

    int updateBuiltinRuleToggle(@Param("id") String id, @Param("enabled") Integer enabled);

    int updateBuiltinRule(@Param("id") String id, @Param("enabled") Integer enabled, @Param("severity") String severity);

    // Custom rules
    List<SecurityCustomRulePO> getAllCustomRules();

    int insertCustomRule(SecurityCustomRulePO rule);

    int updateCustomRule(SecurityCustomRulePO rule);

    int deleteCustomRule(@Param("id") String id);
}
