package daoha.top.domain.agent.adapter.repository;

import daoha.top.domain.agent.model.entity.AgentConfigEntity;

import java.util.List;

/**
 * @author daohaha
 */
public interface IAgentRepository {
    List<AgentConfigEntity> getAllAgents();

    AgentConfigEntity getAgentById(String id);

    AgentConfigEntity getAgentByAgentId(String agentId);

    AgentConfigEntity createAgent(AgentConfigEntity agent);

    boolean updateAgent(AgentConfigEntity agent);

    boolean deleteAgent(String id);
}
