package daoha.top.cases.dashboard;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import daoha.top.api.IDashboardService;
import daoha.top.api.dto.DashboardStatsDTO;
import daoha.top.api.dto.GuestModelDTO;
import daoha.top.domain.channel.service.IDispatcher;
import daoha.top.domain.stats.model.valobj.ModelTestSample;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import daoha.top.api.dto.RequestLogDTO;
import daoha.top.domain.log.adapter.repository.ILogRepository;
import daoha.top.domain.log.model.entity.LogStatsEntity;
import daoha.top.domain.log.model.entity.RequestLogEntity;
import daoha.top.domain.stats.adapter.repository.IStatsRepository;

import java.util.List;
import java.util.ArrayList;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * 仪表盘应用服务。
 * <p>
 * 编排日志/统计仓储，完成 DTO 转换，避免 trigger 层直接依赖 domain repository。
 *
 * @author daohaha
 */
@Slf4j
@Service
public class DashboardServiceCase implements IDashboardService {

    private final ILogRepository logRepository;
    private final IStatsRepository statsRepository;
    private final IDispatcher dispatcher;

    public DashboardServiceCase(ILogRepository logRepository,
                                IStatsRepository statsRepository, IDispatcher dispatcher) {
        this.logRepository = logRepository;
        this.statsRepository = statsRepository;
        this.dispatcher = dispatcher;
    }

    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<GuestModelDTO> guestModels() {
        var remaining = new TreeSet<>(dispatcher.listModels(null));
        var catalog = new ArrayList<GuestModelDTO>(remaining.size());
        if (remaining.isEmpty()) return catalog;
        for (ModelTestSample sample : statsRepository.getLatestModelTests()) {
            if (!remaining.remove(sample.model())) continue;
            Integer status = sample.statusCode();
            Boolean success = status == null ? null : status >= 200 && status < 300;
            catalog.add(new GuestModelDTO(sample.model(),
                    new GuestModelDTO.LastTest(sample.testedAt(), sample.durationMs(), success)));
        }
        remaining.forEach(name -> catalog.add(new GuestModelDTO(name, null)));
        return catalog;
    }

    @Override
    public DashboardStatsDTO dashboard() {
        LogStatsEntity stats = statsRepository.getDashboardStats();
        int healthScore = calculateHealthScore(stats);
        return DashboardStatsDTO.builder()
                .totalRequests(stats.getTotalRequests())
                .totalTokens(stats.getTotalTokens())
                .totalErrors(stats.getTotalErrors())
                .avgDurationMs(stats.getAvgDurationMs())
                .activeChannels(stats.getActiveChannels())
                .activeApiKeys(stats.getActiveApiKeys())
                .successfulRequests(stats.getSuccessfulRequests())
                .streamRequests(stats.getStreamRequests())
                .timedRequests(stats.getTimedRequests())
                .totalChannels(stats.getTotalChannels())
                .modelCount(stats.getModelCount())
                .recentRequests(stats.getRecentRequests().stream()
                        .map(row -> new DashboardStatsDTO.RecentRequest(row.model(), row.channelName(),
                                row.statusCode(), row.durationMs(), row.totalTokens(), row.createdAt()))
                        .toList())
                .healthScore(healthScore)
                .healthBadge(healthScore >= 90 ? "excellent"
                        : healthScore >= 70 ? "good"
                        : healthScore >= 50 ? "warning" : "critical")
                .build();
    }

    @Override
    public List<RequestLogDTO> logs(String apiKeyId, String channelId, String model, String riskLevel,
                                    String startTime, String endTime, String keyword,
                                    Integer page, Integer size, Integer limit) {
        if (limit != null) {
            size = limit;
            if (page == null || page == 1) {
                page = 1;
            }
        }
        if (page == null) page = 1;
        if (size == null) size = 20;
        int offset = (page - 1) * size;

        List<RequestLogEntity> logs;
        if (keyword != null && !keyword.isEmpty()) {
            logs = logRepository.searchLogs(offset, size, keyword, null, null, model, startTime, endTime, null);
        } else {
            logs = logRepository.queryLogs(offset, size, apiKeyId, channelId, model, riskLevel, startTime, endTime);
        }
        return logs.stream().map(this::toDTO).collect(Collectors.toList());
    }

    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public RequestLogDTO getLog(String id, boolean includeContent) {
        return toDTO(logRepository.getLogById(id, includeContent));
    }

    @Override
    public boolean deleteLog(String id) {
        return logRepository.deleteLog(id);
    }

    @Override
    public boolean deleteAllLogs() {
        return logRepository.deleteAllLogs();
    }

    private RequestLogDTO toDTO(RequestLogEntity entity) {
        if (entity == null) return null;
        return RequestLogDTO.builder()
                .id(entity.getId())
                .seq(entity.getSeq())
                .apiKeyId(entity.getApiKeyId())
                .apiKeyName(entity.getApiKeyName())
                .channelId(entity.getChannelId())
                .channelName(entity.getChannelName())
                .model(entity.getModel())
                .upstreamModel(entity.getUpstreamModel())
                .mode(entity.getMode())
                .protocolType(entity.getProtocolType())
                .statusCode(entity.getStatusCode())
                .promptTokens(entity.getPromptTokens())
                .completionTokens(entity.getCompletionTokens())
                .totalTokens(entity.getTotalTokens())
                .durationMs(entity.getDurationMs())
                .errorMessage(entity.getErrorMessage())
                .isStream(entity.getStream())
                .isRetry(entity.getRetry())
                .riskLevel(entity.getRiskLevel())
                .riskScore(entity.getRiskScore())
                .riskSummary(entity.getRiskSummary())
                .securityAction(entity.getSecurityAction())
                .sanitized(entity.getSanitized())
                .blockedReason(entity.getBlockedReason())
                .traceId(entity.getTraceId())
                .requestBody(entity.getRequestBody())
                .responseChoices(entity.getResponseChoices())
                .createdAt(entity.getCreatedAt())
                .attempts(entity.getAttempts() == null ? null : entity.getAttempts().stream()
                        .map(a -> new RequestLogDTO.Attempt(a.sequence(), a.channelId(), a.channelName(),
                                a.upstreamModel(), a.protocol(), a.stream(), a.statusCode(), a.errorCode(),
                                a.parameter(), a.requestId(), a.durationMs(), a.retryable(), a.switched(),
                                a.outputStarted(), a.adjustments()))
                        .toList())
                .build();
    }

    private int calculateHealthScore(LogStatsEntity stats) {
        if (stats.getTotalRequests() == 0) return 100;
        double errorRate = (double) stats.getTotalErrors() / stats.getTotalRequests();
        int score = (int) (100 - errorRate * 100);
        if (stats.getActiveChannels() == 0) score -= 20;
        return Math.max(0, Math.min(100, score));
    }
}
