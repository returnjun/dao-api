package daoha.top.domain.channel.model.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import java.math.BigDecimal;
import java.util.List;
/**
 * @author daohaha
 */

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ApiKeyEntity {
    private String id;
    private String name;
    private String key;
    private Integer status;
    private List<String> allowedModels;
    private List<String> allowedChannels;
    private Long quotaLimit;
    private Long quotaUsed;
    private BigDecimal budgetLimitUsd;
    private BigDecimal spentUsd;
    private Integer rateLimit;   // 速率限制(次/分钟, null或0=不限)
    private String expiresAt;
    private String createdAt;
    private String updatedAt;

    public boolean allowsModel(String model) {
        return allowedModels == null || allowedModels.isEmpty() || allowedModels.contains(model);
    }

    public boolean hasUsdBudget() {
        return budgetLimitUsd != null && budgetLimitUsd.signum() > 0;
    }
}
