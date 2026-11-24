package daoha.top.api.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
/**
 * @author daohaha
 */

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentChatRequestDTO {
    private String agentId;
    private String sessionId;
    private String userId;
    private String message;
}
