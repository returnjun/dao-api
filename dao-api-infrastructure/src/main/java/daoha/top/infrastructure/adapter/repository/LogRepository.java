package daoha.top.infrastructure.adapter.repository;

import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Repository;
import daoha.top.domain.log.adapter.repository.ILogRepository;
import daoha.top.domain.log.model.entity.LogStatsEntity;
import daoha.top.domain.log.model.entity.RequestLogEntity;
import daoha.top.domain.gateway.model.valobj.ChannelAttempt;
import daoha.top.domain.stats.adapter.repository.IStatsRepository;
import daoha.top.infrastructure.dao.ILogDao;
import daoha.top.infrastructure.dao.po.RequestLogPO;

import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
/**
 * @author daohaha
 */

@Slf4j
@Repository
public class LogRepository implements ILogRepository {

    private final ILogDao logDao;
    private final IStatsRepository statsRepository;
    private volatile boolean attemptTableReady;
    private volatile long checkAfter;

    public LogRepository(ILogDao logDao, IStatsRepository statsRepository) {
        this.logDao = logDao;
        this.statsRepository = statsRepository;
    }

    @Override
    public void insertLog(RequestLogEntity entry) {
        logDao.insertLog(toPO(entry));
        List<ChannelAttempt> attempts = entry.getAttempts();
        if (attempts != null && !attempts.isEmpty() && supportsAttempts()) {
            try {
                logDao.insertAttempts(entry.getId(), attempts.stream().map(LogRepository::toStoredAttempt).toList());
            } catch (DataAccessException error) {
                handleAttemptTableError(error);
            }
        }
    }

    /** 上游字段已在协议解析处按白名单提取，入库时再约束列宽并丢弃含控制字符的字段。 */
    static ChannelAttempt toStoredAttempt(ChannelAttempt a) {
        return new ChannelAttempt(a.sequence(), bounded(a.channelId(), 64), bounded(a.channelName(), 128),
                bounded(a.upstreamModel(), 128), bounded(a.protocol(), 32), a.stream(), a.statusCode(),
                bounded(a.errorCode(), 128), bounded(a.parameter(), 160), bounded(a.requestId(), 160),
                a.durationMs(), a.retryable(), a.switched(), a.outputStarted(), bounded(a.adjustments(), 512));
    }

    private static String bounded(String value, int limit) {
        if (value == null || value.length() > limit || value.regionMatches(true, 0, "sk-", 0, 3)) return null;
        for (int i = 0; i < value.length(); i++) {
            if (Character.isISOControl(value.charAt(i))) return null;
        }
        return value;
    }

    @Override
    public RequestLogEntity getLogById(String id, boolean includeContent) {
        RequestLogPO po = logDao.getLogById(id, includeContent);
        if (po == null) return null;
        RequestLogEntity entry = toEntity(po);
        if (supportsAttempts()) {
            try {
                entry.setAttempts(logDao.getAttempts(id));
            } catch (DataAccessException error) {
                handleAttemptTableError(error);
            }
        }
        return entry;
    }

    /** 旧库升级期间保留主日志和安全发现。新表就绪后正常路径不再查询系统表。 */
    private boolean supportsAttempts() {
        if (attemptTableReady) return true;
        if (System.currentTimeMillis() < checkAfter) return false;
        synchronized (this) {
            if (attemptTableReady) return true;
            if (System.currentTimeMillis() < checkAfter) return false;
            attemptTableReady = logDao.hasAttemptTable();
            if (!attemptTableReady) disableAttemptsTemporarily();
            return attemptTableReady;
        }
    }

    /** MySQL 表仅部分授权或服务运行中撤销表时，不因诊断附表缺失而回滚安全审计。 */
    private void handleAttemptTableError(DataAccessException error) {
        if (error.getMostSpecificCause() instanceof SQLException sql
                && (sql.getErrorCode() == 1142 || sql.getErrorCode() == 1143 || sql.getErrorCode() == 1146)) {
            disableAttemptsTemporarily();
            return;
        }
        throw error;
    }

    private synchronized void disableAttemptsTemporarily() {
        if (System.currentTimeMillis() < checkAfter) return;
        checkAfter = System.currentTimeMillis() + 60_000;
        attemptTableReady = false;
        log.warn("Channel attempt tracing unavailable. Check migration_20261217_request_log_attempts.sql and grants.");
    }

    @Override
    public List<RequestLogEntity> queryLogs(int offset, int limit, String apiKeyId, String channelId,
                                            String model, String riskLevel, String startTime, String endTime) {
        return logDao.queryLogs(offset, limit, apiKeyId, channelId, model, riskLevel, startTime, endTime)
                .stream().map(this::toEntity).collect(Collectors.toList());
    }

    @Override
    public int countLogs(String apiKeyId, String channelId, String model, String riskLevel,
                         String startTime, String endTime) {
        return logDao.countLogs(apiKeyId, channelId, model, riskLevel, startTime, endTime);
    }

    @Override
    public LogStatsEntity getLogStats() {
        Map<String, Object> stats = logDao.getLogStats();
        return mapToStats(stats);
    }

    @Override
    public LogStatsEntity getDashboardStats() {
        return statsRepository.getDashboardStats();
    }

    @Override
    public boolean deleteLog(String id) {
        return logDao.deleteLog(id) > 0;
    }

    @Override
    public boolean deleteAllLogs() {
        return logDao.deleteAllLogs() > 0;
    }

    // ==================== Extended Query ====================

    @Override
    public List<RequestLogEntity> searchLogs(int offset, int limit, String keyword, String apiKeyName,
                                             String channelName, String model, String dateFrom, String dateTo,
                                             String traceId) {
        return logDao.searchLogs(offset, limit, keyword, apiKeyName, channelName, model, dateFrom, dateTo, traceId)
                .stream().map(this::toEntity).collect(Collectors.toList());
    }

    @Override
    public int countSearchLogs(String keyword, String apiKeyName, String channelName, String model,
                               String dateFrom, String dateTo, String traceId) {
        return logDao.countSearchLogs(keyword, apiKeyName, channelName, model, dateFrom, dateTo, traceId);
    }

    // ==================== Conversion ====================

    private RequestLogPO toPO(RequestLogEntity entity) {
        RequestLogPO po = new RequestLogPO();
        po.setId(entity.getId());
        po.setSeq(entity.getSeq());
        po.setApiKeyId(entity.getApiKeyId());
        po.setApiKeyName(entity.getApiKeyName());
        po.setChannelId(entity.getChannelId());
        po.setChannelName(entity.getChannelName());
        po.setModel(entity.getModel());
        po.setUpstreamModel(entity.getUpstreamModel());
        po.setMode(entity.getMode());
        po.setProtocolType(entity.getProtocolType());
        po.setStream(entity.getStream());
        po.setRetry(entity.getRetry());
        po.setStatusCode(entity.getStatusCode());
        po.setPromptTokens(entity.getPromptTokens());
        po.setCompletionTokens(entity.getCompletionTokens());
        po.setTotalTokens(entity.getTotalTokens());
        po.setDurationMs(entity.getDurationMs());
        po.setRiskLevel(entity.getRiskLevel());
        po.setRiskScore(entity.getRiskScore());
        po.setRiskSummary(entity.getRiskSummary());
        po.setSecurityAction(entity.getSecurityAction());
        po.setSanitized(entity.getSanitized());
        po.setBlockedReason(entity.getBlockedReason());
        po.setClientIp(entity.getClientIp());
        po.setErrorMessage(entity.getErrorMessage());
        po.setRequestBody(entity.getRequestBody());
        po.setResponseChoices(entity.getResponseChoices());
        po.setTraceId(entity.getTraceId());
        po.setCreatedAt(entity.getCreatedAt());
        return po;
    }

    private RequestLogEntity toEntity(RequestLogPO po) {
        return RequestLogEntity.builder()
                .id(po.getId())
                .seq(po.getSeq())
                .apiKeyId(po.getApiKeyId())
                .apiKeyName(po.getApiKeyName())
                .channelId(po.getChannelId())
                .channelName(po.getChannelName())
                .model(po.getModel())
                .upstreamModel(po.getUpstreamModel())
                .mode(po.getMode())
                .protocolType(po.getProtocolType())
                .stream(po.getStream())
                .retry(po.getRetry())
                .statusCode(po.getStatusCode())
                .promptTokens(po.getPromptTokens())
                .completionTokens(po.getCompletionTokens())
                .totalTokens(po.getTotalTokens())
                .durationMs(po.getDurationMs())
                .riskLevel(po.getRiskLevel())
                .riskScore(po.getRiskScore())
                .riskSummary(po.getRiskSummary())
                .securityAction(po.getSecurityAction())
                .sanitized(po.getSanitized())
                .blockedReason(po.getBlockedReason())
                .clientIp(po.getClientIp())
                .errorMessage(po.getErrorMessage())
                .requestBody(po.getRequestBody())
                .responseChoices(po.getResponseChoices())
                .traceId(po.getTraceId())
                .createdAt(po.getCreatedAt())
                .build();
    }

    private LogStatsEntity mapToStats(Map<String, Object> map) {
        if (map == null) {
            return LogStatsEntity.builder()
                    .totalRequests(0)
                    .totalTokens(0)
                    .totalErrors(0)
                    .avgDurationMs(0)
                    .activeChannels(0)
                    .activeApiKeys(0)
                    .build();
        }
        return LogStatsEntity.builder()
                .totalRequests(toLong(map.get("totalRequests")))
                .totalTokens(toLong(map.get("totalTokens")))
                .totalErrors(toLong(map.get("totalErrors")))
                .avgDurationMs(toDouble(map.get("avgDurationMs")))
                .activeChannels(toInt(map.get("activeChannels")))
                .activeApiKeys(toInt(map.get("activeApiKeys")))
                .build();
    }

    private long toLong(Object val) {
        if (val == null) return 0;
        if (val instanceof Number) return ((Number) val).longValue();
        return Long.parseLong(val.toString());
    }

    private int toInt(Object val) {
        if (val == null) return 0;
        if (val instanceof Number) return ((Number) val).intValue();
        return Integer.parseInt(val.toString());
    }

    private double toDouble(Object val) {
        if (val == null) return 0;
        if (val instanceof Number) return ((Number) val).doubleValue();
        return Double.parseDouble(val.toString());
    }
}
