package daoha.top.infrastructure.dao.po;

import java.math.BigDecimal;
import lombok.Data;
/**
 * @author daohaha
 */

@Data
public class ApiKeyPO {
    private String id;
    private String name;
    private String key;
    private Integer status;
    private String allowedModels;   // JSON string
    private String allowedChannels; // JSON string
    private Long quotaLimit;
    private Long quotaUsed;
    private BigDecimal budgetLimitUsd;
    private BigDecimal spentUsd;
    private Integer rateLimit;   // 速率限制(次/分钟, 0或NULL=不限)
    private String expiresAt;
    private String createdAt;
    private String updatedAt;
}
