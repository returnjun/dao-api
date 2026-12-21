package daoha.top.api.dto;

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
public class RequestLogDTO {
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
    private Integer statusCode;
    private Long promptTokens;
    private Long completionTokens;
    private Long totalTokens;
    private Long durationMs;
    private String errorMessage;
    private Boolean isStream;
    private Boolean isRetry;
    private String riskLevel;
    private Integer riskScore;
    private String riskSummary;
    private String securityAction;
    private Boolean sanitized;
    private String blockedReason;
    private String traceId;
    private String requestBody;
    private String responseChoices;
    private String createdAt;
    /** 仅在单条请求详情返回。未迁移的实例返回 null，历史日志返回空数组。 */
    private List<Attempt> attempts;

    public record Attempt(int sequence, String channelId, String channelName, String upstreamModel,
                          String protocol, boolean stream, int statusCode, String errorCode,
                          String parameter, String requestId, long durationMs, boolean retryable,
                          boolean switched, boolean outputStarted, String adjustments) {}
}
