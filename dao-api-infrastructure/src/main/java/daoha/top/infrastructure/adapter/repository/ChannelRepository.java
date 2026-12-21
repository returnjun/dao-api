package daoha.top.infrastructure.adapter.repository;

import com.alibaba.fastjson.JSON;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Repository;
import daoha.top.domain.channel.adapter.repository.IChannelRepository;
import daoha.top.domain.channel.adapter.repository.IModelSyncRepository;
import daoha.top.domain.channel.model.valobj.ModelSyncState;
import daoha.top.domain.channel.model.entity.ApiKeyEntity;
import daoha.top.domain.channel.model.entity.ApiKeyStatsEntity;
import daoha.top.domain.channel.model.entity.ChannelApiKeyEntity;
import daoha.top.domain.channel.model.entity.ChannelEntity;
import daoha.top.domain.channel.model.valobj.ChannelTypeVO;
import daoha.top.domain.channel.model.entity.ChannelStatsEntity;
import daoha.top.infrastructure.dao.IApiKeyDao;
import daoha.top.infrastructure.dao.IChannelApiKeyDao;
import daoha.top.infrastructure.dao.IChannelDao;
import daoha.top.infrastructure.dao.po.ApiKeyPO;
import daoha.top.infrastructure.dao.po.ChannelApiKeyPO;
import daoha.top.infrastructure.dao.po.ChannelPO;

import java.time.OffsetDateTime;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Set;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
/**
 * 渠道领域仓储实现，实现领域端口 IChannelRepository。
 * <p>
 * 职责：channels（渠道）与 api_keys（网关侧租户 Key）两张主表的 CRUD，
 * 以及新增的渠道多 Key 池（channel_api_keys）的维护——多 Key 池支持
 * Key 级 weight/status，供路由层在同渠道内做加权轮换。
 * 另提供渠道/Key 的调用统计查询（聚合 SQL 结果转领域实体）。
 * <p>
 * PO <-> Entity 转换中，models/config/model_mapping 等结构化字段以 JSON 字符串落库。
 *
 * @author daohaha
 */

@Slf4j
@Repository
public class ChannelRepository implements IChannelRepository, IModelSyncRepository {

    private final IChannelDao channelDao;
    private final IApiKeyDao apiKeyDao;
    private final IChannelApiKeyDao channelApiKeyDao;
    private final ChannelSecretCipher secrets;

    public ChannelRepository(IChannelDao channelDao, IApiKeyDao apiKeyDao, IChannelApiKeyDao channelApiKeyDao,
                             ChannelSecretCipher secrets) {
        this.channelDao = channelDao;
        this.apiKeyDao = apiKeyDao;
        this.channelApiKeyDao = channelApiKeyDao;
        this.secrets = secrets;
    }

    // ==================== Channel ====================

    @Override
    public List<ChannelEntity> getAllChannels() {
        return channelDao.getAllChannels().stream().map(this::toEntity).collect(Collectors.toList());
    }

    @Override
    public ChannelEntity getChannel(String id) {
        ChannelPO po = channelDao.getChannel(id);
        return po != null ? toEntity(po) : null;
    }

    @Override
    public ChannelEntity lockChannel(String id) {
        ChannelPO po = channelDao.lockChannel(id);
        return po == null ? null : toEntity(po);
    }

    @Override
    public ModelSyncState syncState(String id) {
        String state = channelDao.syncState(id);
        return state == null ? null : JSON.parseObject(state, ModelSyncState.class);
    }

    @Override
    public Set<String> successfulUpstreamModels(String id, long since) {
        String from = Instant.ofEpochMilli(since).atZone(ZoneId.systemDefault())
                .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
        return Set.copyOf(channelDao.successfulUpstreamModels(id, from));
    }

    @Override
    public void saveSync(String id, ModelSyncState state, List<String> models) {
        channelDao.saveSync(id, JSON.toJSONString(state),
                models == null ? null : JSON.toJSONString(models), OffsetDateTime.now().toString());
    }

    @Override
    public List<ChannelEntity> getEnabledChannels() {
        return channelDao.getEnabledChannels().stream().map(this::toEntity).collect(Collectors.toList());
    }

    @Override
    public List<ChannelEntity> getEnabledModelConfigurations() {
        return channelDao.getEnabledModelConfigurations().stream().map(this::toEntity).toList();
    }

    @Override
    public ChannelEntity createChannel(ChannelEntity channel) {
        if (channel.getId() == null || channel.getId().isBlank()) channel.setId(UUID.randomUUID().toString());
        ChannelPO po = toPO(channel);
        if (po.getConfig() == null) po.setConfig("{}");
        channelDao.insertChannel(po);
        channel.setId(po.getId());
        return channel;
    }

    @Override
    public boolean updateChannel(ChannelEntity channel) {
        ChannelPO po = toPO(channel);
        return channelDao.updateChannel(po) > 0;
    }

    @Override
    public boolean deleteChannel(String id) {
        // 级联清理渠道 Key 池
        try { channelApiKeyDao.deleteByChannel(id); } catch (Exception e) {
            log.warn("Failed to cascade delete channel keys for channel {}", id, e);
        }
        return channelDao.deleteChannel(id) > 0;
    }

    @Override
    public boolean updateTestResult(String id, boolean ok) {
        String now = OffsetDateTime.now().toString();
        return channelDao.updateTestResult(id, now, ok ? 1 : 0) > 0;
    }

    // ==================== ApiKey ====================

    @Override
    public List<ApiKeyEntity> getAllApiKeys() {
        return apiKeyDao.getAllApiKeys().stream().map(this::toApiKeyEntity).collect(Collectors.toList());
    }

    @Override
    public ApiKeyEntity getApiKey(String id) {
        ApiKeyPO po = apiKeyDao.getApiKeyById(id);
        return po != null ? toApiKeyEntity(po) : null;
    }

    @Override
    public ApiKeyEntity getApiKeyByKey(String key) {
        ApiKeyPO po = apiKeyDao.getApiKeyByKey(key);
        return po != null ? toApiKeyEntity(po) : null;
    }

    @Override
    public ApiKeyEntity createApiKey(ApiKeyEntity apiKey) {
        ApiKeyPO po = toApiKeyPO(apiKey);
        if (po.getId() == null || po.getId().isEmpty()) {
            po.setId(UUID.randomUUID().toString());
        }
        apiKeyDao.insertApiKey(po);
        return toApiKeyEntity(apiKeyDao.getApiKeyById(po.getId()));
    }

    @Override
    public boolean updateApiKey(ApiKeyEntity apiKey) {
        ApiKeyPO po = toApiKeyPO(apiKey);
        return apiKeyDao.updateApiKey(po) > 0;
    }

    @Override
    public boolean deleteApiKey(String id) {
        return apiKeyDao.deleteApiKey(id) > 0;
    }

    @Override
    public boolean incrementQuotaUsed(String id, long delta) {
        return apiKeyDao.incrementQuotaUsed(id, delta) > 0;
    }

    // ==================== Stats ====================

    @Override
    public boolean toggleChannelStatus(String id, Integer status) {
        return channelDao.toggleStatus(id, status) > 0;
    }

    @Override
    public List<ChannelStatsEntity> getChannelStats() {
        List<Map<String, Object>> rows = channelDao.getChannelStats();
        if (rows == null) return List.of();
        return rows.stream().map(row -> ChannelStatsEntity.builder()
                .channelId((String) row.get("channelId"))
                .channelName((String) row.get("channelName"))
                .totalCalls(toLong(row.get("totalCalls")))
                .successCalls(toLong(row.get("successCalls")))
                .failedCalls(toLong(row.get("failedCalls")))
                .totalTokens(toLong(row.get("totalTokens")))
                .avgDurationMs(toDouble(row.get("avgDurationMs")))
                .build()
        ).collect(Collectors.toList());
    }

    @Override
    public List<ApiKeyStatsEntity> getApiKeyStats() {
        List<Map<String, Object>> rows = channelDao.getApiKeyStats();
        if (rows == null) return List.of();
        return rows.stream().map(row -> ApiKeyStatsEntity.builder()
                .apiKeyId((String) row.get("apiKeyId"))
                .apiKeyName((String) row.get("apiKeyName"))
                .totalCalls(toLong(row.get("totalCalls")))
                .successCalls(toLong(row.get("successCalls")))
                .failedCalls(toLong(row.get("failedCalls")))
                .totalTokens(toLong(row.get("totalTokens")))
                .avgDurationMs(toDouble(row.get("avgDurationMs")))
                .build()
        ).collect(Collectors.toList());
    }

    // ==================== Channel Key Pool ====================

    /**
     * 查询渠道下全部 Key（含停用），管理端多 Key 池列表使用。
     */
    @Override
    public List<ChannelApiKeyEntity> listChannelKeys(String channelId) {
        return channelApiKeyDao.listByChannel(channelId).stream().map(this::toChannelKeyEntity).collect(Collectors.toList());
    }

    /**
     * 查询渠道下已启用的 Key（status=1），加权轮换选取上游 Key 时只从这个子集取。
     */
    @Override
    public List<ChannelApiKeyEntity> getEnabledChannelKeys(String channelId) {
        return channelApiKeyDao.listEnabledByChannel(channelId).stream().map(this::toChannelKeyEntity).collect(Collectors.toList());
    }

    /**
     * 按主键取单个池内 Key。
     */
    @Override
    public ChannelApiKeyEntity getChannelKey(String id) {
        ChannelApiKeyPO po = channelApiKeyDao.getById(id);
        return po != null ? toChannelKeyEntity(po) : null;
    }

    /**
     * 向渠道 Key 池新增一个 Key；未指定 id 时生成 UUID 补齐后回填到入参实体。
     */
    @Override
    public ChannelApiKeyEntity createChannelKey(ChannelApiKeyEntity channelKey) {
        if (channelKey.getId() == null || channelKey.getId().isBlank()) channelKey.setId(UUID.randomUUID().toString());
        ChannelApiKeyPO po = toChannelKeyPO(channelKey);
        channelApiKeyDao.insert(po);
        channelKey.setId(po.getId());
        return channelKey;
    }

    /**
     * 更新池内 Key 的名称/密钥/权重/启停状态。
     */
    @Override
    public boolean updateChannelKey(ChannelApiKeyEntity channelKey) {
        return channelApiKeyDao.update(toChannelKeyPO(channelKey)) > 0;
    }

    /**
     * 从池中删除单个 Key。
     */
    @Override
    public boolean deleteChannelKey(String id) {
        return channelApiKeyDao.delete(id) > 0;
    }

    // ==================== Conversion ====================

    private ChannelEntity toEntity(ChannelPO po) {
        return ChannelEntity.builder()
                .id(po.getId())
                .name(po.getName())
                .type(ChannelTypeVO.fromValue(po.getType()))
                .baseUrl(po.getBaseUrl())
                .apiKey(secrets.open("channel", po.getId(), po.getApiKey()))
                .models(po.getModels() != null ? JSON.parseArray(po.getModels(), String.class) : null)
                .status(po.getStatus())
                .priority(po.getPriority())
                .weight(po.getWeight())
                .config(po.getConfig() != null ? JSON.parseObject(secrets.open("config", po.getId(), po.getConfig())) : null)
                .modelMapping(po.getModelMapping() != null ? JSON.parseObject(po.getModelMapping(), Map.class) : null)
                .lastTestAt(po.getLastTestAt())
                .lastTestOk(po.getLastTestOk())
                .createdAt(po.getCreatedAt())
                .updatedAt(po.getUpdatedAt())
                .build();
    }

    private ChannelPO toPO(ChannelEntity entity) {
        ChannelPO po = new ChannelPO();
        po.setId(entity.getId() != null ? entity.getId() : UUID.randomUUID().toString());
        po.setName(entity.getName());
        po.setType(entity.getType() != null ? entity.getType().getValue() : null);
        po.setBaseUrl(entity.getBaseUrl());
        po.setApiKey(secrets.sealKey("channel", po.getId(), entity.getApiKey()));
        po.setModels(entity.getModels() != null ? JSON.toJSONString(entity.getModels()) : "[]");
        po.setStatus(entity.getStatus());
        po.setPriority(entity.getPriority());
        po.setWeight(entity.getWeight());
        po.setConfig(entity.getConfig() == null ? null :
                secrets.seal("config", po.getId(), JSON.toJSONString(entity.getConfig())));
        po.setModelMapping(entity.getModelMapping() != null ? JSON.toJSONString(entity.getModelMapping()) : "{}");
        po.setLastTestAt(entity.getLastTestAt());
        po.setLastTestOk(entity.getLastTestOk());
        po.setCreatedAt(entity.getCreatedAt() != null ? entity.getCreatedAt() : OffsetDateTime.now().toString());
        po.setUpdatedAt(OffsetDateTime.now().toString());
        return po;
    }

    private ApiKeyEntity toApiKeyEntity(ApiKeyPO po) {
        return ApiKeyEntity.builder()
                .id(po.getId())
                .name(po.getName())
                .key(po.getKey())
                .status(po.getStatus())
                .allowedModels(po.getAllowedModels() != null ? JSON.parseArray(po.getAllowedModels(), String.class) : null)
                .allowedChannels(po.getAllowedChannels() != null ? JSON.parseArray(po.getAllowedChannels(), String.class) : null)
                .quotaLimit(po.getQuotaLimit())
                .quotaUsed(po.getQuotaUsed())
                .budgetLimitUsd(po.getBudgetLimitUsd())
                .spentUsd(po.getSpentUsd())
                .rateLimit(po.getRateLimit())
                .expiresAt(po.getExpiresAt())
                .createdAt(po.getCreatedAt())
                .updatedAt(po.getUpdatedAt())
                .build();
    }

    private ApiKeyPO toApiKeyPO(ApiKeyEntity entity) {
        ApiKeyPO po = new ApiKeyPO();
        po.setId(entity.getId() != null ? entity.getId() : UUID.randomUUID().toString());
        po.setName(entity.getName());
        po.setKey(entity.getKey());
        po.setStatus(entity.getStatus());
        po.setAllowedModels(entity.getAllowedModels() != null ? JSON.toJSONString(entity.getAllowedModels()) : null);
        po.setAllowedChannels(entity.getAllowedChannels() != null ? JSON.toJSONString(entity.getAllowedChannels()) : null);
        po.setQuotaLimit(entity.getQuotaLimit());
        po.setQuotaUsed(entity.getQuotaUsed());
        po.setBudgetLimitUsd(entity.getBudgetLimitUsd());
        po.setRateLimit(entity.getRateLimit());
        po.setExpiresAt(entity.getExpiresAt());
        po.setCreatedAt(entity.getCreatedAt() != null ? entity.getCreatedAt() : OffsetDateTime.now().toString());
        po.setUpdatedAt(OffsetDateTime.now().toString());
        return po;
    }

    private ChannelApiKeyEntity toChannelKeyEntity(ChannelApiKeyPO po) {
        return ChannelApiKeyEntity.builder()
                .id(po.getId())
                .channelId(po.getChannelId())
                .name(po.getName())
                .apiKey(secrets.open("pool", po.getId(), po.getApiKey()))
                .weight(po.getWeight())
                .status(po.getStatus())
                .createdAt(po.getCreatedAt())
                .updatedAt(po.getUpdatedAt())
                .build();
    }

    private ChannelApiKeyPO toChannelKeyPO(ChannelApiKeyEntity entity) {
        ChannelApiKeyPO po = new ChannelApiKeyPO();
        po.setId(entity.getId() != null ? entity.getId() : UUID.randomUUID().toString());
        po.setChannelId(entity.getChannelId());
        po.setName(entity.getName());
        po.setApiKey(secrets.sealKey("pool", po.getId(), entity.getApiKey()));
        po.setWeight(entity.getWeight());
        po.setStatus(entity.getStatus());
        po.setCreatedAt(entity.getCreatedAt() != null ? entity.getCreatedAt() : OffsetDateTime.now().toString());
        po.setUpdatedAt(OffsetDateTime.now().toString());
        return po;
    }

    private long toLong(Object val) {
        if (val == null) return 0;
        if (val instanceof Number) return ((Number) val).longValue();
        return Long.parseLong(val.toString());
    }

    private double toDouble(Object val) {
        if (val == null) return 0;
        if (val instanceof Number) return ((Number) val).doubleValue();
        return Double.parseDouble(val.toString());
    }
}
