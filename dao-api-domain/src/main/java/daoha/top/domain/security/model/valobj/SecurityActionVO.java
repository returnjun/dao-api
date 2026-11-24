package daoha.top.domain.security.model.valobj;

import lombok.AllArgsConstructor;
import lombok.Getter;
/**
 * @author daohaha
 */

@Getter
@AllArgsConstructor
public enum SecurityActionVO {
    ALLOW("Allow"),
    WARN("Warn"),
    REDACT("Redact"),
    BLOCK("Block");

    private final String value;
}
