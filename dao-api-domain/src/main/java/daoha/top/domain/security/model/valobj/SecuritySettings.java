package daoha.top.domain.security.model.valobj;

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
public class SecuritySettings {
    private boolean enabled;
    private String mode;           // "audit", "warn", "redact", "block"
    private boolean scanUnicode;
    private boolean scanTools;
    private boolean scanNetwork;
    private boolean scanResponse;
    private boolean redactSecrets;
    private boolean blockOnCritical;
}
