package daoha.top.api;

import daoha.top.api.dto.ChannelDTO;
import daoha.top.api.dto.ApiKeyDTO;
import daoha.top.api.dto.ApiKeyStatsDTO;
import daoha.top.api.dto.ChannelApiKeyDTO;
import daoha.top.api.dto.ChannelImportResultDTO;
import daoha.top.api.dto.ChannelStatsDTO;
import daoha.top.api.dto.TestChannelResultDTO;
import java.util.List;

/**
 * 渠道管理应用服务接口（面向管理台）：渠道与客户端 Key 的 CRUD、
 * 多 Key 池维护、连通性探测及配置导入导出。
 *
 * @author daohaha
 */
public interface IChannelService {
    List<ChannelDTO> listChannels();
    ChannelDTO getChannel(String id);
    ChannelDTO createChannel(ChannelDTO channel);
    boolean updateChannel(ChannelDTO channel);
    boolean deleteChannel(String id);
    TestChannelResultDTO testChannel(String id);
    List<ApiKeyDTO> listApiKeys();
    ApiKeyDTO getApiKey(String id);
    ApiKeyDTO createApiKey(ApiKeyDTO apiKey);
    boolean updateApiKey(ApiKeyDTO apiKey);
    boolean deleteApiKey(String id);

    // ==================== Stats ====================

    /** 切换渠道启用/禁用状态 */
    boolean toggleChannelStatus(String id, Integer status);

    /** 渠道使用统计 */
    List<ChannelStatsDTO> getChannelStats();

    /** API Key 使用统计 */
    List<ApiKeyStatsDTO> getApiKeyStats();

    // ==================== 渠道多 Key 池 ====================

    /** 渠道 Key 池列表 */
    List<ChannelApiKeyDTO> listChannelKeys(String channelId);

    /** 新增渠道 Key */
    ChannelApiKeyDTO createChannelKey(ChannelApiKeyDTO dto);

    /** 更新渠道 Key（权重/启停/换 Key） */
    boolean updateChannelKey(ChannelApiKeyDTO dto);

    /** 删除渠道 Key */
    boolean deleteChannelKey(String id);

    // ==================== 健康探测 ====================

    /** 全量探测：测试所有启用渠道并回写结果 */
    List<TestChannelResultDTO> probeAllChannels();

    // ==================== 导入导出 ====================

    /** 导出全部渠道配置（Key 已掩码） */
    List<Object> exportChannels();

    /** 导入渠道配置（掩码 Key 自动识别：已存在渠道保留原 Key，新渠道跳过 Key 并给出警告） */
    ChannelImportResultDTO importChannels(List<Object> channels);
}
