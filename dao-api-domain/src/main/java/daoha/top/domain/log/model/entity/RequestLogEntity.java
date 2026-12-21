package daoha.top.domain.log.model.entity;

import daoha.top.domain.gateway.model.valobj.ChannelAttempt;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
/**
 * @author daohaha
 */

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RequestLogEntity {
    private String id;
    private Long seq;
    private String apiKeyId;
    private String apiKeyName;
    private String channelId;
    private String channelName;
    private String model;
    private String upstreamModel;
    private String mode;
    private String protocolType;
    private Boolean stream;
    private Boolean retry;
    private Integer statusCode;
    private Long promptTokens;
    private Long completionTokens;
    private Long totalTokens;
    private Long durationMs;
    private String riskLevel;
    private Integer riskScore;
    private String riskSummary;
    private String securityAction;
    private Boolean sanitized;
    private String blockedReason;
    private String clientIp;
    private String errorMessage;
    private String requestBody;
    private String responseChoices;
    private String traceId;
    private String createdAt;
    /** 逐次渠道调用，仅写入与单条详情使用。 */
    private List<ChannelAttempt> attempts;
}
