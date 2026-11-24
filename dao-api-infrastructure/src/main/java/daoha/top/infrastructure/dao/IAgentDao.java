package daoha.top.infrastructure.dao;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import daoha.top.infrastructure.dao.po.AgentConfigPO;

import java.util.List;
/**
 * @author daohaha
 */

@Mapper
public interface IAgentDao {
    List<AgentConfigPO> getAllAgents();

    AgentConfigPO getAgentById(@Param("id") String id);

    AgentConfigPO getAgentByAgentId(@Param("agentId") String agentId);

    int insertAgent(AgentConfigPO agent);

    int updateAgent(AgentConfigPO agent);

    int deleteAgent(@Param("id") String id);
}
