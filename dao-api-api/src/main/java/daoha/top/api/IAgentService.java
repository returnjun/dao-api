package daoha.top.api;

import daoha.top.api.dto.AgentChatRequestDTO;
import daoha.top.api.dto.AgentChatResponseDTO;
import daoha.top.api.dto.AgentConfigDTO;

import java.util.List;

/**
 * @author daohaha
 */
public interface IAgentService {
    List<AgentConfigDTO> listAgents();
    AgentConfigDTO getAgent(String id);
    AgentConfigDTO createAgent(AgentConfigDTO agent);
    boolean updateAgent(AgentConfigDTO agent);
    boolean deleteAgent(String id);
    String createSession(String agentId, String userId);
    AgentChatResponseDTO chat(AgentChatRequestDTO request);
}
