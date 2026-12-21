package daoha.top.domain.security.model.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.ToString;
import com.fasterxml.jackson.annotation.JsonIgnore;
import daoha.top.domain.security.model.valobj.RiskLevelVO;
import java.util.List;
/**
 * @author daohaha
 */

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SecurityScanResultEntity {
    private RiskLevelVO riskLevel;  // 风险等级（值对象）
    private int riskScore;
    private String summary;
    private List<SecurityFindingEntity> findings;
    private boolean blocked;
    private String blockedReason;
    private boolean sanitized;
    /** 仅供网关转发。未改动时为 null，禁止随审计记录或错误消息输出。 */
    @JsonIgnore
    @ToString.Exclude
    private transient String sanitizedBody;
}
