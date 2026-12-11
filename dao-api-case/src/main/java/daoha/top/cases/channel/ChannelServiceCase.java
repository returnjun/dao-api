package daoha.top.cases.channel;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import daoha.top.api.dto.*;
import daoha.top.domain.channel.adapter.port.IChannelAdaptor;
import daoha.top.domain.channel.adapter.repository.IChannelRepository;
import daoha.top.domain.channel.model.entity.ApiKeyEntity;
import daoha.top.domain.channel.model.entity.ChannelApiKeyEntity;
import daoha.top.domain.channel.model.entity.ChannelEntity;
import daoha.top.domain.channel.model.valobj.ChannelTypeVO;
import daoha.top.domain.gateway.service.billing.BillingService;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 渠道管理用例（管理面编排）。
 * <p>
 * case 应用层：编排渠道 CRUD、API Key 管理、连通性测试、多 Key 池、
 * 健康探测与导入导出。渠道类型适配器（{@link IChannelAdaptor}）通过 Spring
 * 注入自动构建 type→adaptor 映射，新增渠道类型只需注册新 adaptor，无需改本类。
 * <p>
 * 关键业务规则：
 * <ul>
 *   <li>连通性测试结果持久化到 last_test_at/last_test_ok，供管理台展示健康度；</li>
 *   <li>新建网关密钥时，未提供的密钥值由服务端自动生成。</li>
 *   <li>导出统一掩码 Key、导入按掩码识别保留原值——导出文件可安全流转而
 *       不泄露真实凭证（掩码识别规则与导出格式强耦合，见 {@link #isMaskedKey}）。</li>
 * </ul>
 *
 * @author daohaha
 */
@Slf4j
@Service
public class ChannelServiceCase implements IChannelServiceCase {

    private final IChannelRepository channelRepository;
    // 渠道类型 → 适配器 注册表：构造时从容器收集全部 IChannelAdaptor 实现
    private final Map<String, IChannelAdaptor> adaptorMap;

    public ChannelServiceCase(IChannelRepository channelRepository, List<IChannelAdaptor> adaptors) {
        this.channelRepository = channelRepository;
        this.adaptorMap = adaptors.stream()
                .collect(Collectors.toMap(IChannelAdaptor::getType, Function.identity(), (a, b) -> a, ConcurrentHashMap::new));
    }

    /** 查询全部渠道（含停用）。 */
    @Override
    public List<ChannelDTO> listChannels() {
        return channelRepository.getAllChannels().stream()
                .map(this::toDTO)
                .collect(Collectors.toList());
    }

    /** 按 id 查询渠道；不存在时返回 null。 */
    @Override
    public ChannelDTO getChannel(String id) {
        return toDTO(channelRepository.getChannel(id));
    }

    /** 创建渠道；id 缺省时生成 UUID（调用方通常不传）。 */
    @Override
    public ChannelDTO createChannel(ChannelDTO dto) {
        ChannelEntity entity = toEntity(dto);
        if (entity.getId() == null || entity.getId().isEmpty()) {
            entity.setId(UUID.randomUUID().toString());
        }
        ChannelEntity created = channelRepository.createChannel(entity);
        return toDTO(created);
    }

    /** 全量更新渠道实体。 */
    @Override
    public boolean updateChannel(ChannelDTO dto) {
        return channelRepository.updateChannel(toEntity(dto));
    }

    /** 删除渠道。 */
    @Override
    public boolean deleteChannel(String id) {
        return channelRepository.deleteChannel(id);
    }

    /**
     * 单渠道连通性测试。
     * <p>
     * 校验顺序：渠道存在 → 类型完备 → 有对应适配器，任一不满足直接返回
     * 失败结果（不实测）；通过后按类型选择适配器实测上游，无论成败都
     * 持久化 last_test_ok（探测失败也应更新健康状态，避免显示陈旧信息）。
     */
    @Override
    public TestChannelResultDTO testChannel(String id) {
        ChannelEntity entity = channelRepository.getChannel(id);
        if (entity == null) {
            return TestChannelResultDTO.builder()
                    .channelId(id)
                    .success(false)
                    .message("Channel not found")
                    .durationMs(0)
                    .build();
        }
        if (entity.getType() == null) {
            return TestChannelResultDTO.builder()
                    .channelId(id)
                    .success(false)
                    .message("Channel type is missing")
                    .durationMs(0)
                    .build();
        }

        IChannelAdaptor adaptor = adaptorMap.get(entity.getType().getValue());
        if (adaptor == null) {
            return TestChannelResultDTO.builder()
                    .channelId(id)
                    .success(false)
                    .message("No adaptor for channel type: " + entity.getType().getValue())
                    .durationMs(0)
                    .build();
        }

        long start = System.currentTimeMillis();
        boolean ok;
        String message;
        try {
            ok = adaptor.test(entity);
            message = ok ? "Channel connectivity test passed" : "Upstream returned an error response";
        } catch (Exception e) {
            log.error("Channel test error for [{}]", entity.getName(), e);
            ok = false;
            message = "Test failed: " + e.getMessage();
        }
        long duration = System.currentTimeMillis() - start;

        // 持久化测试结果（last_test_at / last_test_ok）
        try {
            channelRepository.updateTestResult(id, ok);
        } catch (Exception e) {
            log.warn("Failed to persist test result for channel [{}]", entity.getName(), e);
        }

        return TestChannelResultDTO.builder()
                .channelId(id)
                .success(ok)
                .message(message)
                .durationMs(duration)
                .build();
    }

    /** 列出数据面 API Key。 */
    @Override
    public List<ApiKeyDTO> listApiKeys() {
        return channelRepository.getAllApiKeys().stream()
                .map(this::toApiKeyDTO)
                .collect(Collectors.toList());
    }

    /** 按 id 查询数据面 API Key。 */
    @Override
    public ApiKeyDTO getApiKey(String id) {
        return toApiKeyDTO(channelRepository.getApiKey(id));
    }

    /**
     * 创建数据面 API Key，自动补全缺省的 ID 和密钥值。
     */
    @Override
    public ApiKeyDTO createApiKey(ApiKeyDTO dto) {
        if (dto.getName() == null || dto.getName().isBlank()) {
            throw new IllegalArgumentException("请输入密钥名称");
        }
        ApiKeyEntity entity = toApiKeyEntity(dto);
        if (entity.getId() == null || entity.getId().isEmpty()) {
            entity.setId(UUID.randomUUID().toString());
        }
        if (entity.getKey() == null || entity.getKey().isEmpty()) {
            entity.setKey("sk-daoapi-" + UUID.randomUUID().toString().replace("-", ""));
        }
        if (entity.getStatus() == null) entity.setStatus(1);
        if (entity.getQuotaLimit() == null) entity.setQuotaLimit(0L);
        if (entity.getQuotaUsed() == null) entity.setQuotaUsed(0L);
        if (entity.getBudgetLimitUsd() == null) entity.setBudgetLimitUsd(BigDecimal.ZERO);
        ApiKeyEntity created = channelRepository.createApiKey(entity);
        return toApiKeyDTO(created);
    }

    /** 只更新提交的设置，保留并发请求写入的用量和未编辑的权限。 */
    @Override
    public boolean updateApiKey(ApiKeyDTO dto) {
        if (dto.getId() == null || dto.getId().isBlank()) {
            throw new IllegalArgumentException("缺少密钥 ID");
        }
        return channelRepository.updateApiKey(toApiKeyEntity(dto));
    }

    /** 删除数据面 API Key（删除后该 Key 立即 401）。 */
    @Override
    public boolean deleteApiKey(String id) {
        return channelRepository.deleteApiKey(id);
    }

    // ==================== Stats ====================

    /** 启停渠道：status=1 启用、0 停用，影响路由计划与 /v1/models 聚合。 */
    @Override
    public boolean toggleChannelStatus(String id, Integer status) {
        return channelRepository.toggleChannelStatus(id, status);
    }

    /** 渠道维度调用统计（成功/失败/Token/平均耗时），数据来自请求日志聚合。 */
    @Override
    public List<ChannelStatsDTO> getChannelStats() {
        return channelRepository.getChannelStats().stream()
                .map(e -> ChannelStatsDTO.builder()
                        .channelId(e.getChannelId())
                        .channelName(e.getChannelName())
                        .totalCalls(e.getTotalCalls())
                        .successCalls(e.getSuccessCalls())
                        .failedCalls(e.getFailedCalls())
                        .totalTokens(e.getTotalTokens())
                        .avgDurationMs(e.getAvgDurationMs())
                        .build())
                .collect(Collectors.toList());
    }

    /** 数据面 API Key 维度调用统计。 */
    @Override
    public List<ApiKeyStatsDTO> getApiKeyStats() {
        return channelRepository.getApiKeyStats().stream()
                .map(e -> ApiKeyStatsDTO.builder()
                        .apiKeyId(e.getApiKeyId())
                        .apiKeyName(e.getApiKeyName())
                        .totalCalls(e.getTotalCalls())
                        .successCalls(e.getSuccessCalls())
                        .failedCalls(e.getFailedCalls())
                        .totalTokens(e.getTotalTokens())
                        .avgDurationMs(e.getAvgDurationMs())
                        .build())
                .collect(Collectors.toList());
    }

    // ==================== 渠道多 Key 池 ====================

    /** 列出渠道 Key 池（含停用 Key，供管理台编辑）。 */
    @Override
    public List<ChannelApiKeyDTO> listChannelKeys(String channelId) {
        return channelRepository.listChannelKeys(channelId).stream()
                .map(this::toChannelKeyDTO)
                .collect(Collectors.toList());
    }

    /**
     * 向 Key 池新增 Key：channelId 必填（缺省抛 IllegalArgumentException），
     * weight 缺省 1、status 缺省 1（启用）——保证新 Key 即刻参与加权采样。
     */
    @Override
    public ChannelApiKeyDTO createChannelKey(ChannelApiKeyDTO dto) {
        ChannelApiKeyEntity entity = toChannelKeyEntity(dto);
        if (entity.getChannelId() == null || entity.getChannelId().isEmpty()) {
            throw new IllegalArgumentException("channelId is required");
        }
        if (entity.getWeight() == null) entity.setWeight(1);
        if (entity.getStatus() == null) entity.setStatus(1);
        ChannelApiKeyEntity created = channelRepository.createChannelKey(entity);
        return toChannelKeyDTO(created);
    }

    /** 更新 Key 池条目（换 Key 值/调权重/启停）。 */
    @Override
    public boolean updateChannelKey(ChannelApiKeyDTO dto) {
        return channelRepository.updateChannelKey(toChannelKeyEntity(dto));
    }

    /** 从 Key 池移除单个 Key。 */
    @Override
    public boolean deleteChannelKey(String id) {
        return channelRepository.deleteChannelKey(id);
    }

    // ==================== 健康探测 ====================

    /** 批量健康探测：对全部启用渠道逐一复用 {@link #testChannel}（同步串行，规模小可接受），并持久化各渠道结果。 */
    @Override
    public List<TestChannelResultDTO> probeAllChannels() {
        List<TestChannelResultDTO> results = new ArrayList<>();
        for (ChannelEntity channel : channelRepository.getEnabledChannels()) {
            results.add(testChannel(channel.getId()));
        }
        return results;
    }

    // ==================== 导入导出 ====================

    /** Key 掩码：保留前缀与末 4 位，中间以 **** 代替 */
    private static final String MASK_SUFFIX = "****";

    /**
     * 导出全部渠道配置（含 Key 池）。
     * 安全规则：主 Key 与池内 Key 一律掩码（前缀 + **** + 末 4 位），
     * 与 {@link #isMaskedKey} 配合实现"导出即脱敏、导入保原值"的闭环。
     */
    @Override
    public List<Object> exportChannels() {
        List<Object> out = new ArrayList<>();
        for (ChannelEntity channel : channelRepository.getAllChannels()) {
            JSONObject json = new JSONObject(true); // ordered
            json.put("id", channel.getId());
            json.put("name", channel.getName());
            json.put("type", channel.getType() != null ? channel.getType().getValue() : null);
            json.put("baseUrl", channel.getBaseUrl());
            json.put("apiKey", maskKey(channel.getApiKey()));
            json.put("models", channel.getModels());
            json.put("status", channel.getStatus());
            json.put("priority", channel.getPriority());
            json.put("weight", channel.getWeight());
            json.put("config", channel.getConfig());
            json.put("modelMapping", channel.getModelMapping());
            // Key 池（掩码导出）
            List<Map<String, Object>> keyPool = new ArrayList<>();
            for (ChannelApiKeyEntity key : channelRepository.listChannelKeys(channel.getId())) {
                keyPool.add(Map.of(
                        "name", key.getName() != null ? key.getName() : "",
                        "apiKey", maskKey(key.getApiKey()),
                        "weight", key.getWeight() != null ? key.getWeight() : 1,
                        "status", key.getStatus() != null ? key.getStatus() : 1
                ));
            }
            if (!keyPool.isEmpty()) {
                json.put("keyPool", keyPool);
            }
            out.add(json);
        }
        return out;
    }

    /**
     * 导入渠道（upsert）：先按 id 匹配、未命中再按 name 匹配已有渠道。
     * 掩码 Key 处理——更新时保留库中原值、新建时置空并警告（掩码 Key 无回填价值）；
     * 非法条目逐条跳过记入 warnings，不因单条失败中断整批导入。
     */
    @Override
    public ChannelImportResultDTO importChannels(List<Object> channels) {
        int imported = 0, updated = 0, skipped = 0;
        List<String> warnings = new ArrayList<>();

        if (channels == null) {
            return ChannelImportResultDTO.builder().warnings(warnings).build();
        }

        for (Object item : channels) {
            JSONObject json;
            try {
                json = (JSONObject) JSON.toJSON(item);
            } catch (Exception e) {
                skipped++;
                warnings.add("Skipped invalid channel entry: " + e.getMessage());
                continue;
            }
            String name = json.getString("name");
            String type = json.getString("type");
            if (name == null || type == null) {
                skipped++;
                warnings.add("Skipped entry missing name/type");
                continue;
            }

            String incomingKey = json.getString("apiKey");
            boolean keyMasked = isMaskedKey(incomingKey);

            // 按 id 优先、name 次之匹配已有渠道
            ChannelEntity existing = null;
            String id = json.getString("id");
            if (id != null) existing = channelRepository.getChannel(id);
            if (existing == null) {
                existing = channelRepository.getAllChannels().stream()
                        .filter(ch -> name.equals(ch.getName()))
                        .findFirst().orElse(null);
            }

            if (existing != null) {
                // 更新：掩码 Key 保留原值
                ChannelEntity upd = toEntityFromImport(json, existing.getId());
                if (keyMasked) upd.setApiKey(existing.getApiKey());
                channelRepository.updateChannel(upd);
                updated++;
                if (keyMasked) warnings.add("Channel [" + name + "]: masked key detected, kept existing key");
                importKeyPool(json, existing.getId(), warnings);
            } else {
                // 新建：掩码 Key 无法回填，置空并警告
                ChannelEntity created = toEntityFromImport(json, null);
                if (keyMasked) {
                    created.setApiKey("");
                    warnings.add("Channel [" + name + "]: new channel with masked key, please fill in the API key manually");
                }
                channelRepository.createChannel(created);
                imported++;
                importKeyPool(json, created.getId(), warnings);
            }
        }

        return ChannelImportResultDTO.builder()
                .imported(imported)
                .updated(updated)
                .skipped(skipped)
                .warnings(warnings)
                .build();
    }

    /** 导入 Key 池：掩码 Key 跳过（与主 Key 同规则），weight/status 缺省补默认值。 */
    private void importKeyPool(JSONObject json, String channelId, List<String> warnings) {
        Object poolObj = json.get("keyPool");
        if (!(poolObj instanceof List)) return;
        for (Object ko : (List<?>) poolObj) {
            JSONObject keyJson = (JSONObject) JSON.toJSON(ko);
            String apiKey = keyJson.getString("apiKey");
            if (isMaskedKey(apiKey)) {
                warnings.add("Channel key pool: masked key skipped for channel " + channelId);
                continue;
            }
            ChannelApiKeyEntity key = ChannelApiKeyEntity.builder()
                    .channelId(channelId)
                    .name(keyJson.getString("name"))
                    .apiKey(apiKey)
                    .weight(keyJson.getInteger("weight") != null ? keyJson.getInteger("weight") : 1)
                    .status(keyJson.getInteger("status") != null ? keyJson.getInteger("status") : 1)
                    .build();
            channelRepository.createChannelKey(key);
        }
    }

    /** 从导入 JSON 构建渠道实体；keepId 非空表示更新已有渠道（沿用原 id），否则取 JSON 内 id。 */
    private ChannelEntity toEntityFromImport(JSONObject json, String keepId) {
        return ChannelEntity.builder()
                .id(keepId != null ? keepId : json.getString("id"))
                .name(json.getString("name"))
                .type(ChannelTypeVO.fromValue(json.getString("type")))
                .baseUrl(json.getString("baseUrl"))
                .apiKey(json.getString("apiKey"))
                .models(json.getJSONArray("models") != null
                        ? json.getJSONArray("models").toJavaList(String.class) : null)
                .status(json.getInteger("status") != null ? json.getInteger("status") : 1)
                .priority(json.getInteger("priority") != null ? json.getInteger("priority") : 0)
                .weight(json.getInteger("weight") != null ? json.getInteger("weight") : 1)
                .config(json.getJSONObject("config") != null
                        ? json.getJSONObject("config").toJavaObject(Map.class) : null)
                .modelMapping(json.getJSONObject("modelMapping") != null
                        ? json.getJSONObject("modelMapping").toJavaObject(Map.class) : null)
                .build();
    }

    /**
     * 掩码 Key 识别：包含 "****" 或任意 3 个以上连续星号即视为掩码。
     * why：导入数据可能来自本系统导出（标准掩码），也可能来自其他工具的
     * 脱敏格式，宽松匹配避免漏判导致真实 Key 被掩码值覆盖。
     */
    private boolean isMaskedKey(String key) {
        return key != null && (key.contains(MASK_SUFFIX) || key.matches(".*\\*{3,}.*"));
    }

    /** Key 掩码：sk- 前缀（或任意前 3 位）+ **** + 末 4 位；短 Key（≤8 位）整体掩码。 */
    private String maskKey(String key) {
        if (key == null || key.isEmpty()) return "";
        if (key.length() <= 8) return MASK_SUFFIX;
        String prefix = key.startsWith("sk-") ? "sk-" : key.substring(0, 3);
        String tail = key.substring(key.length() - 4);
        return prefix + MASK_SUFFIX + tail;
    }

    // ==================== Conversion ====================
    // DTO ↔ 领域实体 双向转换；null 入参返回 null，保持仓储/接口层空语义透传

    private ChannelApiKeyDTO toChannelKeyDTO(ChannelApiKeyEntity entity) {
        if (entity == null) return null;
        return ChannelApiKeyDTO.builder()
                .id(entity.getId())
                .channelId(entity.getChannelId())
                .name(entity.getName())
                .apiKey(entity.getApiKey())
                .weight(entity.getWeight())
                .status(entity.getStatus())
                .createdAt(entity.getCreatedAt())
                .updatedAt(entity.getUpdatedAt())
                .build();
    }

    private ChannelApiKeyEntity toChannelKeyEntity(ChannelApiKeyDTO dto) {
        if (dto == null) return null;
        return ChannelApiKeyEntity.builder()
                .id(dto.getId())
                .channelId(dto.getChannelId())
                .name(dto.getName())
                .apiKey(dto.getApiKey())
                .weight(dto.getWeight())
                .status(dto.getStatus())
                .createdAt(dto.getCreatedAt())
                .updatedAt(dto.getUpdatedAt())
                .build();
    }

    private ChannelDTO toDTO(ChannelEntity entity) {
        if (entity == null) return null;
        return ChannelDTO.builder()
                .id(entity.getId())
                .name(entity.getName())
                .type(entity.getType() != null ? entity.getType().getValue() : null)
                .baseUrl(entity.getBaseUrl())
                .apiKey(entity.getApiKey())
                .models(entity.getModels())
                .status(entity.getStatus())
                .priority(entity.getPriority())
                .weight(entity.getWeight())
                .config(entity.getConfig())
                .modelMapping(entity.getModelMapping())
                .lastTestAt(entity.getLastTestAt())
                .lastTestOk(entity.getLastTestOk())
                .createdAt(entity.getCreatedAt())
                .updatedAt(entity.getUpdatedAt())
                .build();
    }

    private ChannelEntity toEntity(ChannelDTO dto) {
        if (dto == null) return null;
        return ChannelEntity.builder()
                .id(dto.getId())
                .name(dto.getName())
                .type(ChannelTypeVO.fromValue(dto.getType()))
                .baseUrl(dto.getBaseUrl())
                .apiKey(dto.getApiKey())
                .models(dto.getModels())
                .status(dto.getStatus())
                .priority(dto.getPriority())
                .weight(dto.getWeight())
                .config(dto.getConfig())
                .modelMapping(dto.getModelMapping())
                .lastTestAt(dto.getLastTestAt())
                .lastTestOk(dto.getLastTestOk())
                .createdAt(dto.getCreatedAt())
                .updatedAt(dto.getUpdatedAt())
                .build();
    }

    private ApiKeyDTO toApiKeyDTO(ApiKeyEntity entity) {
        if (entity == null) return null;
        return ApiKeyDTO.builder()
                .id(entity.getId())
                .name(entity.getName())
                .key(entity.getKey())
                .status(entity.getStatus())
                .allowedModels(entity.getAllowedModels())
                .allowedChannels(entity.getAllowedChannels())
                .quotaLimit(entity.getQuotaLimit())
                .quotaUsed(entity.getQuotaUsed())
                .budgetLimitUsd(entity.getBudgetLimitUsd())
                .spentUsd(entity.getSpentUsd())
                .rateLimit(entity.getRateLimit())
                .expiresAt(entity.getExpiresAt())
                .createdAt(entity.getCreatedAt())
                .updatedAt(entity.getUpdatedAt())
                .build();
    }

    private ApiKeyEntity toApiKeyEntity(ApiKeyDTO dto) {
        BillingService.validateBudget(dto.getBudgetLimitUsd());
        if (dto.getName() != null && dto.getName().isBlank()) throw new IllegalArgumentException("密钥名称不能为空");
        if (dto.getQuotaLimit() != null && dto.getQuotaLimit() < 0) throw new IllegalArgumentException("额度不能为负数");
        List<String> models = dto.getAllowedModels();
        if (models != null) {
            if (models.stream().anyMatch(model -> model == null || model.isBlank())) {
                throw new IllegalArgumentException("模型名称不能为空");
            }
            models = models.stream().map(String::trim).distinct().toList();
        }
        return ApiKeyEntity.builder()
                .id(dto.getId())
                .name(dto.getName())
                .key(dto.getKey())
                .status(dto.getStatus())
                .allowedModels(models)
                .allowedChannels(dto.getAllowedChannels())
                .quotaLimit(dto.getQuotaLimit())
                .quotaUsed(dto.getQuotaUsed())
                .budgetLimitUsd(dto.getBudgetLimitUsd())
                .rateLimit(dto.getRateLimit())
                .expiresAt(dto.getExpiresAt())
                .createdAt(dto.getCreatedAt())
                .updatedAt(dto.getUpdatedAt())
                .build();
    }
}
