package daoha.top.domain.agent.service;

import daoha.top.domain.agent.model.entity.AgentConfigEntity;
import daoha.top.domain.agent.model.entity.AgentRegisterEntity;

import java.util.List;

/**
 * @author daohaha
 */
public interface IAgentArmoryService {
    AgentRegisterEntity assemble(String agentId);
    AgentRegisterEntity assemble(AgentConfigEntity config);
    AgentRegisterEntity getRegistered(String agentId);
    void unregister(String agentId);
    List<AgentRegisterEntity> listRegistered();
}
