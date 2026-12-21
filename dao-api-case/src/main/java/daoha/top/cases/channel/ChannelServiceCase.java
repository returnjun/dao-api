package daoha.top.cases.channel;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import daoha.top.api.dto.*;
import daoha.top.domain.channel.adapter.port.IChannelAdaptor;
import daoha.top.domain.channel.adapter.port.IModelCatalogPort;
import daoha.top.domain.channel.service.catalog.ModelCatalogPolicy;
import daoha.top.domain.channel.model.valobj.ModelCatalogException;
import daoha.top.domain.channel.adapter.repository.IChannelRepository;
import daoha.top.domain.channel.adapter.repository.IModelSyncRepository;
import org.springframework.transaction.annotation.Transactional;
import daoha.top.domain.channel.model.entity.ApiKeyEntity;
import daoha.top.domain.channel.model.entity.ChannelApiKeyEntity;
import daoha.top.domain.channel.model.entity.ChannelEntity;
import daoha.top.domain.channel.model.valobj.ChannelTypeVO;
import daoha.top.domain.gateway.service.billing.BillingService;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;

import java.math.BigDecimal;
import java.net.URI;
import java.util.LinkedHashMap;
import java.util.Objects;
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
    private final IModelSyncRepository syncRepository;
    private final IModelCatalogPort catalog;
    // 渠道类型 → 适配器 注册表：构造时从容器收集全部 IChannelAdaptor 实现
    private final Map<String, IChannelAdaptor> adaptorMap;

    public ChannelServiceCase(IChannelRepository channelRepository, List<IChannelAdaptor> adaptors,
                              IModelSyncRepository syncRepository, IModelCatalogPort catalog) {
        this.channelRepository = channelRepository;
        this.syncRepository = syncRepository;
        this.catalog = catalog;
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
        validateDestination(entity);
        if (isMaskedKey(entity.getApiKey())) throw new IllegalArgumentException("请填写真实的上游凭据");
        if (dto.getDiscoveredModels() != null) {
            if (entity.getBaseUrl() == null || entity.getBaseUrl().isBlank()
                    || entity.getType() != ChannelTypeVO.OLLAMA && missingKey(entity.getApiKey())) {
                throw new IllegalArgumentException("请填写渠道地址和有效的上游凭据");
            }
            var config = new LinkedHashMap<String, Object>();
            if (entity.getConfig() != null) config.putAll(entity.getConfig());
            config.put(ModelCatalogPolicy.EXCLUSIONS,
                    ModelCatalogPolicy.excludedFrom(dto.getDiscoveredModels(), entity.getModels()));
            config.put("probeMode", "models");
            entity.setModels(entity.getModels().stream().distinct().toList());
            entity.setConfig(config);
        }
        checkStorage(entity.getModels(), entity.getConfig());
        if (entity.getId() == null || entity.getId().isEmpty()) {
            entity.setId(UUID.randomUUID().toString());
        }
        ChannelEntity created = channelRepository.createChannel(entity);
        return toDTO(created);
    }

    /** 全量更新渠道实体。 */
    @Override
    @Transactional
    public boolean updateChannel(ChannelDTO dto) {
        ChannelEntity current = syncRepository.lockChannel(dto.getId());
        if (current == null || (dto.getOriginalModels() != null && !dto.getOriginalModels().equals(
                current.getModels() == null ? List.of() : current.getModels()))) return false;
        return applyUpdate(current, toEntity(dto));
    }

    /** 读取接口永远不发送原凭据。留空或掩码时由 SQL 保持原列，避免读改写覆盖密钥轮换。 */
    private boolean applyUpdate(ChannelEntity current, ChannelEntity next) {
        next.setId(current.getId());
        boolean keepKey = missingKey(next.getApiKey());
        if (keepKey) next.setApiKey(null);
        var config = new LinkedHashMap<String, Object>();
        if (current.getConfig() != null) config.putAll(current.getConfig());
        if (next.getConfig() != null) config.putAll(next.getConfig());
        if (config.containsKey(ModelCatalogPolicy.EXCLUSIONS)) {
            var excluded = new java.util.LinkedHashSet<>(ModelCatalogPolicy.exclusions(config));
            if (next.getModels() == null || next.getModels().isEmpty()) {
                excluded.clear();
            } else {
                if (current.getModels() != null) excluded.addAll(current.getModels());
                excluded.removeAll(new java.util.HashSet<>(next.getModels()));
            }
            config.put(ModelCatalogPolicy.EXCLUSIONS, List.copyOf(excluded));
        }
        checkStorage(next.getModels(), config);
        if (config.get("path") != null) validatePath(config.get("path"));
        boolean redirect = !Objects.equals(current.getBaseUrl(), next.getBaseUrl())
                || current.getType() != next.getType()
                || !Objects.equals(config.get("path"), current.getConfig() == null ? null : current.getConfig().get("path"));
        if (redirect) {
            validateDestination(next);
            if (keepKey && current.getApiKey() != null && !current.getApiKey().isBlank()) {
                throw new IllegalArgumentException("更改上游地址或渠道类型时，请重新填写供应商密钥");
            }
            if ((current.getConfig() != null && current.getConfig().containsKey("headers"))
                    || !channelRepository.listChannelKeys(current.getId()).isEmpty()) {
                throw new IllegalArgumentException("渠道含自定义请求头或密钥池，更换上游请新建渠道");
            }
        }
        next.setConfig(Objects.equals(config, current.getConfig()) ? null : config);
        return channelRepository.updateChannel(next);
    }

    private static void checkStorage(List<String> models, Map<String, Object> config) {
        if (JSON.toJSONString(models).getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 65535
                || JSON.toJSONString(config).getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 65535) {
            throw new IllegalArgumentException("渠道配置过大，请精简模型列表后重试");
        }
    }

    private static void validatePath(Object path) {
        if (!(path instanceof String value) || !value.startsWith("/") || value.startsWith("//")
                || value.contains("\\") || value.contains("?") || value.contains("#")) {
            throw new IllegalArgumentException("自定义接口路径须为不含查询参数的相对路径");
        }
    }

    private static void validateDestination(ChannelEntity channel) {
        if (channel.getBaseUrl() != null && !channel.getBaseUrl().isBlank() && publicUrl(channel.getBaseUrl()) == null) {
            throw new IllegalArgumentException("Base URL 应使用 HTTP(S)，不能包含用户凭据、查询参数或片段");
        }
        if (channel.getConfig() != null && channel.getConfig().get("path") != null) {
            validatePath(channel.getConfig().get("path"));
        }
    }

    private static String publicUrl(String raw) {
        if (raw == null) return null;
        try {
            URI url = URI.create(raw);
            return ("https".equalsIgnoreCase(url.getScheme()) || "http".equalsIgnoreCase(url.getScheme()))
                    && url.getHost() != null && url.getRawUserInfo() == null && url.getRawQuery() == null
                    && url.getRawFragment() == null ? raw : null;
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    /** 自定义 headers 及其他扩展值可能携带任意凭证，仅输出管理界面使用的非敏感开关。 */
    private static Map<String, Object> publicConfig(Map<String, Object> config) {
        if (config == null) return null;
        var visible = new LinkedHashMap<String, Object>();
        if (config.get("modelSyncEnabled") instanceof Boolean b) visible.put("modelSyncEnabled", b);
        if (config.get("readTimeoutSeconds") instanceof Number n) visible.put("readTimeoutSeconds", n);
        if ("models".equals(config.get("probeMode"))) visible.put("probeMode", "models");
        if (config.containsKey(ModelCatalogPolicy.EXCLUSIONS)) {
            visible.put(ModelCatalogPolicy.EXCLUSIONS, List.copyOf(ModelCatalogPolicy.exclusions(config)));
        }
        return visible;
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
        boolean directory = entity.getConfig() != null && "models".equals(entity.getConfig().get("probeMode"));
        if (adaptor == null && !directory) {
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
            ok = directory ? checkCatalog(entity) : adaptor.test(entity);
            message = ok ? "Channel connectivity test passed" : "Upstream returned an error response";
        } catch (ModelCatalogException e) {
            ok = false;
            message = e.getMessage();
        } catch (Exception e) {
            log.warn("Channel test failed id={} type={}", entity.getId(), e.getClass().getSimpleName());
            ok = false;
            message = "Channel connectivity test failed";
        }
        long duration = System.currentTimeMillis() - start;

        // 持久化测试结果（last_test_at / last_test_ok）
        try {
            channelRepository.updateTestResult(id, ok);
        } catch (Exception e) {
            log.warn("Failed to persist channel test id={} type={}", entity.getId(), e.getClass().getSimpleName());
        }

        return TestChannelResultDTO.builder()
                .channelId(id)
                .success(ok)
                .message(message)
                .durationMs(duration)
                .build();
    }

    /** 发现导入的渠道只探测目录，不因定时健康检查调用首个模型产生费用。 */
    private boolean checkCatalog(ChannelEntity channel) {
        var keys = channelRepository.getEnabledChannelKeys(channel.getId());
        if (keys.isEmpty()) return hasConfiguredModel(channel, catalog.discover(channel));
        for (var key : keys) {
            var source = ChannelEntity.builder().baseUrl(channel.getBaseUrl()).type(channel.getType())
                    .config(channel.getConfig()).apiKey(key.getApiKey()).build();
            if (!hasConfiguredModel(channel, catalog.discover(source))) return false;
        }
        return true;
    }

    private boolean hasConfiguredModel(ChannelEntity channel, List<String> ids) {
        if (channel.getModels() == null || channel.getModels().isEmpty()) return !ids.isEmpty();
        var listed = new java.util.HashSet<>(ids);
        return channel.configuredModelNames().stream().map(channel::upstreamModel).anyMatch(listed::contains);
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
        // ID 将进入请求日志和审计事件，独立于管理员提交的凭据。
        entity.setId(UUID.randomUUID().toString());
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
        ApiKeyEntity entity = toApiKeyEntity(dto);
        if (entity.getKey() != null && entity.getKey().startsWith("********")) entity.setKey(null);
        return channelRepository.updateApiKey(entity);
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
    @Transactional
    public ChannelApiKeyDTO createChannelKey(ChannelApiKeyDTO dto) {
        ChannelApiKeyEntity entity = toChannelKeyEntity(dto);
        if (missingKey(entity.getApiKey())) throw new IllegalArgumentException("请填写真实的上游凭据");
        if (entity.getChannelId() == null || entity.getChannelId().isEmpty()) {
            throw new IllegalArgumentException("channelId is required");
        }
        if (syncRepository.lockChannel(entity.getChannelId()) == null) throw new IllegalArgumentException("渠道不存在");
        if (entity.getWeight() == null) entity.setWeight(1);
        if (entity.getStatus() == null) entity.setStatus(1);
        ChannelApiKeyEntity created = channelRepository.createChannelKey(entity);
        return toChannelKeyDTO(created);
    }

    /** 更新 Key 池条目（换 Key 值/调权重/启停）。 */
    @Override
    public boolean updateChannelKey(ChannelApiKeyDTO dto) {
        if (dto.getId() == null || dto.getId().isBlank()) throw new IllegalArgumentException("缺少渠道密钥 ID");
        ChannelApiKeyEntity current = channelRepository.getChannelKey(dto.getId());
        if (current == null) return false;
        ChannelApiKeyEntity next = toChannelKeyEntity(dto);
        next.setId(current.getId());
        if (missingKey(next.getApiKey())) next.setApiKey(null);
        if (next.getWeight() == null) next.setWeight(current.getWeight());
        if (next.getStatus() == null) next.setStatus(current.getStatus());
        if (next.getName() == null) next.setName(current.getName());
        return channelRepository.updateChannelKey(next);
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

    /** 固定掩码，不保留凭据的任何片段。 */
    private static final String MASK_SUFFIX = "****";

    /**
     * 导出全部渠道配置（含 Key 池）。
     * 安全规则：主 Key 与池内 Key 一律使用固定掩码，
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
            json.put("baseUrl", publicUrl(channel.getBaseUrl()));
            json.put("apiKey", maskKey(channel.getApiKey()));
            json.put("models", channel.getModels());
            json.put("status", channel.getStatus());
            json.put("priority", channel.getPriority());
            json.put("weight", channel.getWeight());
            json.put("config", publicConfig(channel.getConfig()));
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
    @Transactional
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
                if (json == null) throw new IllegalArgumentException();
            } catch (Exception e) {
                skipped++;
                warnings.add("Skipped invalid channel entry");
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
            boolean keyMasked = missingKey(incomingKey);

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
                // 与单渠道更新相同，持锁后重新核对目标和原凭据。
                existing = syncRepository.lockChannel(existing.getId());
                if (existing == null) {
                    skipped++;
                    warnings.add("Channel removed during import");
                    continue;
                }
                ChannelEntity upd = toEntityFromImport(json, existing.getId());
                try {
                    applyUpdate(existing, upd);
                } catch (IllegalArgumentException invalid) {
                    skipped++;
                    warnings.add("Channel update skipped: " + invalid.getMessage());
                    continue;
                }
                updated++;
                if (keyMasked) warnings.add("Channel [" + name + "]: masked key detected, kept existing key");
                importKeyPool(json, existing.getId(), warnings);
            } else {
                // 新建：掩码 Key 无法回填，置空并警告
                ChannelEntity created = toEntityFromImport(json, null);
                try {
                    validateDestination(created);
                } catch (IllegalArgumentException invalid) {
                    skipped++;
                    warnings.add("Channel creation skipped: " + invalid.getMessage());
                    continue;
                }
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
            if (missingKey(apiKey)) {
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

    private boolean missingKey(String key) {
        return key == null || key.isBlank() || isMaskedKey(key);
    }

    private String maskKey(String key) {
        return key == null || key.isBlank() ? "" : MASK_SUFFIX;
    }

    // ==================== Conversion ====================
    // DTO ↔ 领域实体 双向转换；null 入参返回 null，保持仓储/接口层空语义透传

    private ChannelApiKeyDTO toChannelKeyDTO(ChannelApiKeyEntity entity) {
        if (entity == null) return null;
        return ChannelApiKeyDTO.builder()
                .id(entity.getId())
                .channelId(entity.getChannelId())
                .name(entity.getName())
                .apiKey(maskKey(entity.getApiKey()))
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
                .baseUrl(publicUrl(entity.getBaseUrl()))
                .apiKey(maskKey(entity.getApiKey()))
                .models(entity.getModels())
                .status(entity.getStatus())
                .priority(entity.getPriority())
                .weight(entity.getWeight())
                .config(publicConfig(entity.getConfig()))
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
