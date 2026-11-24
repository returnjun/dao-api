package daoha.top.domain.agent.model.valobj;

import lombok.AllArgsConstructor;
import lombok.Getter;
/**
 * @author daohaha
 */

@Getter
@AllArgsConstructor
public enum AgentTypeVO {
    LLM("llm"),
    SEQUENTIAL("sequential"),
    PARALLEL("parallel"),
    LOOP("loop");

    private final String value;
}
