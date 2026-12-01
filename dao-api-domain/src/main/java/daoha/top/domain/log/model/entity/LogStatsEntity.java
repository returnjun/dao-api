package daoha.top.domain.log.model.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import daoha.top.domain.stats.model.valobj.RecentRequest;
import java.util.List;
/**
 * @author daohaha
 */

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LogStatsEntity {
    private long totalRequests;
    private long totalTokens;
    private long totalErrors;
    private double avgDurationMs;
    private int activeChannels;
    private int activeApiKeys;
    private long successfulRequests;
    private long streamRequests;
    private long timedRequests;
    private int totalChannels;
    private int modelCount;
    @Builder.Default
    private List<RecentRequest> recentRequests = List.of();
}
