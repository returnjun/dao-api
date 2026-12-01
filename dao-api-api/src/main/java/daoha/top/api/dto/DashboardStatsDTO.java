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
public class DashboardStatsDTO {
    private long totalRequests;
    private long totalTokens;
    private long totalErrors;
    private double avgDurationMs;
    private int activeChannels;
    private int activeApiKeys;
    private int healthScore;
    private String healthBadge;
    private long successfulRequests;
    private long streamRequests;
    private long timedRequests;
    private int totalChannels;
    private int modelCount;
    private List<RecentRequest> recentRequests;

    public record RecentRequest(String model, String channelName, Integer statusCode,
                                Long durationMs, Long totalTokens, String createdAt) {
    }
}
