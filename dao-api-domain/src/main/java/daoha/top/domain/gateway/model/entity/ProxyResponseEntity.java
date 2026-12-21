package daoha.top.domain.gateway.model.entity;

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
public class ProxyResponseEntity {
    private int statusCode;
    private String body;
    private boolean success;
    private String errorMessage;
    /** 经过适配器白名单过滤的诊断信息，不包含上游错误原文。 */
    private String errorCode;
    private String parameter;
    private String requestId;
    private long promptTokens;
    private long completionTokens;
    private long totalTokens;
    private long durationMs;
    private String channelId;
    private String channelName;
    private String upstreamModel;
    private boolean retry;
}
