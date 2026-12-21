package daoha.top.api;

import daoha.top.api.dto.DashboardStatsDTO;
import daoha.top.api.dto.GuestModelDTO;
import daoha.top.api.dto.RequestLogDTO;

import java.util.List;

/**
 * @author daohaha
 */
public interface IDashboardService {

    /** 仪表盘汇总统计 */
    DashboardStatsDTO dashboard();
    List<GuestModelDTO> guestModels();

    /** 分页查询日志（支持关键词检索） */
    List<RequestLogDTO> logs(String apiKeyId, String channelId, String model, String riskLevel,
                             String startTime, String endTime, String keyword,
                             Integer page, Integer size, Integer limit);

    /** 查询单条日志 */
    RequestLogDTO getLog(String id, boolean includeContent);

    /** 删除单条日志 */
    boolean deleteLog(String id);

    /** 清空全部日志 */
    boolean deleteAllLogs();
}
