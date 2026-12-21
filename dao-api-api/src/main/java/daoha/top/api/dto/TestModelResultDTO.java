package daoha.top.api.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 一次真实模型调用的结果，耗时包含渠道调度与故障切换。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TestModelResultDTO {
    private String model;
    private String type;
    private boolean success;
    private int statusCode;
    private Long durationMs;
    private String channelId;
    private String channelName;
    private String upstreamModel;
    private String message;
    private String traceId;
    private String testedAt;
}
