package daoha.top.domain.protocol.model.valobj;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * @author daohaha
 */
@Getter
@AllArgsConstructor
public enum ProtocolFormatVO {
    OPENAI("openai"),
    ANTHROPIC("anthropic"),
    RESPONSES("responses");

    private final String value;
}
