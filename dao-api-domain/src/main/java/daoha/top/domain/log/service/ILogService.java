package daoha.top.domain.log.service;

import daoha.top.domain.log.model.entity.LogStatsEntity;
import daoha.top.domain.log.model.entity.RequestLogEntity;

import java.util.List;

/**
 * @author daohaha
 */
public interface ILogService {
    void recordLog(RequestLogEntity logEntry);
    RequestLogEntity getLog(String id);
    List<RequestLogEntity> queryLogs(int page, int size, String apiKeyId, String channelId,
                                      String model, String riskLevel, String startTime, String endTime);
    int countLogs(String apiKeyId, String channelId, String model, String riskLevel,
                  String startTime, String endTime);
    LogStatsEntity getLogStats();
    LogStatsEntity getDashboardStats();
}
