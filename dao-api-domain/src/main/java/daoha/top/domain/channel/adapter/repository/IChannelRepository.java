package daoha.top.domain.channel.adapter.repository;

import daoha.top.domain.channel.model.entity.ApiKeyEntity;
import daoha.top.domain.channel.model.entity.ApiKeyStatsEntity;
import daoha.top.domain.channel.model.entity.ChannelApiKeyEntity;
import daoha.top.domain.channel.model.entity.ChannelEntity;
import daoha.top.domain.channel.model.entity.ChannelStatsEntity;
import java.util.List;

/**
 * 渠道聚合仓储端口：渠道 CRUD、客户端 API Key 管理、使用统计，以及渠道多 Key 池。
 * 调度器（Dispatcher）与 Key 轮换逻辑均依赖本接口读取可用渠道与 Key。
 *
 * @author daohaha
 */
public interface IChannelRepository {
    List<ChannelEntity> getAllChannels();
    ChannelEntity getChannel(String id);
    /** 仅返回启用状态（status=1）的渠道，是路由计划候选池的来源 */
    List<ChannelEntity> getEnabledChannels();
    /** 权限目录与缓存准入仅需渠道 ID、状态、模型、别名及配置更新时间。 */
    default List<ChannelEntity> getEnabledModelConfigurations() {
        return getEnabledChannels();
    }
    ChannelEntity createChannel(ChannelEntity channel);
    boolean updateChannel(ChannelEntity channel);
    boolean deleteChannel(String id);
    /** 回写渠道连通性测试结果（lastTestOk），供管理台展示健康状态 */
    boolean updateTestResult(String id, boolean ok);
    // ApiKey
    List<ApiKeyEntity> getAllApiKeys();
    ApiKeyEntity getApiKey(String id);
    ApiKeyEntity getApiKeyByKey(String key);
    ApiKeyEntity createApiKey(ApiKeyEntity apiKey);
    boolean updateApiKey(ApiKeyEntity apiKey);
    boolean deleteApiKey(String id);
    boolean incrementQuotaUsed(String id, long delta);

    // ==================== Stats ====================

    /** 切换渠道启用/禁用状态 */
    boolean toggleChannelStatus(String id, Integer status);

    /** 渠道使用统计 */
    List<ChannelStatsEntity> getChannelStats();

    /** API Key 使用统计 */
    List<ApiKeyStatsEntity> getApiKeyStats();

    // ==================== 渠道多 Key 池 ====================

    /** 渠道 Key 池全量列表 */
    List<ChannelApiKeyEntity> listChannelKeys(String channelId);

    /** 渠道启用的 Key 列表（status=1） */
    List<ChannelApiKeyEntity> getEnabledChannelKeys(String channelId);

    /** 按 ID 获取渠道 Key */
    ChannelApiKeyEntity getChannelKey(String id);

    /** 新增渠道 Key */
    ChannelApiKeyEntity createChannelKey(ChannelApiKeyEntity channelKey);

    /** 更新渠道 Key */
    boolean updateChannelKey(ChannelApiKeyEntity channelKey);

    /** 删除渠道 Key */
    boolean deleteChannelKey(String id);
}
