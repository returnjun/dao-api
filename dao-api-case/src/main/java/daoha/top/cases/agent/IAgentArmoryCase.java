package daoha.top.cases.agent;

import daoha.top.api.dto.AgentConfigDTO;
import java.util.List;

/**
 * @author daohaha
 */
public interface IAgentArmoryCase {
    List<AgentConfigDTO> queryAgentList();
    AgentConfigDTO queryAgent(String id);
    AgentConfigDTO createAgent(AgentConfigDTO agent);
    boolean updateAgent(AgentConfigDTO agent);
    boolean deleteAgent(String id);
    String createSession(String agentId, String userId);
    Object chat(String agentId, String sessionId, String userId, String message);
}
