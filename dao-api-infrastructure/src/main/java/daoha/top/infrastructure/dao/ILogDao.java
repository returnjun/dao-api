package daoha.top.infrastructure.dao;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import daoha.top.infrastructure.dao.po.RequestLogPO;
import daoha.top.domain.gateway.model.valobj.ChannelAttempt;
import daoha.top.domain.log.model.entity.LogStatsEntity;
import daoha.top.domain.stats.model.valobj.RecentRequest;
import daoha.top.domain.stats.model.valobj.ModelTestSample;
import daoha.top.domain.stats.model.valobj.ChannelModelTestSample;

import java.util.List;
import java.util.Map;
/**
 * @author daohaha
 */

@Mapper
public interface ILogDao {
    int insertLog(RequestLogPO log);

    boolean hasAttemptTable();

    int insertAttempts(@Param("id") String id, @Param("attempts") List<ChannelAttempt> attempts);

    List<ChannelAttempt> getAttempts(@Param("id") String id);

    RequestLogPO getLogById(@Param("id") String id, @Param("includeContent") boolean includeContent);

    List<RequestLogPO> queryLogs(@Param("offset") int offset,
                                 @Param("limit") int limit,
                                 @Param("apiKeyId") String apiKeyId,
                                 @Param("channelId") String channelId,
                                 @Param("model") String model,
                                 @Param("riskLevel") String riskLevel,
                                 @Param("startTime") String startTime,
                                 @Param("endTime") String endTime);

    int countLogs(@Param("apiKeyId") String apiKeyId,
                  @Param("channelId") String channelId,
                  @Param("model") String model,
                  @Param("riskLevel") String riskLevel,
                  @Param("startTime") String startTime,
                  @Param("endTime") String endTime);

    Map<String, Object> getLogStats();

    LogStatsEntity getDashboardStats();

    List<RecentRequest> getRecentActivity(@Param("limit") int limit);

    List<ModelTestSample> getLatestModelTests();

    List<ChannelModelTestSample> getLatestChannelTests(@Param("withAttempts") boolean withAttempts);

    /** 高级日志搜索 */
    List<RequestLogPO> searchLogs(@Param("offset") int offset,
                                  @Param("limit") int limit,
                                  @Param("keyword") String keyword,
                                  @Param("apiKeyName") String apiKeyName,
                                  @Param("channelName") String channelName,
                                  @Param("model") String model,
                                  @Param("dateFrom") String dateFrom,
                                  @Param("dateTo") String dateTo,
                                  @Param("traceId") String traceId);

    /** 高级日志搜索计数 */
    int countSearchLogs(@Param("keyword") String keyword,
                        @Param("apiKeyName") String apiKeyName,
                        @Param("channelName") String channelName,
                        @Param("model") String model,
                        @Param("dateFrom") String dateFrom,
                        @Param("dateTo") String dateTo,
                        @Param("traceId") String traceId);

    /** 删除单条日志 */
    int deleteLog(@Param("id") String id);

    /** 清空所有日志 */
    int deleteAllLogs();
}
